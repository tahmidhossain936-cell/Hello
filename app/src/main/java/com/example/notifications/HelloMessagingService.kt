package com.example.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.di.HelloContainerProvider
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

object NotificationChannels {
    const val CHANNEL_PRIVATE = "hello_private_messages"
    const val CHANNEL_GROUP = "hello_group_messages"
    const val CHANNEL_CALLS = "hello_incoming_calls"
    const val CHANNEL_STATUS = "hello_status_updates"

    fun createAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(
                CHANNEL_PRIVATE,
                "Private Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Notifications for direct 1-to-1 messages" },
            NotificationChannel(
                CHANNEL_GROUP,
                "Group Messages",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Notifications for group chats and invites" },
            NotificationChannel(
                CHANNEL_CALLS,
                "Incoming & Missed Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Real-time audio and video call alerts" },
            NotificationChannel(
                CHANNEL_STATUS,
                "Status & Transfers",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Updates and P2P transfer completions" }
        )
        nm.createNotificationChannels(channels)
    }

    suspend fun syncDeviceToken(context: Context) {
        val app = context.applicationContext as? HelloContainerProvider ?: return
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrNull() ?: return
        val deviceId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            ?.ifBlank { "android_device" }
            ?: "android_device"
        app.container.userRepository.registerFcmToken(deviceId, token)
    }
}

class HelloMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val app = applicationContext as? HelloContainerProvider ?: return
        val deviceId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            ?.ifBlank { "android_device" }
            ?: "android_device"
        CoroutineScope(Dispatchers.IO).launch {
            app.container.userRepository.registerFcmToken(deviceId, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        NotificationChannels.createAll(this)
        val data = message.data
        val type = data["type"] ?: "private"
        val title = message.notification?.title ?: data["title"] ?: getString(R.string.app_name)
        val body = message.notification?.body ?: data["body"] ?: "New activity on Hello"
        val channelId = when (type) {
            "call" -> NotificationChannels.CHANNEL_CALLS
            "group" -> NotificationChannels.CHANNEL_GROUP
            "status" -> NotificationChannels.CHANNEL_STATUS
            else -> NotificationChannels.CHANNEL_PRIVATE
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("deep_link_type", type)
            putExtra("deep_link_id", data["targetId"].orEmpty())
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            System.currentTimeMillis().toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(if (type == "call") NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_HIGH)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(System.currentTimeMillis().toInt(), notification)
    }
}
