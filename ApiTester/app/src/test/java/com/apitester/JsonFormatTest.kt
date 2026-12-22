package com.apitester

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class JsonFormatTest {
    @Test fun keepsTokensExactly() = assertEquals(
        "{\n  \"a,{\\\"\": 12345678901234567890.10,\n  \"b\": {},\n  \"b\": []\n}",
        indentJson("""{"a,{\"":12345678901234567890.10,"b":{ },"b":[]}"""),
    )

    @Test fun survivesTruncatedInput() {
        for (text in listOf("", "{", "{\"a", "{\"a\\", "[1,", "]]")) indentJson(text)
        assertEquals("{\n  \"ab", indentJson("{\"ab"))
    }

    @Test fun reportsInvalidJson() {
        assertNull(jsonError("""{"a":1}"""))
        assertNotNull(jsonError("""{"a":}"""))
    }
}
