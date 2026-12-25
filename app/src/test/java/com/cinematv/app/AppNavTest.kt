package com.cinematv.app

import com.cinematv.app.ui.components.AppNav
import org.junit.Assert.assertEquals
import org.junit.Test

/** The quick-options panel's navigation belongs to the window in front (until 1.65, to the last one that drew). */
class AppNavTest {
    @Test fun `a closed window's navigation never stays behind - the one in front takes it back`() {
        val first = Any()
        val second = Any()
        val opened = mutableListOf<String>()
        AppNav.use(first) { opened += "first:$it" }
        AppNav.use(second) { opened += "second:$it" }      // a second window opens over the first
        AppNav.release(second)                              // and closes
        AppNav.openDetails("1")                             // nothing goes to the closed one
        AppNav.use(first) { opened += "first:$it" }         // the first is in front again
        AppNav.openDetails("2")
        AppNav.release(second)                              // a late close of the other changes nothing
        AppNav.openDetails("3")
        assertEquals(listOf("first:2", "first:3"), opened)
        AppNav.release(first)
        AppNav.openDetails("4")
        assertEquals(2, opened.size)
    }
}
