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
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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
 * Multi-account Google Drive authorization using Android Credential Manager (account selection)
 * paired with Google Identity Services [AuthorizationClient] for the non-sensitive `drive.file` scope.
 */
@Singleton
class GoogleDriveAuthManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences,
    private val cryptoManager: CryptoManager,
) {
    suspend fun resolveEffectiveWebClientId(): String {
        val custom = appPreferences.settings.first().customGoogleClientId.trim()
        return custom.ifBlank { BuildConfig.GOOGLE_WEB_CLIENT_ID.trim() }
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
     * Silently acquires a fresh short-lived OAuth access token for [email] during background WorkManager runs.
     */
    suspend fun getFreshAccessToken(email: String, fallbackEncryptedToken: String? = null): Result<String> = runCatching {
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

        // Fallback to encrypted cached token if still valid, otherwise require interactive re-consent.
        val decrypted = fallbackEncryptedToken?.let { runCatching { cryptoManager.decrypt(it) }.getOrNull() }
        if (!decrypted.isNullOrBlank()) {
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

