package dev.homedroid

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

sealed interface GeminiStreamEvent {
    data object Loading : GeminiStreamEvent
    data class Streaming(val text: String, val model: String) : GeminiStreamEvent
    data class Success(val text: String, val model: String) : GeminiStreamEvent
}

/**
 * Gemini API client powered by Firebase AI Logic (`Firebase.ai`) and App Check.
 * Uses `gemini-4-hydrogen` (LOW thinking) with split-timeout failover to `gemini-3.5-flash-lite` (MINIMAL).
 */
class GeminiAiClient {
    companion object {
        private const val TAG = "GeminiAiClient"
        const val PRIMARY_MODEL = "gemini-4-hydrogen"
        const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded",
        )

        private const val SYSTEM_PROMPT =
            "You are a concise, practical assistant inside piDroid, an Android self-hosted home server app. " +
                "Help users troubleshoot and configure self-hosted CMS and web apps (WordPress, Drupal, MyBB, Discourse, " +
                "MediaWiki, Grav, DokuWiki, Roundcube, Kanboard, Ghost, Nextcloud, Jellyfin, etc.), Caddy reverse proxies, " +
                "SSH/SFTP, Tailscale, Cloudflare Tunnels, and Alpine/proot services on Android. Keep answers crisp and actionable."
    }

    private fun buildModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = content { text(SYSTEM_PROMPT) },
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen rejects MINIMAL with HTTP 400; LOW minimizes latency safely.
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackModel by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { it in message }
        }
        return false
    }

    fun streamPrompt(prompt: String): Flow<GeminiStreamEvent> = flow {
        emit(GeminiStreamEvent.Loading)
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotEmpty()) { "Prompt must not be empty." }

        val result: Pair<String, String> = try {
            val text = withTimeout(PRIMARY_TIMEOUT_MS) {
                val buffer = StringBuilder()
                primaryModel.generateContentStream(cleanPrompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                        emit(GeminiStreamEvent.Streaming(buffer.toString(), PRIMARY_MODEL))
                    }
                }
                buffer.toString()
            }
            text to PRIMARY_MODEL
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
            runFallback(cleanPrompt) { partial ->
                emit(GeminiStreamEvent.Streaming(partial, FALLBACK_MODEL))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
            runFallback(cleanPrompt) { partial ->
                emit(GeminiStreamEvent.Streaming(partial, FALLBACK_MODEL))
            }
        }

        if (result.first.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response.")
        }
        emit(GeminiStreamEvent.Success(result.first, result.second))
    }

    private suspend fun runFallback(
        prompt: String,
        onChunk: suspend (String) -> Unit
    ): Pair<String, String> {
        val text = withTimeout(FALLBACK_TIMEOUT_MS) {
            val buffer = StringBuilder()
            fallbackModel.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onChunk(buffer.toString())
                }
            }
            buffer.toString()
        }
        return text to FALLBACK_MODEL
    }
}
