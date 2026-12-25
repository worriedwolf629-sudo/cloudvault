package com.cloudvault.app.data.remote.telegram

import android.content.Context
import android.os.Build
import android.util.Base64
import com.cloudvault.app.BuildConfig
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.CryptoManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class TelegramChannelInfo(
    val chatId: Long,
    val title: String,
)

sealed interface TelegramAuthState {
    data object Uninitialized : TelegramAuthState
    data object NeedsApiKeys : TelegramAuthState
    data object WaitPhoneNumber : TelegramAuthState
    data class WaitCode(val lengthHint: Int = 5) : TelegramAuthState
    data class WaitPassword(val hint: String = "") : TelegramAuthState
    data class Ready(val userId: Long, val displayName: String) : TelegramAuthState
    data class Error(val message: String) : TelegramAuthState
}

/**
 * Manages the TDLib [Client] lifecycle, encrypted database key, BYO API ID/Hash,
 * auth state machine, private channel creation/selection, and file/range transfer tracking.
 */
@Singleton
class TdLibClientManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: CryptoManager,
    private val appPreferences: AppPreferences,
) {
    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.Uninitialized)
    val authState: StateFlow<TelegramAuthState> = _authState.asStateFlow()

    @Volatile
    private var client: Client? = null

    @Volatile
    private var activeApiId: Int = 0

    @Volatile
    private var activeApiHash: String = ""

    private val fileProgressListeners = ConcurrentHashMap<Int, suspend (Long, Long) -> Unit>()
    private val pendingOutgoingMessages = ConcurrentHashMap<Long, CompletableDeferred<TdApi.Message>>()
    private val pendingDownloads = ConcurrentHashMap<Int, CompletableDeferred<TdApi.File>>()

    suspend fun saveCustomApiCredentials(apiId: Int, apiHash: String) {
        require(apiId > 0) { "API ID must be a positive integer" }
        require(apiHash.isNotBlank()) { "API Hash cannot be empty" }
        appPreferences.setCustomTelegramCredentials(
            apiId = apiId,
            encryptedApiHash = cryptoManager.encrypt(apiHash.trim()),
        )
        activeApiId = apiId
        activeApiHash = apiHash.trim()
    }

    private fun resolveEffectiveCredentials(): Pair<Int, String> {
        if (activeApiId > 0 && activeApiHash.isNotBlank()) {
            return activeApiId to activeApiHash
        }
        val prefs = runCatching { runBlocking { appPreferences.settings.first() } }.getOrNull()
        val customId = prefs?.customTelegramApiId ?: 0
        val customHash = prefs?.customTelegramApiHashEncrypted?.takeIf { it.isNotBlank() }
            ?.let { runCatching { cryptoManager.decrypt(it) }.getOrNull() }
            .orEmpty()
        val finalId = if (customId > 0) customId else BuildConfig.TELEGRAM_API_ID
        val finalHash = customHash.ifBlank { BuildConfig.TELEGRAM_API_HASH }
        activeApiId = finalId
        activeApiHash = finalHash
        return finalId to finalHash
    }

    @Synchronized
    fun ensureStarted() {
        val (apiId, apiHash) = resolveEffectiveCredentials()
        if (apiId <= 0 || apiHash.isBlank()) {
            _authState.value = TelegramAuthState.NeedsApiKeys
            return
        }
        if (client != null) return

        runCatching {
            Client.setLogMessageHandler(1) { _, _ -> /* suppress noisy TDLib logs; never log tokens */ }
            client = Client.create(
                { obj -> handleUpdate(obj) },
                { err -> _authState.value = TelegramAuthState.Error(err.message ?: "TDLib error") },
                { err -> _authState.value = TelegramAuthState.Error(err.message ?: "TDLib error") },
            )
        }.onFailure { err ->
            _authState.value = TelegramAuthState.Error("Failed to initialize TDLib: ${err.message}")
        }
    }

    suspend fun submitPhoneNumber(phoneNumber: String): Result<Unit> = runCatching {
        ensureStarted()
        val settings = TdApi.PhoneNumberAuthenticationSettings()
        sendSuspend<TdApi.Ok>(TdApi.SetAuthenticationPhoneNumber(phoneNumber.trim(), settings))
        Unit
    }

    suspend fun submitAuthCode(code: String): Result<Unit> = runCatching {
        ensureStarted()
        sendSuspend<TdApi.Ok>(TdApi.CheckAuthenticationCode(code.trim()))
        Unit
    }

    suspend fun submitPassword(password: String): Result<Unit> = runCatching {
        ensureStarted()
        sendSuspend<TdApi.Ok>(TdApi.CheckAuthenticationPassword(password))
        Unit
    }

    suspend fun logOut(): Result<Unit> = runCatching {
        sendSuspend<TdApi.Ok>(TdApi.LogOut())
        Unit
    }

    suspend fun listAvailableChannels(limit: Int = 50): Result<List<TelegramChannelInfo>> = runCatching {
        ensureStarted()
        val chats = sendSuspend<TdApi.Chats>(TdApi.GetChats(null, limit))
        val results = mutableListOf<TelegramChannelInfo>()
        for (chatId in chats.chatIds) {
            val chat = runCatching { sendSuspend<TdApi.Chat>(TdApi.GetChat(chatId)) }.getOrNull() ?: continue
            val supergroup = chat.type as? TdApi.ChatTypeSupergroup
            if (supergroup != null && supergroup.isChannel) {
                results += TelegramChannelInfo(chatId = chat.id, title = chat.title)
            }
        }
        results
    }

    suspend fun createPrivateBackupChannel(title: String = "CloudVault Backup"): Result<Long> = runCatching {
        ensureStarted()
        val chat = sendSuspend<TdApi.Chat>(
            TdApi.CreateNewSupergroupChat(
                title,
                false,
                true,
                "Private CloudVault media & document backup channel",
                null,
                0,
                false,
            ),
        )
        chat.id
    }

    suspend fun sendDocument(
        chatId: Long,
        localFile: File,
        caption: String,
        onProgress: suspend (uploadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<Pair<Long, String>> = runCatching {
        ensureStarted()
        val inputContent = TdApi.InputMessageDocument(
            TdApi.InputFileLocal(localFile.absolutePath),
            null,
            true,
            TdApi.FormattedText(caption, emptyArray()),
        )
        val initialMessage = sendSuspend<TdApi.Message>(
            TdApi.SendMessage(chatId, null, null, null, null, inputContent),
        )
        val docFileId = (initialMessage.content as? TdApi.MessageDocument)?.document?.document?.id
        val finalDeferred = CompletableDeferred<TdApi.Message>()
        pendingOutgoingMessages[initialMessage.id] = finalDeferred
        if (docFileId != null) {
            fileProgressListeners[docFileId] = onProgress
        }

        try {
            val sentMessage = finalDeferred.await()
            val remoteFileId = (sentMessage.content as? TdApi.MessageDocument)
                ?.document?.document?.remote?.id.orEmpty()
            sentMessage.id to remoteFileId
        } finally {
            pendingOutgoingMessages.remove(initialMessage.id)
            if (docFileId != null) {
                fileProgressListeners.remove(docFileId)
            }
        }
    }

    suspend fun downloadMessageDocument(
        chatId: Long,
        messageId: Long,
        destination: File,
        offsetBytes: Long = 0L,
        limitBytes: Long = 0L,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<File> = runCatching {
        ensureStarted()
        val message = sendSuspend<TdApi.Message>(TdApi.GetMessage(chatId, messageId))
        val doc = (message.content as? TdApi.MessageDocument)?.document?.document
            ?: throw IllegalStateException("Telegram message $messageId does not contain a document")

        val localPath = doc.local?.path
        if (doc.local?.isDownloadingCompleted == true && !localPath.isNullOrBlank() && File(localPath).exists()) {
            destination.parentFile?.mkdirs()
            File(localPath).copyTo(destination, overwrite = true)
            onProgress(destination.length(), destination.length())
            return@runCatching destination
        }

        val deferred = CompletableDeferred<TdApi.File>()
        pendingDownloads[doc.id] = deferred
        fileProgressListeners[doc.id] = onProgress
        try {
            sendSuspend<TdApi.File>(TdApi.DownloadFile(doc.id, 16, offsetBytes, limitBytes, false))
            val completed = deferred.await()
            val downloadedPath = completed.local?.path
                ?: throw IllegalStateException("TDLib download completed without local path")
            destination.parentFile?.mkdirs()
            File(downloadedPath).copyTo(destination, overwrite = true)
            destination
        } finally {
            pendingDownloads.remove(doc.id)
            fileProgressListeners.remove(doc.id)
        }
    }

    suspend fun deleteMessages(chatId: Long, messageIds: List<Long>): Result<Unit> = runCatching {
        ensureStarted()
        if (messageIds.isEmpty()) return@runCatching
        sendSuspend<TdApi.Ok>(TdApi.DeleteMessages(chatId, messageIds.toLongArray(), true))
        Unit
    }

    suspend fun findLatestSnapshotMessage(chatId: Long, limit: Int = 100): Result<Long?> = runCatching {
        ensureStarted()
        val history = sendSuspend<TdApi.Messages>(TdApi.GetChatHistory(chatId, 0, 0, limit, false))
        for (msg in history.messages) {
            val doc = msg.content as? TdApi.MessageDocument ?: continue
            val caption = doc.caption?.text.orEmpty()
            val fileName = doc.document?.fileName.orEmpty()
            if (caption.startsWith("CloudVault_Snapshot", ignoreCase = true) ||
                fileName.contains("cloudvault_snapshot", ignoreCase = true)
            ) {
                return@runCatching msg.id
            }
        }
        null
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateAuthorizationState -> handleAuthUpdate(obj.authorizationState)
            is TdApi.UpdateFile -> {
                val file = obj.file
                val uploaded = file.remote?.uploadedSize ?: 0L
                val downloaded = file.local?.downloadedSize ?: 0L
                val total = maxOf(file.size, file.expectedSize)
                fileProgressListeners[file.id]?.let { listener ->
                    val transferred = if (file.remote?.isUploadingActive == true) uploaded else downloaded
                    runBlocking { listener(transferred, total) }
                }
                if (file.local?.isDownloadingCompleted == true) {
                    pendingDownloads.remove(file.id)?.complete(file)
                }
            }
            is TdApi.UpdateMessageSendSucceeded -> {
                pendingOutgoingMessages.remove(obj.oldMessageId)?.complete(obj.message)
            }
            is TdApi.UpdateMessageSendFailed -> {
                pendingOutgoingMessages.remove(obj.oldMessageId)?.completeExceptionally(
                    IllegalStateException("TDLib send failed (${obj.error.code}): ${obj.error.message}"),
                )
            }
        }
    }

    private fun handleAuthUpdate(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val (apiId, apiHash) = resolveEffectiveCredentials()
                val tdRoot = File(context.filesDir, "tdlib").apply { mkdirs() }
                val params = TdApi.SetTdlibParameters(
                    false,
                    File(tdRoot, "db").absolutePath,
                    File(tdRoot, "files").absolutePath,
                    loadOrCreateDatabaseKey(),
                    true,
                    true,
                    true,
                    false,
                    apiId,
                    apiHash,
                    "en",
                    Build.MODEL ?: "Android",
                    Build.VERSION.RELEASE ?: "14",
                    "1.0.0",
                )
                client?.send(params) { /* handled via subsequent auth state update */ }
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                _authState.value = TelegramAuthState.WaitPhoneNumber
            }
            is TdApi.AuthorizationStateWaitCode -> {
                val length = (state.codeInfo.type as? TdApi.AuthenticationCodeTypeSms)?.length ?: 5
                _authState.value = TelegramAuthState.WaitCode(length)
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                _authState.value = TelegramAuthState.WaitPassword(state.passwordHint)
            }
            is TdApi.AuthorizationStateReady -> {
                client?.send(TdApi.GetMe()) { me ->
                    if (me is TdApi.User) {
                        val name = listOf(me.firstName, me.lastName).filter { it.isNotBlank() }.joinToString(" ")
                        _authState.value = TelegramAuthState.Ready(
                            userId = me.id,
                            displayName = name.ifBlank { me.usernames?.editableUsername ?: "Telegram User" },
                        )
                    }
                }
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                _authState.value = TelegramAuthState.Uninitialized
            }
            else -> Unit
        }
    }

    private fun loadOrCreateDatabaseKey(): ByteArray {
        val keyFile = File(context.filesDir, "tdlib_db_key.enc")
        if (keyFile.exists()) {
            val decryptedB64 = runCatching { cryptoManager.decrypt(keyFile.readText()) }.getOrNull()
            if (decryptedB64 != null) {
                return Base64.decode(decryptedB64, Base64.NO_WRAP)
            }
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val encoded = Base64.encodeToString(raw, Base64.NO_WRAP)
        keyFile.writeText(cryptoManager.encrypt(encoded))
        return raw
    }

    private suspend inline fun <reified T : TdApi.Object> sendSuspend(function: TdApi.Function<*>): T {
        val activeClient = client
            ?: throw IllegalStateException("TDLib client not started. Configure Telegram API ID and Hash.")
        return suspendCancellableCoroutine { cont ->
            activeClient.send(
                function,
                { result ->
                    when (result) {
                        is TdApi.Error -> cont.resumeWithException(
                            IllegalStateException("TDLib error ${result.code}: ${result.message}"),
                        )
                        is T -> cont.resume(result)
                        else -> cont.resumeWithException(
                            IllegalStateException("Unexpected TDLib response: ${result.javaClass.simpleName}"),
                        )
                    }
                },
                { err -> cont.resumeWithException(err) },
            )
        }
    }
}
