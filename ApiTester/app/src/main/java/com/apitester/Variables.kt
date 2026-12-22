package com.apitester

private val VARIABLE = Regex("""\{\{\s*([\w.-]+)\s*\}\}""")

/** Allows variables to refer to each other, while a circular reference still ends. */
private const val MAX_PASSES = 10

/** Replaces each {{name}} that has a value; unknown ones stay as written. */
fun substitute(text: String, variables: List<KeyValue>): String {
    val values = variables.filter { it.isActive }.associate { it.name.trim() to it.value }
    var result = text
    repeat(MAX_PASSES) {
        val next = VARIABLE.replace(result) { match -> values[match.groupValues[1]] ?: match.value }
        if (next == result) return result
        result = next
    }
    return result
}

/** The variables still present in [text], for example "{{baseUrl}}". */
fun unresolved(text: String): List<String> = VARIABLE.findAll(text).map { it.value }.distinct().toList()

/**
 * Fills in the variables of everything that will be sent. An unknown one is an error, except in a
 * body, where {{...}} can be real content such as a template.
 */
fun ApiRequest.resolve(variables: List<KeyValue>): ApiRequest {
    fun fill(text: String): String {
        val result = substitute(text, variables)
        unresolved(result).firstOrNull()?.let {
            throw InvalidRequestException("$it has no value. Set it in the menu, under Variables.")
        }
        return result
    }
    fun fill(items: List<KeyValue>) =
        items.filter { it.isActive }.map { it.copy(name = fill(it.name), value = fill(it.value)) }

    return copy(
        url = fill(url),
        params = fill(params),
        headers = fill(headers),
        auth = when (auth.type) {
            AuthType.NONE -> auth
            AuthType.BEARER -> auth.copy(token = fill(auth.token))
            AuthType.BASIC -> auth.copy(username = fill(auth.username), password = fill(auth.password))
            AuthType.API_KEY -> auth.copy(keyName = fill(auth.keyName), keyValue = fill(auth.keyValue))
        },
        body = substitute(body, variables),
        form = form.map {
            it.copy(name = substitute(it.name, variables), value = substitute(it.value, variables))
        },
    )
}
