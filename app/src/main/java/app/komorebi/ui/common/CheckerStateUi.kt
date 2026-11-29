package app.komorebi.ui.common

import app.komorebi.core.data.db.CheckerState

/** §9.7 checker state labels shared by the library, plugin and updates UIs. */
fun checkerStateLabel(state: CheckerState): String = when (state) {
    CheckerState.OK -> "Verificado"
    CheckerState.UNVERIFIED -> "Sin verificar"
    CheckerState.DISABLED -> "Deshabilitado"
}
