package com.cinematv.app

import com.cinematv.app.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The updater reads each release's build number: a release's from its tag, the development build's from its title. */
class UpdaterTest {
    @Test
    fun `a release's build is in its tag - a test build's in its title`() {
        assertEquals(175, Updater.buildNumberOf("v175", "Cinemana TV build 175", testBuild = false))
        assertEquals(180, Updater.buildNumberOf("dev-build", "Development build 180 (not a release)", testBuild = true))
        assertNull("a test build is never read from a release's tag", Updater.buildNumberOf("v175", "Cinemana TV build 175", testBuild = true))
        assertNull(Updater.buildNumberOf("dev-build", "Development build (not a release)", testBuild = true))
        assertNull(Updater.buildNumberOf("dev-build", "", testBuild = false))
    }
}
