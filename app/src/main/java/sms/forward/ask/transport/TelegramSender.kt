package sms.forward.ask.transport

import org.json.JSONObject
import sms.forward.ask.domain.MessageFormatter
import sms.forward.ask.domain.TelegramSplitResult
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection

class TelegramSender {

    fun send(
        botToken: String,
        chatId: String,
        formattedText: String,
        deadlineProviderMs: () -> Long,
        activeConnRef: AtomicReference<HttpsURLConnection?>
    ): Result<String> {
        val split = MessageFormatter.splitForTelegram(formattedText)
        val chunks = when (split) {
            is TelegramSplitResult.Parts -> split.chunks
            TelegramSplitResult.ExceedsBound -> {
                return Result.failure(IllegalArgumentException("Telegram failed: Message exceeds length limit"))
            }
        }

        val cleanToken = botToken.trim()
        val cleanChatId = chatId.trim()

        for (chunk in chunks) {
            val remainingMs = deadlineProviderMs()
            if (remainingMs < 300L) {
                return Result.failure(IllegalStateException("Telegram failed: Deadline exceeded"))
            }

            val result = sendSingleChunk(
                token = cleanToken,
                chatId = cleanChatId,
                text = chunk,
                remainingMs = remainingMs,
                activeConnRef = activeConnRef
            )
            if (result.isFailure) {
                return result
            }
        }

        return Result.success(
            if (chunks.size == 1) "Telegram sent" else "Telegram sent (${chunks.size} parts)"
        )
    }

    private fun sendSingleChunk(
        token: String,
        chatId: String,
        text: String,
        remainingMs: Long,
        activeConnRef: AtomicReference<HttpsURLConnection?>
    ): Result<String> {
        var conn: HttpsURLConnection? = null
        return try {
            val url = URL("https://api.telegram.org/bot$token/sendMessage")
            conn = (url.openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                connectTimeout = minOf(3_000L, remainingMs).toInt().coerceAtLeast(300)
                readTimeout = remainingMs.toInt().coerceAtLeast(300)
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            activeConnRef.set(conn)

            val payload = JSONObject().apply {
                put("chat_id", chatId)
                put("text", text)
            }.toString().toByteArray(StandardCharsets.UTF_8)

            conn.outputStream.use { out ->
                out.write(payload)
                out.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bodyText = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code == 429) {
                return Result.failure(IOException("Telegram failed: HTTP 429 rate limit"))
            }
            if (code !in 200..299) {
                return Result.failure(IOException("Telegram failed: HTTP $code"))
            }

            val ok = runCatching { JSONObject(bodyText).optBoolean("ok", false) }.getOrDefault(false)
            if (!ok) {
                return Result.failure(IOException("Telegram failed: API rejected request"))
            }

            Result.success("Telegram sent")
        } catch (_: SocketTimeoutException) {
            Result.failure(IOException("Telegram failed: Timeout"))
        } catch (_: IOException) {
            Result.failure(IOException("Telegram failed: Network/offline error"))
        } catch (_: Throwable) {
            Result.failure(IllegalStateException("Telegram failed: Unexpected error"))
        } finally {
            activeConnRef.compareAndSet(conn, null)
            runCatching { conn?.disconnect() }
        }
    }
}
