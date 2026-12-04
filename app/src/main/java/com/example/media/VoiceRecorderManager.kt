package com.example.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import com.example.core.crypto.CryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class VoiceRecorderState(
    val isRecording: Boolean = false,
    val isLocked: Boolean = false,
    val elapsedMs: Long = 0L,
    val amplitudes: List<Float> = emptyList(),
    val recordedFile: File? = null,
    val encryptedFile: File? = null
)

data class VoicePlaybackState(
    val playingId: String? = null,
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val currentMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f
)

class VoiceRecorderManager(
    private val context: Context,
    private val cryptoManager: CryptoManager
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main)
    private var recorder: MediaRecorder? = null
    private var timerJob: Job? = null
    private var player: MediaPlayer? = null
    private var playbackJob: Job? = null
    private var startTimeMs = 0L

    private val _recorderState = MutableStateFlow(VoiceRecorderState())
    val recorderState: StateFlow<VoiceRecorderState> = _recorderState.asStateFlow()

    private val _playbackState = MutableStateFlow(VoicePlaybackState())
    val playbackState: StateFlow<VoicePlaybackState> = _playbackState.asStateFlow()

    private val voiceDir: File
        get() = File(appContext.filesDir, "voice_notes").apply { mkdirs() }

    fun startRecording(): Result<Unit> {
        return try {
            stopRecordingInternal(discard = true)
            val rawFile = File(voiceDir, "voice_${UUID.randomUUID()}.m4a")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(appContext)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(64_000)
            mr.setAudioSamplingRate(44_100)
            mr.setOutputFile(rawFile.absolutePath)
            mr.prepare()
            mr.start()

            recorder = mr
            startTimeMs = System.currentTimeMillis()
            _recorderState.value = VoiceRecorderState(
                isRecording = true,
                recordedFile = rawFile
            )

            timerJob = scope.launch {
                val bars = mutableListOf<Float>()
                while (isActive && _recorderState.value.isRecording) {
                    val amp = runCatching { (recorder?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0.1f)
                    bars.add(amp.coerceIn(0.08f, 1f))
                    if (bars.size > 40) bars.removeAt(0)
                    _recorderState.value = _recorderState.value.copy(
                        elapsedMs = System.currentTimeMillis() - startTimeMs,
                        amplitudes = bars.toList()
                    )
                    delay(100L)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            stopRecordingInternal(discard = true)
            Result.failure(e)
        }
    }

    fun lockRecording() {
        if (_recorderState.value.isRecording) {
            _recorderState.value = _recorderState.value.copy(isLocked = true)
        }
    }

    fun stopAndFinalize(): VoiceRecorderState {
        val current = _recorderState.value
        val file = current.recordedFile
        val elapsed = current.elapsedMs
        stopRecordingInternal(discard = false)
        if (file == null || !file.exists() || file.length() == 0L) {
            _recorderState.value = VoiceRecorderState()
            return _recorderState.value
        }
        // Encrypt temporary voice file locally as required
        val encFile = File(voiceDir, "${file.nameWithoutExtension}.enc")
        runCatching {
            val encrypted = cryptoManager.encryptLocalFile(file.readBytes())
            encFile.writeBytes(encrypted)
        }
        val finalized = current.copy(
            isRecording = false,
            isLocked = false,
            elapsedMs = elapsed,
            recordedFile = file,
            encryptedFile = if (encFile.exists()) encFile else null
        )
        _recorderState.value = finalized
        return finalized
    }

    fun cancelRecording() {
        stopRecordingInternal(discard = true)
        _recorderState.value = VoiceRecorderState()
    }

    fun clearPreview() {
        _recorderState.value.recordedFile?.delete()
        _recorderState.value.encryptedFile?.delete()
        _recorderState.value = VoiceRecorderState()
    }

    private fun stopRecordingInternal(discard: Boolean) {
        timerJob?.cancel()
        timerJob = null
        try {
            recorder?.apply {
                stop()
                reset()
                release()
            }
        } catch (_: Exception) {
            runCatching { recorder?.release() }
        } finally {
            recorder = null
        }
        if (discard) {
            _recorderState.value.recordedFile?.delete()
            _recorderState.value.encryptedFile?.delete()
        }
    }

    fun togglePlay(id: String, file: File) {
        val current = _playbackState.value
        if (current.playingId == id && player != null) {
            if (current.isPlaying) {
                player?.pause()
                _playbackState.value = current.copy(isPlaying = false)
            } else {
                player?.start()
                _playbackState.value = current.copy(isPlaying = true)
            }
            return
        }
        stopPlayback()
        try {
            val playFile = if (file.extension == "enc") {
                val decrypted = cryptoManager.decryptLocalFile(file.readBytes())
                File(appContext.cacheDir, "tmp_voice_${UUID.randomUUID()}.m4a").apply {
                    writeBytes(decrypted)
                }
            } else file

            val mp = MediaPlayer().apply {
                setDataSource(playFile.absolutePath)
                prepare()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    playbackParams = playbackParams.setSpeed(current.speed)
                }
                start()
            }
            player = mp
            val totalMs = mp.duration.toLong().coerceAtLeast(1L)
            _playbackState.value = VoicePlaybackState(
                playingId = id,
                isPlaying = true,
                progress = 0f,
                currentMs = 0L,
                durationMs = totalMs,
                speed = current.speed
            )
            mp.setOnCompletionListener {
                stopPlayback()
            }
            playbackJob = scope.launch {
                while (isActive && player != null) {
                    val pos = runCatching { player?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)
                    _playbackState.value = _playbackState.value.copy(
                        currentMs = pos,
                        progress = (pos.toFloat() / totalMs).coerceIn(0f, 1f)
                    )
                    delay(100L)
                }
            }
        } catch (_: Exception) {
            stopPlayback()
        }
    }

    fun cyclePlaybackSpeed() {
        val next = when (_playbackState.value.speed) {
            1.0f -> 1.5f
            1.5f -> 2.0f
            else -> 1.0f
        }
        _playbackState.value = _playbackState.value.copy(speed = next)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                player?.let { mp ->
                    val wasPlaying = mp.isPlaying
                    mp.playbackParams = mp.playbackParams.setSpeed(next)
                    if (!wasPlaying) mp.pause()
                }
            }
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        runCatching {
            player?.stop()
            player?.release()
        }
        player = null
        _playbackState.value = _playbackState.value.copy(
            playingId = null,
            isPlaying = false,
            progress = 0f,
            currentMs = 0L
        )
    }
}
