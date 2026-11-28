package com.autonavi.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * 마이크를 켜두는 동안 계속 듣고, 말이 끊길 때마다 한 문장(=주소 하나)을 콜백한다.
 * stop() 을 부를 때까지 인식기를 자동으로 다시 시작한다.
 */
class VoiceCollector(
    context: Context,
    private val onPhrase: (String) -> Unit,
    private val onPartial: (String) -> Unit,
    private val onFatal: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    var active = false
        private set

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    private val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        // 주소 사이에 잠깐 쉬어도 끊기도록, 너무 길게 기다리지 않게
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)

    fun start() {
        if (active) return
        active = true
        listen()
    }

    fun stop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        recognizer = null
        onPartial("")
    }

    private fun listen() {
        if (!active) return
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
                setRecognitionListener(listener)
            }
        }
        runCatching { recognizer?.startListening(intent) }
            .onFailure { restart(500) }
    }

    private fun restart(delayMs: Long) {
        if (!active) return
        handler.postDelayed({ listen() }, delayMs)
    }

    private val listener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            onPartial("")
            if (!text.isNullOrBlank()) onPhrase(text.trim())
            restart(100)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.let(onPartial)
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    stop(); onFatal("마이크 권한이 필요합니다")
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> {
                    // 인식기를 새로 만들어 다시 시도
                    recognizer?.let { runCatching { it.destroy() } }
                    recognizer = null
                    restart(400)
                }
                else -> restart(200) // 말이 없거나(타임아웃) 못 알아들은 경우 계속 듣기
            }
        }

        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    companion object {
        private val SPLIT = Regex("\\s*(?:,|그리고|다음 주소는?|다음은|다음)\\s*")

        /** "강남역 그리고 서울역" 처럼 한 번에 이어 말한 것도 나눈다. */
        fun splitPhrases(text: String): List<String> =
            text.split(SPLIT).map { it.trim().trimEnd('.').trim() }.filter { it.length >= 2 }
    }
}
