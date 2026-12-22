package com.apitester

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VariablesTest {
    private val variables = listOf(
        KeyValue("host", "x.com"),
        KeyValue("baseUrl", "https://{{host}}/v1"),
        KeyValue("id", "7"),
        KeyValue("off", "1", enabled = false),
        KeyValue("loop", "{{loop}}"),
    )

    @Test fun fillsEveryPart() {
        val item = KeyValue("n{{id}}", "{{ id }}")
        val resolved = ApiRequest(
            url = "{{baseUrl}}/a",
            params = listOf(item),
            headers = listOf(item),
            auth = Auth(AuthType.BEARER, token = "t{{id}}"),
            body = """{"a":{{id}}}""",
            form = listOf(item),
        ).resolve(variables)
        assertEquals("https://x.com/v1/a", resolved.url)
        assertEquals("t7", resolved.auth.token)
        assertEquals("""{"a":7}""", resolved.body)
        for (list in listOf(resolved.params, resolved.headers, resolved.form)) {
            assertEquals("n7" to "7", list.single().let { it.name to it.value })
        }
    }

    @Test fun unknownVariablesAreErrorsExceptInBodies() {
        for (name in listOf("nope", "off", "loop")) {
            assertThrows(InvalidRequestException::class.java) { ApiRequest(url = "{{$name}}").resolve(variables) }
        }
        assertEquals("{{nope}}", ApiRequest(url = "x", body = "{{nope}}").resolve(variables).body)
    }
}
