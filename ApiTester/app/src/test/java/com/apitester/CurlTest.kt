package com.apitester

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class CurlTest {
    private fun pairs(items: List<KeyValue>) = items.map { it.name to it.value }

    @Test fun readsTypicalCommand() {
        val request = parseCurl(
            """
            $ curl -sSkL -XPUT 'https://a.com/x?y=1' \
              -H "Authorization: Bearer abc" -H 'Content-Type: application/json' \
              -H 'X-Empty;' -H 'Accept:' -m 2.5 \
              -d '{"a": "it'\''s"}' | jq .
            """.trimIndent(),
        )
        assertEquals("PUT", request.method)
        assertEquals("https://a.com/x?y=1", request.url)
        assertEquals(Auth(AuthType.BEARER, token = "abc"), request.auth)
        assertEquals(listOf("X-Empty" to ""), pairs(request.headers))
        assertEquals(BodyType.JSON, request.bodyType)
        assertEquals("""{"a": "it's"}""", request.body)
        assertEquals(3, request.timeoutSeconds)
        assertTrue(request.followRedirects && request.allowUntrustedCertificates)
    }

    @Test fun readsBodies() {
        val form = parseCurl("curl a.com -d a=1 --data-urlencode 'b=x y&z'")
        assertEquals("POST", form.method)
        assertEquals("http://a.com", form.url)
        assertEquals(BodyType.FORM, form.bodyType)
        assertEquals(listOf("a" to "1", "b" to "x y&z"), pairs(form.form))

        val untyped = parseCurl("curl a.com -d '{\"a\":1}'")
        assertEquals(BodyType.TEXT, untyped.bodyType)
        assertEquals(listOf("Content-Type" to "application/x-www-form-urlencoded"), pairs(untyped.headers))

        assertEquals("http://a.com?q=1&r=2", parseCurl("curl -G a.com -d q=1 -d r=2").url)
        assertEquals("a\n'é", parseCurl("curl a.com --data-raw \$'a\\n\\'\\u00e9' -H 'Content-Type: text/plain'").body)
        assertEquals("-x", parseCurl("curl a.com --data-raw -x -H 'Content-Type: text/plain'").body)
    }

    @Test fun rejectsWhatItCannotRepresent() {
        for (command in listOf(
            "", "wget a.com", "curl", "curl a.com b.com", "curl a.com -d @f", "curl a.com -F a=b", "curl a.com --bogus",
            "curl 'a.com", "curl a.com -H", "curl -X GET a.com -d x=1",
        )) assertThrows(command, InvalidRequestException::class.java) { parseCurl(command) }
    }

    private val samples = listOf(
        ApiRequest(params = listOf(KeyValue("q", "a b&[c]"))),
        ApiRequest("HEAD"),
        ApiRequest("POST"),
        ApiRequest("DELETE", auth = Auth(AuthType.BASIC, username = "u", password = "p'w\"\$x")),
        ApiRequest(
            "POST",
            headers = listOf(KeyValue("X-A", "it's \$HOME `id` \\"), KeyValue("X-Empty", "")),
            bodyType = BodyType.JSON,
            body = "{\"a\": \"it's \\n é \$x\",\n \"b\": 1}",
        ),
        ApiRequest("PUT", bodyType = BodyType.TEXT, body = "@not-a-file"),
        ApiRequest("PATCH", bodyType = BodyType.FORM, form = listOf(KeyValue("a b", "1&2+3"))),
    )

    @Test fun exportedCommandImportsToTheSameRequest() {
        for (sample in samples.map { it.copy(url = "https://a.com/x") }) {
            val again = parseCurl(toCurl(sample))
            assertEquals(describe(sample), describe(again))
            assertEquals(sample.followRedirects, again.followRedirects)
            assertEquals(sample.timeoutSeconds, again.timeoutSeconds)
        }
    }

    private fun describe(request: ApiRequest) = buildRequest(request).let { built ->
        val body = okio.Buffer().also { built.body?.writeTo(it) }.readUtf8()
        listOf(built.method, built.url, built.headers.toList().sortedBy { it.first }, body)
    }

    /** Runs each exported command in a real shell and compares what the server receives. */
    @Test fun realCurlSendsWhatTheAppSends() {
        assumeTrue(runCatching { ProcessBuilder("curl", "--version").start().waitFor() == 0 }.getOrDefault(false))
        val server = MockWebServer()
        server.start()
        for (sample in samples.map { it.copy(url = server.url("/x").toString(), timeoutSeconds = 5) }) {
            server.enqueue(MockResponse())
            server.enqueue(MockResponse())
            runBlocking { HttpEngine().send(sample) }
            val command = toCurl(sample)
            val process = ProcessBuilder("sh").redirectErrorStream(true)
                .apply { environment()["NO_PROXY"] = "*" }.start()
            // Through stdin, because Java can garble non-ASCII arguments.
            process.outputStream.use { it.write(command.toByteArray()) }
            val output = process.inputStream.bufferedReader().readText()
            assertEquals("$command\n$output", 0, process.waitFor())
            val (fromApp, fromCurl) = List(2) { server.takeRequest() }.map { sent ->
                val headers = sent.headers.filter {
                    it.first.lowercase() !in
                        setOf("user-agent", "accept", "accept-encoding", "connection", "host", "content-length")
                }
                listOf(sent.method, sent.url, headers.sortedBy { it.first }, sent.body?.utf8().orEmpty())
            }
            assertEquals(fromApp, fromCurl)
        }
        server.close()
    }
}
