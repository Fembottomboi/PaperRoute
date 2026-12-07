package com.example.ai

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "GeminiAudioPlayer"
private const val DEFAULT_SAMPLE_RATE = 24000

class GeminiAudioPlayer {
    @Volatile
    private var activeTrack: AudioTrack? = null

    suspend fun playPcmAudio(audioBytes: ByteArray, mimeType: String) = withContext(Dispatchers.IO) {
        stop()
        if (audioBytes.isEmpty()) return@withContext

        // Strip 44-byte RIFF/WAV header if Gemini returns audio/wav or audio/x-wav
        val isWav = mimeType.contains("wav", ignoreCase = true) &&
            audioBytes.size > 44 &&
            audioBytes[0] == 'R'.code.toByte() &&
            audioBytes[1] == 'I'.code.toByte() &&
            audioBytes[2] == 'F'.code.toByte() &&
            audioBytes[3] == 'F'.code.toByte()

        val sampleRate = if (isWav) {
            ((audioBytes[24].toInt() and 0xFF)) or
                ((audioBytes[25].toInt() and 0xFF) shl 8) or
                ((audioBytes[26].toInt() and 0xFF) shl 16) or
                ((audioBytes[27].toInt() and 0xFF) shl 24)
        } else {
            parseRateFromMime(mimeType) ?: DEFAULT_SAMPLE_RATE
        }.coerceIn(8000, 48000)

        val pcmOffset = if (isWav) 44 else 0
        val pcmLength = audioBytes.size - pcmOffset
        if (pcmLength <= 0) return@withContext

        val minBufSize = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            var offset = pcmOffset
            val chunkSize = minBufSize
            while (offset < audioBytes.size && activeTrack === track) {
                val toWrite = minOf(chunkSize, audioBytes.size - offset)
                val written = track.write(audioBytes, offset, toWrite)
                if (written <= 0) break
                offset += written
            }
            if (activeTrack === track) {
                // Allow trailing buffer to finish playing cleanly
                val remainingMs = ((minBufSize.toLong() * 1000L) / (sampleRate * 2L)).coerceIn(80L, 450L)
                kotlinx.coroutines.delay(remainingMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack playback error", e)
        } finally {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.stop()
                }
                track.release()
            } catch (_: Exception) {
            }
            if (activeTrack === track) {
                activeTrack = null
            }
        }
    }

    fun stop() {
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            try {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun parseRateFromMime(mimeType: String): Int? {
        val match = Regex("rate=(\\d+)").find(mimeType) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()
    }
}
