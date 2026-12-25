package cc.yapcam.yaptrim

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Walk {
    @get:Rule
    val app = createAndroidComposeRule<MainActivity>()

    @Test
    fun sampleTrimAndCutMiddleWorksEndToEnd() {
        app.waitUntil(15_000) { app.onAllNodesWithTag("sample").fetchSemanticsNodes().isNotEmpty() }
        app.onNodeWithTag("sample").performClick()

        app.waitUntil(20_000) { app.onAllNodesWithTag("export").fetchSemanticsNodes().isNotEmpty() }
        app.onNodeWithTag("mode-cutMiddle").performClick()
        app.onNodeWithTag("export").performClick()

        app.waitUntil(120_000) { app.onAllNodesWithTag("save").fetchSemanticsNodes().isNotEmpty() }
        app.onNodeWithTag("compare").assertIsDisplayed()
        app.onNodeWithTag("save").performClick()

        app.waitUntil(20_000) { app.onAllNodesWithTag("saved-done").fetchSemanticsNodes().isNotEmpty() }
        app.onNodeWithTag("saved-done").performClick()
    }
}
