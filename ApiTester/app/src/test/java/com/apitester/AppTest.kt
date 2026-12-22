package com.apitester

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AppTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val server = MockWebServer()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun screenshot(name: String) {
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        val image = compose.runOnIdle {
            val view = compose.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun postJson() {
        server.enqueue(
            MockResponse.Builder().code(201).addHeader("Content-Type", "application/json")
                .body("""{"id":7,"name":"Ada","roles":["admin","dev"]}""").build(),
        )
        compose.onNode(hasSetTextAction() and hasText("URL")).performTextInput(server.url("/users").toString())
        compose.onNodeWithContentDescription("Change method", useUnmergedTree = true).performClick()
        compose.onNodeWithText("POST").performClick()
        compose.onNodeWithText("Body").performClick()
        compose.onNodeWithText("JSON").performClick()
        compose.onNode(hasSetTextAction() and hasText("JSON body")).performTextInput("""{"name":"Ada"}""")
        compose.onNodeWithText("Send").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("201", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("""{"name":"Ada"}""", sent.body!!.utf8())
        compose.onNodeWithText("  \"name\": \"Ada\",").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w880dp-h800dp-420dpi")
    fun unfoldedShowsBothPanes() {
        postJson()
        compose.onNodeWithText("JSON body").assertIsDisplayed()
        screenshot("unfolded")
    }

    @Test @Config(qualifiers = "w400dp-h900dp-420dpi")
    fun foldedSwitchesToResponseAndKeepsStateOnRecreate() {
        postJson()
        screenshot("folded-response")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("  \"name\": \"Ada\",").assertIsDisplayed()
        compose.onNodeWithText("Request").performClick()
        compose.onNodeWithText("JSON body").assertIsDisplayed()
        screenshot("folded-request")
    }

    // Default screen size: on larger ones, any Material dialog with a text field hangs Robolectric.
    @Test @Config(qualifiers = "+night")
    fun savesAndReopensRequest() {
        compose.onNode(hasSetTextAction() and hasText("URL")).performTextInput("example.com/a")
        compose.onNodeWithText("Save").performClick()
        compose.onNode(hasSetTextAction() and hasText("Name")).performTextInput("My call")
        compose.onNode(hasText("Save request") and hasClickAction()).performClick()
        compose.onNodeWithContentDescription("New request").performClick()
        compose.onNodeWithText("example.com/a").assertDoesNotExist()
        compose.onNodeWithContentDescription("Saved requests and history").performClick()
        compose.waitForIdle()
        screenshot("library-dark")
        compose.onNodeWithText("My call").performClick()
        compose.onNodeWithText("example.com/a").assertIsDisplayed()
    }
}
