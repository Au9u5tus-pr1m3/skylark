package com.prajwal.skylark

import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Walks through the installed app on an emulator with live sources, taking a picture of each step. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val ui = InstrumentationRegistry.getInstrumentation()

    private fun shot(name: String, wait: Long = 2500) {
        settle(wait)
        val dir = File(ui.targetContext.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { ui.uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The test clock only draws new frames when asked, so sleeping alone would leave the screen as it was. */
    private fun settle(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { rule.waitForIdle(); Thread.sleep(100) } }

    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() } }
    private fun feed() = rule.onAllNodesWithTag("feed").let { all -> all[all.fetchSemanticsNodes().indices.first { all[it].isDisplayed() }] }

    @Test fun tour() {
        rule.waitUntil(90_000) { rule.onAllNodesWithContentDescription("Share").fetchSemanticsNodes().isNotEmpty() }
        shot("1-home", 9000)

        // Save the first post, then find it again under Saved.
        rule.onAllNodesWithContentDescription("Save")[0].performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("Remove from saved").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Saved").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Search saved posts").fetchSemanticsNodes().isNotEmpty() }
        shot("2-saved")
        rule.onAllNodesWithContentDescription("Remove from saved")[0].assertExists()

        // Open an article in the reader.
        rule.onNodeWithText("Home").performClick()
        rule.onNodeWithText("Tech & AI").performClick()
        settle(3000)
        rule.onAllNodesWithContentDescription("Share")[0].assertExists()
        feed().performTouchInput { click(center.copy(y = height * .22f)) }
        rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Close").fetchSemanticsNodes().isNotEmpty() }
        shot("3-reader", 14_000)
        back(); shot("4-back", 1500)

        // Play a video inside the feed.
        rule.onNodeWithText("Music").performScrollTo().performClick()
        settle(2000)
        val video = SemanticsMatcher("plays a video") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Play video" }
        feed().performScrollToNode(video)
        shot("5-music")
        rule.onAllNodes(video)[0].performClick()
        shot("6-video", 14_000)

        // Play a concert, which should bring up the mini player.
        feed().performScrollToIndex(0)
        feed().performScrollToNode(hasText("Play concert"))
        rule.onAllNodesWithText("Play concert")[0].performClick()
        rule.waitUntil(30_000) { rule.onAllNodesWithContentDescription("Stop and close player").fetchSemanticsNodes().isNotEmpty() }
        shot("7-concert", 9000)
        rule.onNodeWithContentDescription("Stop and close player").performClick()

        rule.onNodeWithText("Sources").performClick()
        shot("8-sources")
    }
}
