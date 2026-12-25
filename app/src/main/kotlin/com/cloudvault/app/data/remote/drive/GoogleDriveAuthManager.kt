package com.cloudvault.app.data.remote.drive

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.cloudvault.app.BuildConfig
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.CryptoManager
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Serializable
data class ByoDriveCredentials(
    val clientId: String = "",
    val clientSecret: String = "",
    val refreshToken: String,
    val cachedAccessToken: String? = null,
    val expiresAtMillis: Long = 0L,
)

sealed interface DriveAuthStepResult {
    data class Authorized(
        val email: String,
        val displayName: String,
        val accessToken: String,
    ) : DriveAuthStepResult

    data class ResolutionRequired(
        val email: String,
        val displayName: String,
        val pendingIntent: PendingIntent,
    ) : DriveAuthStepResult

    data class NeedsClientId(val message: String) : DriveAuthStepResult
    data class Error(val message: String) : DriveAuthStepResult
}

/**
 * Multi-account Google Drive authorization supporting both:
 * 1. Android Credential Manager + Google Identity Services [AuthorizationClient] (`drive.file` scope).
 * 2. Optional Bring-Your-Own (BYO) OAuth Client ID + Secret + refresh token exchange (encrypted at rest).
 */
@Singleton
class GoogleDriveAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences,
    private val cryptoManager: CryptoManager,
    private val driveClient: GoogleDriveRestClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun resolveEffectiveWebClientId(): String {
        val custom = appPreferences.settings.first().customGoogleClientId.trim()
        return custom.ifBlank { BuildConfig.GOOGLE_WEB_CLIENT_ID.trim() }
    }

    suspend fun resolveEffectiveClientSecret(): String {
        val enc = appPreferences.settings.first().customGoogleClientSecretEncrypted
        val decrypted = enc.takeIf { it.isNotBlank() }
            ?.let { runCatching { cryptoManager.decrypt(it) }.getOrNull() }
            .orEmpty()
        return decrypted.trim().ifBlank { BuildConfig.GOOGLE_CLIENT_SECRET.trim() }
    }

    suspend fun saveByoClientSecret(secret: String) {
        val clean = secret.trim()
        if (clean.isEmpty()) {
            appPreferences.setCustomGoogleClientSecretEncrypted("")
        } else {
            appPreferences.setCustomGoogleClientSecretEncrypted(cryptoManager.encrypt(clean))
        }
    }

    fun encryptByoRefreshCredentials(
        clientId: String,
        clientSecret: String,
        refreshToken: String,
    ): String {
        val blob = json.encodeToString(
            ByoDriveCredentials(
                clientId = clientId.trim(),
                clientSecret = clientSecret.trim(),
                refreshToken = refreshToken.trim(),
            ),
        )
        return cryptoManager.encrypt(blob)
    }

    suspend fun pickAccountAndAuthorize(activity: Activity): DriveAuthStepResult {
        val clientId = resolveEffectiveWebClientId()
        if (clientId.isBlank()) {
            return DriveAuthStepResult.NeedsClientId(
                "GOOGLE_WEB_CLIENT_ID is not set in local.properties (or Settings -> Custom Google Web Client ID).",
            )
        }

        val credentialManager = CredentialManager.create(activity)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setServerClientId(clientId)
            .setFilterByAuthorizedAccounts(false)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        val credResult = runCatching {
            credentialManager.getCredential(activity, request)
        }.getOrElse { err ->
            return DriveAuthStepResult.Error(err.message ?: "Account selection cancelled")
        }

        val credential = credResult.credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return DriveAuthStepResult.Error("Unsupported credential type returned")
        }

        val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
        val email = googleCred.id
        val displayName = googleCred.displayName ?: email

        return authorizeDriveScope(activity, email, displayName)
    }

    suspend fun authorizeDriveScope(
        activity: Activity,
        email: String,
        displayName: String,
    ): DriveAuthStepResult {
        val authRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
            .build()

        val result = runCatching {
            awaitTask(Identity.getAuthorizationClient(activity).authorize(authRequest))
        }.getOrElse { err ->
            return DriveAuthStepResult.Error("Drive scope authorization failed: ${err.message}")
        }

        return if (result.hasResolution() && result.pendingIntent != null) {
            DriveAuthStepResult.ResolutionRequired(
                email = email,
                displayName = displayName,
                pendingIntent = result.pendingIntent!!,
            )
        } else {
            val token = result.accessToken
                ?: return DriveAuthStepResult.Error("No access token returned by Google AuthorizationClient")
            DriveAuthStepResult.Authorized(
                email = email,
                displayName = displayName,
                accessToken = token,
            )
        }
    }

    fun extractAuthorizationFromIntent(
        activity: Activity,
        data: Intent?,
        email: String,
        displayName: String,
    ): DriveAuthStepResult {
        return runCatching {
            val authResult: AuthorizationResult = Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
            val token = authResult.accessToken
                ?: return DriveAuthStepResult.Error("Access token missing after consent")
            DriveAuthStepResult.Authorized(email = email, displayName = displayName, accessToken = token)
        }.getOrElse { err ->
            DriveAuthStepResult.Error(err.message ?: "Consent failed")
        }
    }

    /**
     * Silently acquires a fresh short-lived OAuth access token for [email].
     * Supports both BYO refresh-token OAuth2 exchange and Google Play Services [AuthorizationClient].
     */
    suspend fun getFreshAccessToken(
        email: String,
        fallbackEncryptedToken: String? = null,
        authMode: String = BackendAccountEntity.AUTH_MODE_CREDENTIAL_MANAGER,
    ): Result<String> = runCatching {
        if (authMode == BackendAccountEntity.AUTH_MODE_BYO_REFRESH_TOKEN && !fallbackEncryptedToken.isNullOrBlank()) {
            val decryptedJson = cryptoManager.decrypt(fallbackEncryptedToken)
            val creds = json.decodeFromString<ByoDriveCredentials>(decryptedJson)
            val now = System.currentTimeMillis()
            if (!creds.cachedAccessToken.isNullOrBlank() && creds.expiresAtMillis > now + 60_000L) {
                return@runCatching creds.cachedAccessToken
            }
            val effectiveClientId = creds.clientId.ifBlank { resolveEffectiveWebClientId() }
            val effectiveSecret = creds.clientSecret.ifBlank { resolveEffectiveClientSecret() }
            val refreshed = driveClient.refreshAccessToken(
                clientId = effectiveClientId,
                clientSecret = effectiveSecret,
                refreshToken = creds.refreshToken,
            )
            return@runCatching refreshed.accessToken
        }

        val authRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .setAccount(Account(email, GOOGLE_ACCOUNT_TYPE))
            .build()

        val result = runCatching {
            awaitTask(Identity.getAuthorizationClient(context).authorize(authRequest))
        }.getOrNull()

        if (result != null && !result.hasResolution() && !result.accessToken.isNullOrBlank()) {
            return@runCatching result.accessToken!!
        }

        val decrypted = fallbackEncryptedToken?.let { runCatching { cryptoManager.decrypt(it) }.getOrNull() }
        if (!decrypted.isNullOrBlank() && !decrypted.startsWith("{")) {
            return@runCatching decrypted
        }

        throw IllegalStateException("Google Drive authorization required for $email. Re-authorize in Manage Accounts.")
    }

    fun encryptToken(token: String): String = cryptoManager.encrypt(token)

    private suspend fun <T> awaitTask(task: com.google.android.gms.tasks.Task<T>): T {
        return suspendCancellableCoroutine { cont ->
            task.addOnSuccessListener { res -> cont.resume(res) }
            task.addOnFailureListener { err -> cont.resumeWithException(err) }
        }
    }

    companion object {
        const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}
