package com.kirillshybaiev.dailytracker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class UiTest {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate.now()
    private fun task(title: String = "Read 20 pages") =
        Task(id = "t1", title = title, repeating = false, date = today, time = LocalTime.of(9, 30))

    private fun show(lang: String = "en", content: @Composable () -> Unit) = rule.setContent {
        CompositionLocalProvider(LocalLang provides lang) {
            TrackerTheme(dark = false, oled = false, springy = false, content = content)
        }
    }

    @Test
    fun taskRowChecksAndOpens() {
        var opened = false
        show {
            var done by remember { mutableStateOf(false) }
            TaskRow(task(), done, springy = false, onToggle = { done = !done }, onOpen = { opened = true })
        }
        rule.onNodeWithText("Read 20 pages").assertExists()
        rule.onNodeWithText("09:30").assertExists()
        val check = rule.onNode(isToggleable())
        check.assertIsOff()
        check.performClick()
        check.assertIsOn()
        assertTrue(!opened)
        rule.onNodeWithText("Read 20 pages").performClick()
        assertTrue(opened)
    }

    @Test
    fun progressCardShowsWhatIsLeft() {
        show { ProgressCard(done = 3, total = 7, coach = false, onClick = {}) }
        rule.onNodeWithText("How it's going").assertExists()
        rule.onNodeWithText("4 left").assertExists()
        rule.onNodeWithText("42%").assertExists()
    }

    @Test
    fun progressCardWithNothingPlanned() {
        show { ProgressCard(done = 0, total = 0, coach = false, onClick = {}) }
        rule.onNodeWithText("Nothing planned for today.").assertExists()
    }

    @Test
    fun progressCardIsTranslated() {
        Lang.load(InstrumentationRegistry.getInstrumentation().targetContext)
        show(lang = "fr") { ProgressCard(done = 7, total = 7, coach = false, onClick = {}) }
        rule.onNodeWithText("Comment ça se passe").assertExists()
        rule.onNodeWithText("Tout est fait").assertExists()
    }

    @Test
    fun newTaskNeedsATitleBeforeAdding() {
        var saved: Task? = null
        show {
            TaskSheet(
                initial = task(title = ""), isNew = true, overdue = false, paused = false,
                onDismiss = {}, onSave = { saved = it }, onDelete = null
            )
        }
        rule.onNodeWithText("Add").assertIsNotEnabled()
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("Plan tomorrow")
        rule.onNodeWithText("Add").assertIsEnabled().performClick()
        rule.waitUntil(3000) { saved != null }
        assertNotNull(saved)
        assertEquals("Plan tomorrow", saved!!.title)
    }
}
