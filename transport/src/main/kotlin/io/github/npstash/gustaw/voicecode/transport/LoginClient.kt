package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.model.LoginError
import io.github.npstash.gustaw.voicecode.core.model.LoginRequest
import io.github.npstash.gustaw.voicecode.core.model.LoginResult
import io.github.npstash.gustaw.voicecode.core.model.Wire
import io.github.npstash.gustaw.voicecode.core.ports.LoginOutcome
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** The answer of the login endpoint as HTTP gives it. */
class HttpAnswer(val status: Int, val body: String, val retryAfter: String?)

/** Turns the HTTP answer of the login endpoint into the outcome of the login. */
fun loginOutcome(answer: HttpAnswer): LoginOutcome {
    val error: LoginError? = Wire.parseLoginError(text = answer.body)
    val message: String = error?.message ?: "HTTP ${answer.status}"
    return when (answer.status) {
        HttpURLConnection.HTTP_OK -> {
            val result: LoginResult? = Wire.parseLoginResult(text = answer.body)
            if (result == null) {
                LoginOutcome.Unavailable(message = "The answer of the service is not valid")
            } else {
                LoginOutcome.Success(result = result)
            }
        }
        HttpURLConnection.HTTP_BAD_REQUEST -> LoginOutcome.BadRequest(message = message)
        HttpURLConnection.HTTP_UNAUTHORIZED -> LoginOutcome.Rejected(message = message)
        HTTP_TOO_MANY_REQUESTS -> LoginOutcome.Blocked(
            message = message,
            retryAfterS = error?.retryAfterS ?: answer.retryAfter?.trim()?.toLongOrNull(),
        )
        else -> LoginOutcome.Unavailable(message = message)
    }
}

private const val HTTP_TOO_MANY_REQUESTS: Int = 429
private const val LOGIN_PATH: String = "/v1/login"
private const val BODY_MAX: Int = 65536

/** Sends the login to the login endpoint of the service, with HTTPS only. */
internal class LoginClient {
    suspend fun login(serviceUrl: String, request: LoginRequest, timeout: Duration): LoginOutcome {
        if (!serviceUrl.startsWith("https://")) {
            return LoginOutcome.Unavailable(message = "The address of the service is not an https:// address")
        }
        return try {
            runInterruptible(Dispatchers.IO) {
                loginOutcome(answer = post(url = URL(serviceUrl.trimEnd('/') + LOGIN_PATH), request = request, timeout = timeout))
            }
        } catch (error: IOException) {
            // The message of the error has the host and the cause, and no part of the request.
            LoginOutcome.Unavailable(message = error.message ?: error.javaClass.simpleName)
        }
    }

    private fun post(url: URL, request: LoginRequest, timeout: Duration): HttpAnswer {
        val connection: HttpURLConnection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = timeout.inWholeMilliseconds.toInt()
            connection.readTimeout = timeout.inWholeMilliseconds.toInt()
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(Wire.loginRequest(request = request).toByteArray()) }
            val status: Int = connection.responseCode
            val stream: InputStream? = if (status < HttpURLConnection.HTTP_BAD_REQUEST) connection.inputStream else connection.errorStream
            val body: String = stream?.use { String(it.readNBytes(BODY_MAX)) }.orEmpty()
            return HttpAnswer(status = status, body = body, retryAfter = connection.getHeaderField("Retry-After"))
        } finally {
            connection.disconnect()
        }
    }
}
