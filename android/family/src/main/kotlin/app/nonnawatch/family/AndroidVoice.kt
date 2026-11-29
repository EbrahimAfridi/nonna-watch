package app.nonnawatch.family

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Records with Android's MediaRecorder: AAC, mono, 32 kbit/s, so 10 s is about 40 KB. The file
 * lives in the app's cache only while recording and is deleted as soon as it is read.
 */
class MediaVoiceRecorder(private val context: Context) : VoiceRecorder {
    private val file = File(context.cacheDir, "checkin_recording.m4a")
    private var recorder: MediaRecorder? = null

    // The Record button asks for the microphone permission before it calls this.
    @SuppressLint("MissingPermission")
    override fun start() {
        cancel()
        val made = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            made.setAudioChannels(1)
            made.setAudioSamplingRate(44_100)
            made.setAudioEncodingBitRate(32_000)
            made.setOutputFile(file.absolutePath)
            made.prepare()
            made.start()
            recorder = made
        } catch (e: Exception) {
            made.release()
            file.delete()
            throw e
        }
    }

    override fun stop(): ByteArray {
        val running = recorder ?: error("not recording")
        recorder = null
        try {
            running.stop() // throws when stopped before any sound was written
        } finally {
            running.release()
        }
        return try {
            file.readBytes()
        } finally {
            file.delete()
        }
    }

    override fun cancel() {
        recorder?.let {
            runCatching { it.stop() }
            it.release()
        }
        recorder = null
        file.delete()
    }
}

/** Plays a recording through the phone's media sound; the file is deleted after. */
class MediaVoicePlayer(private val context: Context) : VoicePlayer {
    override suspend fun play(audio: ByteArray) {
        val file = File(context.cacheDir, "checkin_playback.m4a")
        withContext(Dispatchers.IO) { file.writeBytes(audio) }
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.setDataSource(file.absolutePath)
            suspendCancellableCoroutine { done ->
                player.setOnPreparedListener { it.start() }
                player.setOnCompletionListener { if (done.isActive) done.resume(Unit) }
                player.setOnErrorListener { _, what, extra ->
                    if (done.isActive) {
                        done.resumeWithException(IllegalStateException("the phone could not play it ($what/$extra)"))
                    }
                    true
                }
                player.prepareAsync()
            }
        } finally {
            player.release()
            file.delete()
        }
    }
}
