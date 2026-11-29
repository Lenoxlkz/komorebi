package app.komorebi.ui.common

import app.komorebi.core.data.db.CheckerState
import org.junit.Assert.assertEquals
import org.junit.Test

/** §9.7 state labels shared by library, plugins and updates UIs (issue #14). */
class CheckerStateUiTest {

    @Test
    fun everyStateHasALabel() {
        assertEquals("Verificado", checkerStateLabel(CheckerState.OK))
        assertEquals("Sin verificar", checkerStateLabel(CheckerState.UNVERIFIED))
        assertEquals("Deshabilitado", checkerStateLabel(CheckerState.DISABLED))
    }
}
