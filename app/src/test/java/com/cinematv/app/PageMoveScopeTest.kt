package com.cinematv.app

import com.cinematv.app.ui.components.PageMove
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The page moves run in the window in front (until 1.65 the scope was taken once, and a closing window left none). */
class PageMoveScopeTest {
    @Test fun `a closing window gives back only its own scope - the one starting again takes it`() {
        val first = CoroutineScope(Job())
        val second = CoroutineScope(Job())
        try {
            PageMove.claim(first)
            PageMove.claim(second)          // a second window of the app opens over the first
            PageMove.release(second)        // and closes
            assertNull(PageMove.scopeNow)
            PageMove.claim(first)           // the first starts again, in front
            PageMove.release(second)        // a late close of the other changes nothing
            assertSame(first, PageMove.scopeNow)
        } finally {
            PageMove.release(first)
        }
        assertNull(PageMove.scopeNow)
    }
}
