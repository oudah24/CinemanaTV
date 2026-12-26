@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cinematv.app.player

import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator

/**
 * The memory the video loaded ahead may take, of the [heap] the TV gives the app. The player's own limit (144 MB) doesn't
 * look at it: a Fire TV Cube gives 192 MB, a 4K film took its 144, and the app closed for want of 16 bytes (the owner's TV,
 * 26 Dec 12:49; the same setting since before 1.65). What's further ahead is on the TV's storage anyway ([Filler]).
 */
internal fun videoMemory(heap: Long): Int = (heap * 3 / 8).coerceIn(24L shl 20, 144L shl 20).toInt()

/**
 * When the player loads and when it rests, once memory is what limits it: it rests when [limit] is full, until a quarter
 * of it has been played. (Loading again for every bit played would never rest, and the background download only runs
 * while it does.)
 */
internal class MemoryRest(private val limit: Int) {
    private var resting = false

    /** [wants]: the player's own rule says load; [held]: bytes in memory; [aheadMs]: how much that plays. */
    fun loads(wants: Boolean, held: Int, aheadMs: Long): Boolean {
        if (held >= limit) resting = true
        else if (held <= limit / 4 * 3 || aheadMs < 5_000) resting = false
        return wants && !resting
    }
}

/**
 * Loads up to a minute and a half ahead, then rests until half a minute is left: the rests are when the rest of the file
 * downloads to the TV ([Filler]); never more than [memory] bytes ([videoMemory]). It starts playing once a second and a half
 * is loaded (three after it had to stop and load): the picture comes sooner.
 */
internal class VideoLoadControl(memory: Int, private val allocator: DefaultAllocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)) :
    DefaultLoadControl(allocator, 30_000, 30_000, 90_000, 90_000, 1_500, 1_500, 3_000, 3_000, memory, false, false, 0, false) {
    private val rest = MemoryRest(memory)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        rest.loads(super.shouldContinueLoading(parameters), allocator.totalBytesAllocated, parameters.bufferedDurationUs / 1_000)
}
