package com.example.backup

import android.app.Activity
import android.content.Context
import android.content.IntentSender
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.core.crypto.CryptoManager
import com.example.data.local.CachedMessageEntity
import com.example.data.local.HelloRoomDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.model.BackupFrequency
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

sealed interface DriveAuthState {
    data class Authorized(val accessToken: String) : DriveAuthState
    data class NeedsConsent(val intentSender: IntentSender) : DriveAuthState
    data class Error(val message: String) : DriveAuthState
}

class GoogleDriveBackupManager(
    context: Context,
    private val roomDb: HelloRoomDatabase,
    private val prefsRepo: PreferencesRepository,
    private val cryptoManager: CryptoManager
) {
    private val appContext = context.applicationContext
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun requestDriveAuthorization(): DriveAuthState {
        return try {
            val authRequest = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE)))
                .build()
            val result = Identity.getAuthorizationClient(appContext)
                .authorize(authRequest)
                .await()
            if (result.hasResolution()) {
                val pendingIntent = result.pendingIntent
                if (pendingIntent != null) {
                    DriveAuthState.NeedsConsent(pendingIntent.intentSender)
                } else {
                    DriveAuthState.Error("Google Drive authorization requires user consent.")
                }
            } else {
                val token = result.accessToken
                if (!token.isNullOrBlank()) {
                    DriveAuthState.Authorized(token)
                } else {
                    DriveAuthState.Error("Unable to obtain Google Drive access token.")
                }
            }
        } catch (e: Exception) {
            DriveAuthState.Error(e.localizedMessage ?: "Google Drive authorization failed.")
        }
    }

    fun extractTokenFromActivityResult(activity: Activity, data: android.content.Intent?): String? {
        return runCatching {
            Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data).accessToken
        }.getOrNull()
    }

    suspend fun performEncryptedBackup(
        uid: String,
        accessToken: String,
        passphrase: String? = null,
        onProgress: (Float) -> Unit = {}
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            onProgress(0.15f)
            val messages = roomDb.messageCacheDao().getAllMessagesOnce()
            val prefs = prefsRepo.preferencesFlow.first()

            val manifestJson = JSONObject().apply {
                put("version", 1)
                put("uid", uid)
                put("createdAt", System.currentTimeMillis())
                put("messageCount", messages.size)
                put("theme", prefs.theme.name)
                put("includeAttachments", prefs.includeBackupAttachments)
                put("messages", JSONArray().apply {
                    for (m in messages) {
                        put(JSONObject().apply {
                            put("messageId", m.messageId)
                            put("chatId", m.chatId)
                            put("isGroup", m.isGroup)
                            put("senderId", m.senderId)
                            put("senderName", m.senderName)
                            put("text", m.text)
                            put("messageType", m.messageType)
                            put("status", m.status)
                            put("createdAtMillis", m.createdAtMillis)
                        })
                    }
                })
            }

            onProgress(0.45f)
            val key = cryptoManager.getOrCreateBackupKey(uid, passphrase)
            val encryptedArchive = cryptoManager.encryptBytesWithKey(
                key,
                manifestJson.toString().toByteArray(StandardCharsets.UTF_8)
            )
            val archiveSha256 = cryptoManager.sha256Hex(Base64.encodeToString(encryptedArchive, Base64.NO_WRAP))

            // List existing backups BEFORE upload so we NEVER delete prior backup until replacement is verified
            val previousIds = listDriveBackupIds(accessToken)

            onProgress(0.70f)
            val metadataJson = JSONObject().apply {
                put("name", "hello_backup_${System.currentTimeMillis()}.enc")
                put("parents", JSONArray().put("appDataFolder"))
                put("appProperties", JSONObject().apply {
                    put("uid", uid)
                    put("sha256", archiveSha256)
                })
            }

            val multipart = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(
                    metadataJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                )
                .addPart(
                    encryptedArchive.toRequestBody("application/octet-stream".toMediaType())
                )
                .build()

            val uploadReq = Request.Builder()
                .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
                .header("Authorization", "Bearer $accessToken")
                .post(multipart)
                .build()

            val uploadedId = httpClient.newCall(uploadReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive upload failed (${resp.code}): $body")
                }
                JSONObject(body).getString("id")
            }

            // Verify replacement exists before cleaning older backups
            val verifyReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$uploadedId?fields=id,size")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            val verified = httpClient.newCall(verifyReq).execute().use { it.isSuccessful }
            if (verified) {
                for (oldId in previousIds) {
                    if (oldId != uploadedId) {
                        runCatching {
                            httpClient.newCall(
                                Request.Builder()
                                    .url("https://www.googleapis.com/drive/v3/files/$oldId")
                                    .header("Authorization", "Bearer $accessToken")
                                    .delete()
                                    .build()
                            ).execute().close()
                        }
                    }
                }
            }

            onProgress(1.0f)
            val status = "Backed up ${messages.size} messages (${encryptedArchive.size / 1024} KB encrypted)"
            prefsRepo.recordBackupSuccess(System.currentTimeMillis(), status)
            Result.success(status)
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: "Google Drive backup failed"
            prefsRepo.recordBackupFailure(msg)
            Result.failure(e)
        }
    }

    suspend fun restoreLatestBackup(
        uid: String,
        accessToken: String,
        passphrase: String? = null
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val fileIds = listDriveBackupIds(accessToken)
            val latestId = fileIds.firstOrNull()
                ?: return@withContext Result.failure(IllegalStateException("No encrypted Hello backup found in Google Drive."))

            val downloadReq = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$latestId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val encryptedBytes = httpClient.newCall(downloadReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Drive download failed (${resp.code})")
                }
                resp.body?.bytes() ?: throw IllegalStateException("Empty backup response")
            }

            val key = cryptoManager.getOrCreateBackupKey(uid, passphrase)
            val plainBytes = cryptoManager.decryptBytesWithKey(key, encryptedBytes)
            val manifest = JSONObject(String(plainBytes, StandardCharsets.UTF_8))
            val msgArray = manifest.getJSONArray("messages")
            val restored = mutableListOf<CachedMessageEntity>()
            for (i in 0 until msgArray.length()) {
                val o = msgArray.getJSONObject(i)
                restored.add(
                    CachedMessageEntity(
                        messageId = o.getString("messageId"),
                        chatId = o.getString("chatId"),
                        isGroup = o.optBoolean("isGroup", false),
                        senderId = o.getString("senderId"),
                        senderName = o.optString("senderName", "User"),
                        text = o.optString("text", ""),
                        messageType = o.optString("messageType", "TEXT"),
                        status = o.optString("status", "SENT"),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis())
                    )
                )
            }
            if (restored.isNotEmpty()) {
                roomDb.messageCacheDao().upsertMessages(restored)
            }
            Result.success(restored.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun listDriveBackupIds(accessToken: String): List<String> {
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&orderBy=createdTime+desc&fields=files(id,name,createdTime)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val json = JSONObject(resp.body?.string().orEmpty())
            val files = json.optJSONArray("files") ?: return emptyList()
            buildList {
                for (i in 0 until files.length()) {
                    add(files.getJSONObject(i).getString("id"))
                }
            }
        }
    }

    fun scheduleAutomaticBackup(frequency: BackupFrequency) {
        val wm = WorkManager.getInstance(appContext)
        if (frequency == BackupFrequency.OFF) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = PeriodicWorkRequestBuilder<HelloBackupWorker>(
            frequency.intervalHours,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    companion object {
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
        private const val WORK_NAME = "hello_google_drive_backup_work"
    }
}

class HelloBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return Result.success()
        val roomDb = HelloRoomDatabase.build(applicationContext)
        val prefs = PreferencesRepository(applicationContext)
        val crypto = CryptoManager(applicationContext)
        val manager = GoogleDriveBackupManager(applicationContext, roomDb, prefs, crypto)
        return when (val auth = manager.requestDriveAuthorization()) {
            is DriveAuthState.Authorized -> {
                val res = manager.performEncryptedBackup(uid, auth.accessToken)
                if (res.isSuccess) Result.success() else Result.retry()
            }
            is DriveAuthState.NeedsConsent -> {
                prefs.recordBackupFailure("Open Settings > Google Drive Backup to re-authorize Drive access.")
                Result.failure()
            }
            is DriveAuthState.Error -> {
                prefs.recordBackupFailure(auth.message)
                Result.retry()
            }
        }
    }
}
