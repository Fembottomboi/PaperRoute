package com.example.ui.components

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

class VoiceInputActions(
    val start: () -> Unit,
    val stop: () -> Unit
)

@Composable
fun rememberVoiceInputActions(
    onListeningChanged: (Boolean) -> Unit,
    onPartialText: (String) -> Unit,
    onFinalText: (String) -> Unit,
    onNotice: (String) -> Unit
): VoiceInputActions {
    val context = LocalContext.current
    val listeningCb by rememberUpdatedState(onListeningChanged)
    val partialCb by rememberUpdatedState(onPartialText)
    val finalCb by rememberUpdatedState(onFinalText)
    val noticeCb by rememberUpdatedState(onNotice)

    val speechIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        listeningCb(false)
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                finalCb(text)
            }
        }
    }

    val directAvailable = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognizer = remember(context, directAvailable) {
        if (directAvailable) SpeechRecognizer.createSpeechRecognizer(context) else null
    }

    DisposableEffect(recognizer) {
        if (recognizer != null) {
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listeningCb(true)
                    noticeCb("")
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    listeningCb(false)
                }

                override fun onError(error: Int) {
                    listeningCb(false)
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch speech — tap mic to try again."
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Speech network error."
                        else -> "Voice input unavailable ($error)."
                    }
                    noticeCb(msg)
                }

                override fun onResults(results: Bundle?) {
                    listeningCb(false)
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (spoken.isNotEmpty()) {
                        finalCb(spoken)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        partialCb(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }
        onDispose {
            recognizer?.destroy()
        }
    }

    return remember(recognizer, speechIntentLauncher, context) {
        VoiceInputActions(
            start = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your route shorthand rule...")
                }
                if (recognizer != null) {
                    listeningCb(true)
                    noticeCb("")
                    recognizer.startListening(intent)
                } else {
                    try {
                        noticeCb("")
                        speechIntentLauncher.launch(intent)
                    } catch (_: Exception) {
                        listeningCb(false)
                        noticeCb("No speech recognition service installed on this device.")
                    }
                }
            },
            stop = {
                listeningCb(false)
                recognizer?.stopListening()
            }
        )
    }
}
