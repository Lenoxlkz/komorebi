package app.komorebi.ui.web

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** §8.3/§9.4: the FAB is a native Compose overlay raised on detailDetected. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SaveFabOverlayTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun fabHiddenWithoutDetailDetected() {
        compose.setContent { SaveFabOverlay(visible = false, onSave = {}) }

        compose.onAllNodesWithText("Guardar").assertCountEquals(0)
    }

    @Test
    fun fabRaisedOnDetailAndTapNotifiesSave() {
        var saves = 0
        compose.setContent { SaveFabOverlay(visible = true, onSave = { saves++ }) }

        compose.onNodeWithText("Guardar").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, saves) }
    }
}
