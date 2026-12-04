package com.example.data.repository

import com.example.core.crypto.CryptoManager
import com.example.core.firestore.OperationType
import com.example.core.firestore.handleFirestoreError
import com.example.data.model.BlockedUser
import com.example.data.model.PrivacyScope
import com.example.data.model.PrivateUserInfo
import com.example.data.model.UserProfile
import com.example.data.model.UsernameDirectoryEntry
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class UserRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val cryptoManager: CryptoManager
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing UserRepository.")
    }

    fun observeUserProfile(uid: String): Flow<UserProfile?> = flow {
        if (auth.currentUser == null || uid.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser != null) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observePrivateInfo(uid: String): Flow<PrivateUserInfo?> = flow {
        if (auth.currentUser?.uid != uid) {
            emit(null)
            return@flow
        }
        val path = "users/$uid/private/info"
        emitAll(
            db.collection("users").document(uid)
                .collection("private").document("info")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(PrivateUserInfo::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeBlockedUsers(uid: String): Flow<List<BlockedUser>> = flow {
        if (auth.currentUser?.uid != uid) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/blocked"
        emitAll(
            db.collection("users").document(uid).collection("blocked")
                .snapshots()
                .map { snap ->
                    snap.toObjects(BlockedUser::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getUserProfileOnce(uid: String): Result<UserProfile?> {
        val path = "users/$uid"
        return try {
            requireUserId()
            val snap = db.collection("users").document(uid).get().await()
            val profile = if (snap.exists()) {
                snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun createOrUpdateProfile(
        displayName: String,
        rawUsername: String,
        about: String,
        photoThumbBase64: String? = null
    ): Result<UserProfile> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        val username = rawUsername.trim().lowercase().replace(Regex("[^a-z0-9_]"), "")
        if (displayName.isBlank() || displayName.length > 80) {
            return Result.failure(IllegalArgumentException("Display name must be 1 to 80 characters."))
        }
        if (username.length !in 3..30) {
            return Result.failure(IllegalArgumentException("Username must be 3 to 30 lowercase letters, numbers, or underscores."))
        }
        if (about.length > 160) {
            return Result.failure(IllegalArgumentException("About text must be 160 characters or less."))
        }

        val userPath = "users/$uid"
        return try {
            val publicKey = cryptoManager.getPublicKeyBase64(uid)
            val existingUserSnap = db.collection("users").document(uid).get().await()
            val existingUsername = existingUserSnap.getString("username")

            // Check username availability if claiming a new handle
            if (existingUsername != username) {
                val unameSnap = db.collection("usernames").document(username).get().await()
                if (unameSnap.exists() && unameSnap.getString("uid") != uid) {
                    return Result.failure(IllegalStateException("Username @$username is already taken."))
                }
            }

            if (!existingUserSnap.exists()) {
                val createPayload = mutableMapOf<String, Any>(
                    "uid" to uid,
                    "displayName" to displayName.trim(),
                    "username" to username,
                    "about" to about.trim(),
                    "online" to true,
                    "publicIdentityKey" to publicKey,
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!photoThumbBase64.isNullOrBlank()) {
                    createPayload["photoThumb"] = photoThumbBase64.take(15000)
                }
                db.collection("users").document(uid).set(createPayload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any>(
                    "displayName" to displayName.trim(),
                    "username" to username,
                    "about" to about.trim(),
                    "online" to true,
                    "publicIdentityKey" to publicKey,
                    "lastSeen" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (photoThumbBase64 != null) {
                    updatePayload["photoThumb"] = photoThumbBase64.take(15000)
                }
                db.collection("users").document(uid).update(updatePayload).await()
            }

            // Update username directory entry
            if (existingUsername != null && existingUsername != username) {
                runCatching { db.collection("usernames").document(existingUsername).delete().await() }
            }
            val unameDoc = db.collection("usernames").document(username)
            val unameSnap = unameDoc.get().await()
            if (!unameSnap.exists()) {
                unameDoc.set(
                    mapOf(
                        "uid" to uid,
                        "username" to username,
                        "displayName" to displayName.trim(),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                unameDoc.update(
                    mapOf(
                        "displayName" to displayName.trim(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Store private info (PII isolated under users/{uid}/private/info)
            val firebaseUser = auth.currentUser!!
            val providers = firebaseUser.providerData.map { it.providerId }.filter { it != "firebase" }
            val privateDoc = db.collection("users").document(uid).collection("private").document("info")
            val privateSnap = privateDoc.get().await()
            val privatePayload = mutableMapOf<String, Any>(
                "uid" to uid,
                "phoneNumber" to (firebaseUser.phoneNumber ?: ""),
                "email" to (firebaseUser.email ?: ""),
                "privacyLastSeen" to (privateSnap.getString("privacyLastSeen") ?: PrivacyScope.EVERYONE.name),
                "privacyPhoto" to (privateSnap.getString("privacyPhoto") ?: PrivacyScope.EVERYONE.name),
                "privacyAbout" to (privateSnap.getString("privacyAbout") ?: PrivacyScope.EVERYONE.name),
                "readReceiptsEnabled" to (privateSnap.getBoolean("readReceiptsEnabled") ?: true),
                "linkedProviders" to providers,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            privateDoc.set(privatePayload, SetOptions.merge()).await()

            // Index SHA-256 phone lookup if user has a verified phone number
            val phone = firebaseUser.phoneNumber
            if (!phone.isNullOrBlank()) {
                val hash = cryptoManager.sha256Hex(phone)
                db.collection("phoneLookup").document(hash).set(
                    mapOf("uid" to uid, "updatedAt" to FieldValue.serverTimestamp())
                ).await()
            }

            val updatedSnap = db.collection("users").document(uid).get().await()
            val profile = updatedSnap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: UserProfile(uid = uid, displayName = displayName.trim(), username = username, about = about.trim(), publicIdentityKey = publicKey)
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userPath)
            Result.failure(e)
        }
    }

    suspend fun searchUsersByQuery(rawQuery: String): Result<List<UserProfile>> {
        val myUid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val clean = rawQuery.trim().lowercase().removePrefix("@")
        if (clean.isEmpty()) return Result.success(emptyList())

        val path = "usernames"
        return try {
            // Check if query looks like a phone number (exact SHA-256 lookup)
            if (clean.startsWith("+") || clean.all { it.isDigit() } && clean.length >= 7) {
                val normalized = if (clean.startsWith("+")) clean else "+$clean"
                val hash = cryptoManager.sha256Hex(normalized)
                val lookupSnap = db.collection("phoneLookup").document(hash).get().await()
                val foundUid = lookupSnap.getString("uid")
                if (!foundUid.isNullOrBlank() && foundUid != myUid) {
                    val user = getUserProfileOnce(foundUid).getOrNull()
                    return Result.success(listOfNotNull(user))
                }
                return Result.success(emptyList())
            }

            val entries = db.collection("usernames")
                .whereGreaterThanOrEqualTo("username", clean)
                .whereLessThanOrEqualTo("username", "$clean\uf8ff")
                .limit(20)
                .get()
                .await()
                .toObjects(UsernameDirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .filter { it.uid != myUid }

            val profiles = entries.mapNotNull { entry ->
                getUserProfileOnce(entry.uid).getOrNull()
            }
            Result.success(profiles)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun setOnlineStatus(online: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "users/$uid"
        return try {
            val doc = db.collection("users").document(uid)
            val snap = doc.get().await()
            if (snap.exists()) {
                doc.update(
                    mapOf(
                        "online" to online,
                        "lastSeen" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePrivacySettings(
        lastSeen: PrivacyScope,
        photo: PrivacyScope,
        about: PrivacyScope,
        readReceipts: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/private/info"
        return try {
            db.collection("users").document(uid)
                .collection("private").document("info")
                .set(
                    mapOf(
                        "uid" to uid,
                        "privacyLastSeen" to lastSeen.name,
                        "privacyPhoto" to photo.name,
                        "privacyAbout" to about.name,
                        "readReceiptsEnabled" to readReceipts,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun registerFcmToken(deviceId: String, token: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (token.length < 10) return Result.success(Unit)
        val path = "users/$uid/devices/$deviceId"
        return try {
            db.collection("users").document(uid)
                .collection("devices").document(deviceId)
                .set(
                    mapOf(
                        "token" to token,
                        "platform" to "android",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun blockUser(targetUid: String, targetDisplayName: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/blocked/$targetUid"
        return try {
            db.collection("users").document(uid)
                .collection("blocked").document(targetUid)
                .set(
                    mapOf(
                        "blockedUid" to targetUid,
                        "displayName" to targetDisplayName.ifBlank { "User" }.take(80),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun unblockUser(targetUid: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val path = "users/$uid/blocked/$targetUid"
        return try {
            db.collection("users").document(uid)
                .collection("blocked").document(targetUid)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun reportUser(targetUid: String, reason: String, details: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
        val cleanReason = reason.trim().take(200)
        if (cleanReason.length < 3) {
            return Result.failure(IllegalArgumentException("Please enter a valid report reason (min 3 chars)."))
        }
        val reportId = UUID.randomUUID().toString()
        val path = "reports/$reportId"
        return try {
            db.collection("reports").document(reportId).set(
                mapOf(
                    "reporterId" to uid,
                    "targetUid" to targetUid,
                    "reason" to cleanReason,
                    "details" to details.trim().take(1000),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
