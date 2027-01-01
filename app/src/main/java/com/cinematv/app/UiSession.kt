package com.cinematv.app

import com.cinematv.app.ui.components.AboutPanel
import com.cinematv.app.ui.components.Covers
import com.cinematv.app.ui.components.FocusMemories
import com.cinematv.app.ui.components.FocusRestore
import com.cinematv.app.ui.components.OpenDialogs
import com.cinematv.app.ui.components.PageEntry
import com.cinematv.app.ui.components.PageMove
import com.cinematv.app.ui.components.PanelFocus
import com.cinematv.app.ui.components.QuickOptions
import com.cinematv.app.ui.components.Toaster
import com.cinematv.app.ui.screens.HeroZoom
import com.cinematv.app.ui.screens.ShownPicture
import com.cinematv.app.ui.screens.UpdateUi

/**
 * The screens' shared state kept in objects (the one pop-up of a card's options, the toast, the About panel, focus
 * memories and returns, the page moves, the update check) belongs to one window of the app. On Android TV, Back on Home
 * closes the window but the app stays in memory, and until 1.65 the next window found the last one's: its update
 * check done (so none was made), its rows' remembered cards, its pop-up's opener. [opened] clears it when a window opens
 * fresh, as a cold start finds it; a window Android recreates (it restores its own state) keeps it, and so does one
 * opening over another still open. What belongs to the app and not to a window stays: settings (`PictureSettings`,
 * `Strings.arabic`), caches, the crash note.
 */
object UiSession {
    /** The app's windows open now (held weakly: one Android dropped without a word can't count forever). */
    private val open = java.util.Collections.newSetFromMap(java.util.WeakHashMap<android.app.Activity, Boolean>())

    /**
     * A window of the app opened ([fresh]: not one Android recreates with its state): its shared state starts as the
     * app does ([start]), unless another of the app's windows is still open. A link from the TV's own Continue watching
     * row can open a second window over the first (when something else, the YouTube app, is on top of it), and the
     * first, still open below, owns that state. One closing (Back on Home) doesn't count.
     */
    fun opened(window: android.app.Activity, fresh: Boolean) {
        val another = open.any { it !== window && !it.isFinishing && !it.isDestroyed }
        open += window
        if (fresh && !another) start()
    }

    fun closed(window: android.app.Activity) { open -= window }

    internal fun start() {
        UpdateUi.reset()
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
        ShownPicture.reset()
        HeroZoom.reset()
        HomeReady.reset()
    }
}
