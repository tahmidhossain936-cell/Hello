package com.example.di

import android.app.Application
import android.content.Context
import com.example.R
import com.example.backup.GoogleDriveBackupManager
import com.example.core.crypto.CryptoManager
import com.example.data.local.HelloRoomDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.repository.AuthRepository
import com.example.data.repository.CallAndStatusRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.GroupRepository
import com.example.data.repository.UserRepository
import com.example.media.VoiceRecorderManager
import com.example.notifications.NotificationChannels
import com.example.webrtc.P2pTransferManager
import com.example.webrtc.WebRtcCallManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

interface HelloContainerProvider {
    val container: AppContainer
}

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    // Always resolve the provisioned named database ID at the DI boundary
    val databaseId: String = appContext.getString(R.string.firestore_database_id)
    val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)
    val auth = Firebase.auth

    val cryptoManager = CryptoManager(appContext)
    val roomDb = HelloRoomDatabase.build(appContext)
    val preferencesRepository = PreferencesRepository(appContext)

    val authRepository = AuthRepository(auth)
    val userRepository = UserRepository(firestore, auth, cryptoManager)
    val chatRepository = ChatRepository(firestore, auth, roomDb, cryptoManager)
    val groupRepository = GroupRepository(firestore, auth, roomDb)
    val callAndStatusRepository = CallAndStatusRepository(firestore, auth)

    val voiceRecorderManager = VoiceRecorderManager(appContext, cryptoManager)
    val webRtcCallManager = WebRtcCallManager(appContext, callAndStatusRepository)
    val p2pTransferManager = P2pTransferManager(appContext, callAndStatusRepository, roomDb, cryptoManager)
    val googleDriveBackupManager = GoogleDriveBackupManager(appContext, roomDb, preferencesRepository, cryptoManager)
}

class HelloApplication : Application(), HelloContainerProvider {
    override lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationChannels.createAll(this)
        container = AppContainer(this)
    }
}
