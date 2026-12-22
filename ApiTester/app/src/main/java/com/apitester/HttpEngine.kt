package com.apitester

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The request can't be sent as written; the message is meant for the user. */
class InvalidRequestException(message: String) : Exception(message)

class HttpEngine(private val maxBodyBytes: Long = 5L * 1024 * 1024) {
    private val baseClient = OkHttpClient()

    /** Sends [request]. Cancelling the coroutine aborts the call. */
    suspend fun send(request: ApiRequest): ApiResponse {
        val timeout = request.timeoutSeconds.coerceAtLeast(1).toLong()
        val client = baseClient.newBuilder()
            .followRedirects(request.followRedirects)
            .followSslRedirects(request.followRedirects)
            .connectTimeout(timeout, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.SECONDS)
            .writeTimeout(timeout, TimeUnit.SECONDS)
            .callTimeout(timeout, TimeUnit.SECONDS)
            .apply { if (request.allowUntrustedCertificates) trustEveryServer() }
            .build()
        val call = client.newCall(buildRequest(request))
        val start = System.nanoTime()
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    // Any throwable must reach the caller, or the UI would show "loading" forever.
                    val result = runCatching { response.use { read(it, start) } }
                    result.fold(continuation::resume, continuation::resumeWithException)
                }
            })
        }
    }

    private fun read(response: Response, startNanos: Long): ApiResponse {
        val source = response.body.source()
        val buffer = Buffer()
        // One byte over the limit tells a body of exactly the limit from a longer one.
        while (buffer.size <= maxBodyBytes) {
            if (source.read(buffer, maxBodyBytes + 1 - buffer.size) == -1L) break
        }
        val durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
        val truncated = buffer.size > maxBodyBytes
        val size = minOf(buffer.size, maxBodyBytes)
        val bytes = buffer.readByteArray(size)
        val type = response.body.contentType()
        val text = if (isText(type, bytes)) String(bytes, type?.charset() ?: Charsets.UTF_8) else null
        return ApiResponse(
            status = response.code,
            reason = response.message,
            protocol = response.protocol.toString(),
            finalUrl = response.request.url.toString(),
            headers = response.headers.toList(),
            text = text,
            prettyText = text?.takeIf { looksLikeJson(type, it) }?.let(::indentJson),
            sizeBytes = size,
            truncated = truncated,
            durationMs = durationMs,
        )
    }

    private fun isText(type: MediaType?, bytes: ByteArray): Boolean {
        if (type?.charset() != null || type?.type == "text") return true
        return (0 until minOf(bytes.size, 8000)).none { bytes[it] == 0.toByte() } &&
            type?.type !in setOf("image", "audio", "video", "font") || type?.subtype == "svg+xml"
    }

    private fun looksLikeJson(type: MediaType?, text: String): Boolean {
        val first = text.firstOrNull { !it.isWhitespace() }
        if (first != '{' && first != '[') return false
        return type?.subtype?.contains("json") == true || jsonError(text) == null
    }
}

fun buildRequest(request: ApiRequest): Request {
    val auth = request.auth
    val url = parseUrl(request.url).newBuilder().apply {
        request.params.filter { it.isActive }.forEach { addQueryParameter(it.name.trim(), it.value) }
    }.build()
    val builder = Request.Builder().url(url)

    fun header(name: String, value: String, add: Boolean = false) = try {
        if (add) builder.addHeader(name.trim(), value.trim()) else builder.header(name.trim(), value.trim())
    } catch (_: IllegalArgumentException) {
        // OkHttp's own message can include the value, which may be a secret.
        throw InvalidRequestException("Header \"${name.trim()}\" has characters that HTTP headers don't allow.")
    }

    when (auth.type) {
        AuthType.NONE -> Unit
        AuthType.BEARER -> header("Authorization", "Bearer ${auth.token.trim()}")
        AuthType.BASIC ->
            header("Authorization", Credentials.basic(auth.username, auth.password, Charsets.UTF_8))
        AuthType.API_KEY -> {
            if (auth.keyName.isBlank()) throw InvalidRequestException("Enter a header name for the API key.")
            header(auth.keyName, auth.keyValue)
        }
    }

    var body: RequestBody? = null
    if (request.allowsBody) {
        // The body carries no media type of its own, so a Content-Type in the headers list wins.
        when (request.bodyType) {
            BodyType.NONE -> if (request.method in setOf("POST", "PUT", "PATCH")) {
                body = ByteArray(0).toRequestBody()
            }
            BodyType.JSON -> {
                header("Content-Type", "application/json")
                body = request.body.toByteArray().toRequestBody()
            }
            BodyType.TEXT -> {
                header("Content-Type", "text/plain; charset=utf-8")
                body = request.body.toByteArray().toRequestBody()
            }
            BodyType.FORM -> {
                header("Content-Type", "application/x-www-form-urlencoded")
                body = encodeForm(request.form).toByteArray().toRequestBody()
            }
        }
    }

    // Listed headers replace the automatic ones, but may repeat among themselves.
    val listed = request.headers.filter { it.isActive }
    listed.forEach { builder.removeHeader(it.name.trim()) }
    listed.forEach { header(it.name, it.value, add = true) }
    return builder.method(request.method, body).build()
}

fun encodeForm(fields: List<KeyValue>): String {
    val form = FormBody.Builder().apply {
        fields.filter { it.isActive }.forEach { add(it.name.trim(), it.value) }
    }.build()
    return Buffer().also(form::writeTo).readUtf8()
}

private val LOCAL_HOST = Regex("""^(localhost|\d{1,3}(\.\d{1,3}){3}|\[.*])(:|/|\?|$).*""", RegexOption.IGNORE_CASE)

/** Accepts URLs without a scheme: http for localhost and IP addresses, https for the rest. */
fun parseUrl(input: String): HttpUrl {
    val text = input.trim()
    if (text.isEmpty()) throw InvalidRequestException("Enter a URL.")
    val full = when {
        "://" in text.substringBefore('?') -> text
        LOCAL_HOST.matches(text) -> "http://$text"
        else -> "https://$text"
    }
    return full.toHttpUrlOrNull()
        ?: throw InvalidRequestException("That URL isn't valid. It should look like https://api.example.com/users")
}

/** Whether the server was refused only because its certificate can't be trusted or names another host. */
fun isUntrustedCertificate(error: Throwable): Boolean =
    error is SSLPeerUnverifiedException ||
        error is SSLException && generateSequence<Throwable>(error) { it.cause }.take(10)
            .any { it is CertificateException || it is CertPathValidatorException }

fun describeError(error: Throwable, timeoutSeconds: Int): String = when (error) {
    is InvalidRequestException -> error.message!!
    is UnknownHostException -> "Couldn't find that host. Check the address and your connection."
    is InterruptedIOException -> "No complete response within $timeoutSeconds s."
    is ConnectException -> "Couldn't connect. ${error.message.orEmpty()}"
    is SSLException -> {
        val summary =
            if (isUntrustedCertificate(error)) "The server's certificate isn't trusted." else "Secure connection failed."
        "$summary ${error.message.orEmpty()}"
    }
    else -> "Request failed. ${error.message ?: error.javaClass.simpleName}"
}.trim()
