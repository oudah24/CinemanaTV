package com.cinematv.app.player

/**
 * What the app opens on when it's opened again. Android closes an app it needs the room of (the TV asleep for the night),
 * and opens it later on the pages it was on, by their addresses. The player's says the episode it was opened with, not the
 * one playing by then (the next ones start inside it), so an episode finished hours before started again from its beginning,
 * and its new place took the real one's in Continue watching (the owner's TV, 1 Jan 2027: 19, then 20 with the sleep timer;
 * 19 played in the morning). A video never starts by itself that way: the app opens on Home, whose Continue watching has
 * the right episode and place.
 */
internal object Reopening {
    /** Pages that start playing as they open. */
    fun plays(route: String?): Boolean = route != null && (route.startsWith("player") || route.startsWith("trailer"))

    /**
     * Whether a window starts afresh, on Home: it has nothing kept ([hadState]), or it was playing something ([played]) and
     * what was playing is gone with it. ([alive]: only the window is made again, by a change of the TV's settings; the
     * player itself is still there and goes on with its own episode.)
     */
    fun afresh(hadState: Boolean, played: Boolean, alive: Boolean): Boolean = !hadState || (played && !alive)

    /**
     * Whether the link a window was opened with (a card of the TV's own Continue watching) is to be followed: once, when it
     * was picked; never when Android opens that window again from what it kept, or from the list of recent apps.
     */
    fun follows(hadState: Boolean, fromRecents: Boolean): Boolean = !hadState && !fromRecents
}
