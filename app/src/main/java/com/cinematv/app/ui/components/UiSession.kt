package com.cinematv.app.ui.components

/**
 * The screens' shared state kept in objects (the one pop-up of a card's options, the toast, the About panel, focus
 * memories and returns, the page moves, the update check) belongs to one window of the app. On Android TV, Back on Home
 * closes the window but the app stays in memory, and until 1.65 the next window found the last one's: its update
 * check done (so none was made), its rows' remembered cards, its pop-up's opener. [start] clears it when a window opens
 * fresh, as a cold start finds it; a window Android recreates (it restores its own state) keeps it. What belongs to
 * the app and not to a window stays: settings ([PictureSettings], `Strings.arabic`), caches, the crash note.
 */
object UiSession {
    fun start() {
        com.cinematv.app.ui.screens.UpdateUi.reset()
        FocusRestore.reset()
        PageEntry.reset()
        FocusMemories.reset()
        PanelFocus.reset()
        OpenDialogs.reset()
        QuickOptions.reset()
        Toaster.reset()
        AboutPanel.reset()
        Covers.reset()
        PageMove.reset()
    }
}
