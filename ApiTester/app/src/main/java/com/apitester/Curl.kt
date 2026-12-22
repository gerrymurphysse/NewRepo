package com.apitester

import okio.Buffer
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.ceil

/** Options without a value that change nothing about the request itself. */
private val IGNORED_FLAGS = setOf(
    "-s", "--silent", "-S", "--show-error", "-v", "--verbose", "-i", "--include", "--show-headers",
    "-f", "--fail", "--fail-with-body", "-N", "--no-buffer", "-g", "--globoff", "-#", "--progress-bar",
    "-O", "--remote-name", "--compressed", "--http1.1", "--http2", "-4", "--ipv4", "-6", "--ipv6",
)

/** The same, but followed by a value. */
private val IGNORED_WITH_VALUE = setOf(
    "-o", "--output", "-w", "--write-out", "--connect-timeout", "--retry", "--retry-delay", "-D", "--dump-header",
)

private val SHORT_WITH_VALUE = "XHdumAeboFTwD".toSet()

private const val FORM_TYPE = "application/x-www-form-urlencoded"

/** Reads a curl command. Throws [InvalidRequestException] rather than dropping part of the request. */
fun parseCurl(command: String): ApiRequest {
    val tokens = ArrayDeque(expandShortOptions(splitShell(command).dropWhile { it == "$" }))
    if (tokens.removeFirstOrNull()?.removeSuffix(".exe") != "curl") {
        throw InvalidRequestException("The command should start with \"curl\".")
    }

    var url: String? = null
    var method: String? = null
    var user: String? = null
    var data: String? = null
    var json = false
    var asQuery = false
    var head = false
    var headers = emptyList<KeyValue>()
    var request = ApiRequest(followRedirects = false)

    fun addData(text: String, separator: String = "&") {
        data = data?.let { it + separator + text } ?: text
    }

    while (tokens.isNotEmpty()) {
        val option = tokens.removeFirst()
        fun value() = tokens.removeFirstOrNull() ?: throw InvalidRequestException("$option needs a value after it.")
        fun inlineValue() = value().also {
            if (it.startsWith("@")) throw InvalidRequestException("Reading data from a file ($it) isn't supported.")
        }
        fun setUrl(text: String) {
            if (url != null) throw InvalidRequestException("The command has more than one URL.")
            url = text
        }
        when (option) {
            "--url" -> setUrl(value())
            "-X", "--request" -> method = value().uppercase()
            "-I", "--head" -> head = true
            "-G", "--get" -> asQuery = true
            "-L", "--location" -> request = request.copy(followRedirects = true)
            "-k", "--insecure" -> request = request.copy(allowUntrustedCertificates = true)
            "-m", "--max-time" -> {
                val seconds = value().toDoubleOrNull() ?: throw InvalidRequestException("$option needs a number.")
                if (seconds > 0) request = request.copy(timeoutSeconds = ceil(seconds).toInt())
            }
            "-H", "--header" -> parseHeader(inlineValue())?.let { headers += it }
            "-A", "--user-agent" -> headers += KeyValue("User-Agent", value())
            "-e", "--referer" -> headers += KeyValue("Referer", value())
            "-b", "--cookie" -> {
                val cookie = value()
                if ('=' !in cookie) throw InvalidRequestException("Reading cookies from a file isn't supported.")
                headers += KeyValue("Cookie", cookie)
            }
            "-u", "--user" -> user = value()
            "-d", "--data", "--data-ascii", "--data-binary" -> addData(inlineValue())
            "--data-raw" -> addData(value())
            "--data-urlencode" -> addData(urlEncodeData(value()))
            "--json" -> {
                json = true
                addData(inlineValue(), separator = "")
            }
            "-F", "--form", "--form-string", "-T", "--upload-file" ->
                throw InvalidRequestException("File and multipart uploads ($option) aren't supported.")
            in IGNORED_FLAGS -> Unit
            in IGNORED_WITH_VALUE -> value()
            else -> {
                if (option.startsWith("-")) throw InvalidRequestException("The curl option $option isn't supported.")
                setUrl(option)
            }
        }
    }

    var address = url ?: throw InvalidRequestException("The command has no URL.")
    // curl assumes http, unlike this app.
    if ("://" !in address.substringBefore('?') && !address.startsWith("{{")) address = "http://$address"
    if (asQuery) {
        data?.let { address += (if ('?' in address) "&" else "?") + it }
        data = null
    }

    fun hasHeader(name: String) = headers.any { it.name.equals(name, ignoreCase = true) }
    if (json) {
        if (!hasHeader("Content-Type")) headers += KeyValue("Content-Type", "application/json")
        if (!hasHeader("Accept")) headers += KeyValue("Accept", "application/json")
    }

    request = request.copy(
        method = method ?: if (head) "HEAD" else if (data != null) "POST" else "GET",
        url = address,
        headers = headers,
    )
    val credentials = user
    if (credentials != null) {
        request = request.copy(
            auth = Auth(
                AuthType.BASIC,
                username = credentials.substringBefore(':'),
                password = credentials.substringAfter(':', ""),
            ),
        )
    } else {
        val bearer = headers.singleOrNull { it.name.equals("Authorization", ignoreCase = true) }
            ?.takeIf { it.value.startsWith("Bearer ") }
        if (bearer != null) {
            request = request.copy(
                auth = Auth(AuthType.BEARER, token = bearer.value.removePrefix("Bearer ")),
                headers = headers - bearer,
            )
        }
    }
    return data?.let { withBody(request, it) } ?: request
}

private fun withBody(request: ApiRequest, data: String): ApiRequest {
    if (!request.allowsBody) {
        throw InvalidRequestException("${request.method} requests with a body aren't supported.")
    }
    val typeHeader = request.headers.firstOrNull { it.name.equals("Content-Type", ignoreCase = true) }
    val type = typeHeader?.value ?: FORM_TYPE
    if (type.equals("application/json", ignoreCase = true)) {
        return request.copy(bodyType = BodyType.JSON, body = data, headers = request.headers - typeHeader!!)
    }
    if (type.contains("json", ignoreCase = true)) return request.copy(bodyType = BodyType.JSON, body = data)
    if (type.equals(FORM_TYPE, ignoreCase = true)) {
        // Shown as fields only if they would be sent just as the command has them.
        val fields = parseForm(data)
        if (fields != null && encodeForm(fields) == data.replace("%20", "+")) {
            return request.copy(
                bodyType = BodyType.FORM,
                form = fields,
                headers = request.headers.filter { it != typeHeader },
            )
        }
    }
    val headers = if (typeHeader == null) request.headers + KeyValue("Content-Type", FORM_TYPE) else request.headers
    return request.copy(bodyType = BodyType.TEXT, body = data, headers = headers)
}

private fun parseForm(data: String): List<KeyValue>? = try {
    data.split('&').filter { it.isNotEmpty() }.map {
        KeyValue(
            URLDecoder.decode(it.substringBefore('='), "UTF-8"),
            URLDecoder.decode(it.substringAfter('=', ""), "UTF-8"),
        )
    }
} catch (_: IllegalArgumentException) {
    null
}

/** Returns null for "Name:", which tells curl to leave out one of its own headers. */
private fun parseHeader(text: String): KeyValue? {
    if (':' !in text) {
        if (text.endsWith(";")) return KeyValue(text.dropLast(1).trim(), "")
        throw InvalidRequestException("A header should look like \"Name: value\".")
    }
    val value = text.substringAfter(':').trim()
    return if (value.isEmpty()) null else KeyValue(text.substringBefore(':').trim(), value)
}

private fun urlEncodeData(text: String): String {
    val mark = text.indexOfFirst { it == '=' || it == '@' }
    if (mark >= 0 && text[mark] == '@') {
        throw InvalidRequestException("Reading data from a file isn't supported.")
    }
    fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    return when {
        mark < 0 -> encode(text)
        mark == 0 -> encode(text.drop(1))
        else -> text.substring(0, mark + 1) + encode(text.substring(mark + 1))
    }
}

/** Turns "-sXPOST" into "-s", "-X", "POST". Values that follow an option are left alone. */
private fun expandShortOptions(tokens: List<String>): List<String> = buildList {
    val valueOptions = IGNORED_WITH_VALUE + setOf(
        "--url", "--request", "--max-time", "--header", "--user-agent", "--referer", "--cookie", "--user", "--data",
        "--data-ascii", "--data-binary", "--data-raw", "--data-urlencode", "--json", "--form", "--form-string",
        "--upload-file",
    )
    var isValue = false
    for (token in tokens) {
        if (isValue || !token.startsWith("-") || token.startsWith("--") || token.length == 1) {
            add(token)
            isValue = !isValue && token in valueOptions
            continue
        }
        for (i in 1 until token.length) {
            add("-" + token[i])
            if (token[i] in SHORT_WITH_VALUE) {
                if (i + 1 < token.length) add(token.substring(i + 1)) else isValue = true
                break
            }
        }
    }
}

/** Splits a command as a POSIX shell would, up to the first pipe. */
private fun splitShell(command: String): List<String> {
    val tokens = mutableListOf<String>()
    var current: StringBuilder? = null
    var i = 0

    fun next(): Char {
        if (i >= command.length) throw InvalidRequestException("The command ends inside a quote.")
        return command[i++]
    }

    while (i < command.length) {
        val c = command[i++]
        if (c == '|') break
        if (c.isWhitespace()) {
            current?.let { tokens += it.toString() }
            current = null
            continue
        }
        if (c == '\\') {
            if (i >= command.length) break
            if (command.startsWith("\r\n", i)) i += 2
            else if (command[i] == '\n') i++
            else current = (current ?: StringBuilder()).append(command[i++])
            continue
        }
        val out = current ?: StringBuilder().also { current = it }
        when {
            c == '\'' -> while (true) {
                val q = next()
                if (q == '\'') break
                out.append(q)
            }
            c == '"' -> while (true) {
                val q = next()
                if (q == '"') break
                if (q != '\\') {
                    out.append(q)
                    continue
                }
                val escaped = next()
                if (escaped == '\n') continue
                if (escaped !in "\"\\$`") out.append('\\')
                out.append(escaped)
            }
            c == '$' && i < command.length && command[i] == '\'' -> {
                i++
                while (true) {
                    val q = next()
                    if (q == '\'') break
                    if (q != '\\') {
                        out.append(q)
                        continue
                    }
                    when (val escaped = next()) {
                        'n' -> out.append('\n')
                        't' -> out.append('\t')
                        'r' -> out.append('\r')
                        'u', 'x' -> {
                            val digits = command.drop(i).take(if (escaped == 'u') 4 else 2)
                                .takeWhile { it.digitToIntOrNull(16) != null }
                            if (digits.isEmpty()) out.append('\\').append(escaped)
                            else out.append(digits.toInt(16).toChar())
                            i += digits.length
                        }
                        else -> {
                            if (escaped !in "'\"\\?") out.append('\\')
                            out.append(escaped)
                        }
                    }
                }
            }
            else -> out.append(c)
        }
    }
    current?.let { tokens += it.toString() }
    return tokens
}

/** Writes a curl command for a POSIX shell. Variables must already be filled in. */
fun toCurl(request: ApiRequest): String {
    val built = buildRequest(request)
    fun quote(text: String) = "'" + text.replace("'", "'\\''") + "'"

    val parts = mutableListOf("curl " + quote(built.url.toString()))
    if (built.method == "HEAD") parts += "--head" else if (built.method != "GET") parts += "-X ${built.method}"
    for ((name, value) in built.headers) {
        parts += "-H " + quote(if (value.isEmpty()) "$name;" else "$name: $value")
    }
    val body = built.body?.let { body -> Buffer().also(body::writeTo).readUtf8() }.orEmpty()
    if (body.isNotEmpty()) parts += "--data-raw " + quote(body)
    if (request.followRedirects) parts += "--location"
    if (request.allowUntrustedCertificates) parts += "--insecure"
    // Without this, curl reads brackets and braces in a URL as patterns.
    if (built.url.toString().any { it in "[]{}" }) parts += "--globoff"
    parts += "--max-time ${request.timeoutSeconds}"
    return parts.joinToString(" \\\n  ")
}
