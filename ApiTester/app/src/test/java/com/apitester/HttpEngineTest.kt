package com.apitester

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpEngineTest {
    private val server = MockWebServer()
    private val engine = HttpEngine()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun request(method: String = "GET", path: String = "/") =
        ApiRequest(method = method, url = server.url(path).toString())

    private fun send(request: ApiRequest, response: MockResponse = MockResponse()): ApiResponse {
        server.enqueue(response)
        return runBlocking { engine.send(request) }
    }

    @Test fun sendsEveryMethod() {
        for (method in HTTP_METHODS) {
            assertEquals(200, send(request(method)).status)
            assertEquals(method, server.takeRequest().method)
        }
    }

    @Test fun sendsJsonBody() {
        for (method in listOf("POST", "PUT", "PATCH", "DELETE")) {
            send(request(method).copy(bodyType = BodyType.JSON, body = """{"name":"Zoë"}"""))
            val sent = server.takeRequest()
            assertEquals("application/json", sent.headers["Content-Type"])
            assertEquals("""{"name":"Zoë"}""", sent.body!!.utf8())
        }
    }

    @Test fun encodesFormAndQueryAndSkipsDisabledRows() {
        val rows = listOf(KeyValue("q", "a b&c"), KeyValue("off", "1", enabled = false), KeyValue("", "x"))
        send(request("POST", "/s?x=1").copy(params = rows, bodyType = BodyType.FORM, form = rows))
        val sent = server.takeRequest()
        assertEquals("a b&c", sent.url.queryParameter("q"))
        assertEquals(setOf("x", "q"), sent.url.queryParameterNames)
        assertEquals("q=a+b%26c", sent.body!!.utf8())
        assertEquals("application/x-www-form-urlencoded", sent.headers["Content-Type"])
    }

    @Test fun listedHeadersReplaceAutomaticOnesAndMayRepeat() {
        send(
            request("POST").copy(
                bodyType = BodyType.JSON,
                body = "{}",
                headers = listOf(
                    KeyValue("content-type", "application/vnd.api+json"),
                    KeyValue("X-A", "1"),
                    KeyValue("X-A", "2"),
                ),
            ),
        )
        val sent = server.takeRequest()
        assertEquals(listOf("application/vnd.api+json"), sent.headers.values("Content-Type"))
        assertEquals(listOf("1", "2"), sent.headers.values("X-A"))
    }

    @Test fun addsAuthorization() {
        fun sentWith(auth: Auth) = send(request().copy(auth = auth)).let { server.takeRequest().headers }
        assertEquals("Bearer abc", sentWith(Auth(AuthType.BEARER, token = "abc\n"))["Authorization"])
        assertEquals(
            "Basic dXNlcjpwYXNz",
            sentWith(Auth(AuthType.BASIC, username = "user", password = "pass"))["Authorization"],
        )
        assertEquals("k", sentWith(Auth(AuthType.API_KEY, keyValue = "k"))["X-API-Key"])
    }

    @Test fun reportsErrorStatusWithBody() {
        val response = send(
            request(),
            MockResponse.Builder().code(404).addHeader("Content-Type", "application/json").body("""{"e":[1,2]}""").build(),
        )
        assertEquals(404, response.status)
        assertEquals("""{"e":[1,2]}""", response.text)
        assertEquals("{\n  \"e\": [\n    1,\n    2\n  ]\n}", response.prettyText)
    }

    @Test fun redirectsFollowTheOption() {
        val redirect = MockResponse.Builder().code(302).addHeader("Location", "/b").build()
        assertEquals(302, send(request().copy(followRedirects = false), redirect).status)
        server.enqueue(redirect)
        val followed = send(request())
        assertEquals(200, followed.status)
        assertTrue(followed.finalUrl.endsWith("/b"))
    }

    @Test fun truncatesOnlyBodiesOverTheLimit() {
        val small = HttpEngine(maxBodyBytes = 10)
        fun get(body: String) = runBlocking {
            server.enqueue(MockResponse.Builder().body(body).build())
            small.send(request())
        }
        assertFalse(get("0123456789").truncated)
        val long = get("0123456789A")
        assertTrue(long.truncated)
        assertEquals("0123456789", long.text)
    }

    @Test fun binaryBodyHasNoText() {
        val png = okio.Buffer().write(byteArrayOf(1, 0, 2))
        assertNull(send(request(), MockResponse.Builder().addHeader("Content-Type", "image/png").body(png).build()).text)
    }

    @Test fun timesOut() {
        val slow = MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build()
        val error = assertThrows(IOException::class.java) { send(request().copy(timeoutSeconds = 1), slow) }
        assertEquals("No complete response within 1 s.", describeError(error, 1))
    }

    @Test fun cancelStopsPromptly() = runBlocking {
        server.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).build())
        val job = async { engine.send(request()) }
        delay(200)
        withTimeout(1000) { job.cancelAndJoin() }
    }

    @Test fun rejectsBadInputWithoutLeakingSecrets() {
        assertThrows(InvalidRequestException::class.java) { buildRequest(ApiRequest()) }
        assertThrows(InvalidRequestException::class.java) { buildRequest(ApiRequest(url = "ftp://x")) }
        val error = assertThrows(InvalidRequestException::class.java) {
            buildRequest(ApiRequest(url = "x.com", auth = Auth(AuthType.BEARER, token = "sécret")))
        }
        assertFalse(error.message!!.contains("cret"))
    }

    @Test fun untrustedCertificatesNeedTheOption() {
        // Issued for another host, so this covers the host name check as well.
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("other.example").build()
        val secure = MockWebServer()
        secure.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        secure.start()
        secure.enqueue(MockResponse())
        val request = ApiRequest(url = secure.url("/").toString())
        fun refused() = assertThrows(IOException::class.java) { runBlocking { engine.send(request) } }
        assertTrue(isUntrustedCertificate(refused()))
        val allowed = runBlocking { engine.send(request.copy(allowUntrustedCertificates = true)) }
        assertEquals(200, allowed.status)
        // The connection opened without checks must not be reused by a request that wants them.
        assertTrue(isUntrustedCertificate(refused()))
        secure.close()
    }

    @Test fun guessesScheme() {
        assertEquals("https://api.example.com/a", parseUrl(" api.example.com/a ").toString())
        assertEquals("http://localhost:3000/", parseUrl("localhost:3000").toString())
        assertEquals("http://192.168.1.5:8080/x", parseUrl("192.168.1.5:8080/x").toString())
        assertEquals("https://localhost.example.com/", parseUrl("localhost.example.com").toString())
        assertEquals("https://a.com/?u=http://b.com", parseUrl("a.com?u=http://b.com").toString())
    }
}
