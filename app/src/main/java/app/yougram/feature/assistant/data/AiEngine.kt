package app.yougram.feature.assistant.data

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/**
 * Обёртка над MediaPipe LlmInference. Модель тяжёлая: создаём лениво, один экземпляр,
 * закрываем через [close], когда ассистент не нужен.
 * Один запрос за раз: LlmInference не поддерживает параллельную генерацию.
 */
class AiEngine(
    context: Context,
    private val modelFile: File,
    val template: AiChatTemplate = AiChatTemplate.fromBuildConfig(),
    private val maxTokens: Int = 1280, // = ekv1280 в имени файла модели
) {
    private val appContext = context.applicationContext
    @Volatile private var llm: LlmInference? = null

    private suspend fun ensureLoaded(): LlmInference = withContext(Dispatchers.Default) {
        llm ?: synchronized(this@AiEngine) {
            llm ?: LlmInference.createFromOptions(
                appContext,
                LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelFile.absolutePath)
                    .setMaxTokens(maxTokens)
                    .setMaxTopK(TOP_K)
                    .build(),
            ).also { llm = it }
        }
    }

    /**
     * Сессия с «трезвыми» параметрами семплирования. По умолчанию MediaPipe берёт temperature ≈ 0.8 и topK 40 —
     * для маленьких моделей это и есть источник бреда и выдуманных фактов. Промпт каждый раз собирается целиком
     * из истории, поэтому сессия одноразовая.
     */
    private fun newSession(engine: LlmInference): LlmInferenceSession =
        LlmInferenceSession.createFromOptions(
            engine,
            LlmInferenceSession.LlmInferenceSessionOptions.builder()
                .setTemperature(TEMPERATURE)
                .setTopK(TOP_K)
                .setTopP(TOP_P)
                .build(),
        )

    /** Полный ответ одним куском (шаблон применяется здесь, стоп-токены вырезаются). */
    suspend fun ask(system: String, history: List<AiTurn>): String {
        val engine = ensureLoaded()
        val prompt = template.build(system, history)
        return withContext(Dispatchers.Default) {
            val session = newSession(engine)
            try {
                session.addQueryChunk(prompt)
                template.clean(session.generateResponse())
            } finally {
                session.close()
            }
        }
    }

    /** Потоковый ответ: каждое значение — накопленный текст на данный момент. */
    fun stream(system: String, history: List<AiTurn>): Flow<String> = callbackFlow {
        val engine = ensureLoaded()
        val prompt = template.build(system, history)
        val acc = StringBuilder()
        val session = newSession(engine)
        session.addQueryChunk(prompt)
        session.generateResponseAsync { part, done ->
            acc.append(part)
            trySend(template.clean(acc.toString()))
            if (done) {
                close()
                // Закрываем сессию вне колбэка генерации.
                Thread { runCatching { session.close() } }.start()
            }
        }
        awaitClose { }
    }

    private companion object {
        const val TEMPERATURE = 0.35f
        const val TOP_K = 30
        const val TOP_P = 0.9f
    }

    fun close() {
        synchronized(this) {
            llm?.close()
            llm = null
        }
    }
}
