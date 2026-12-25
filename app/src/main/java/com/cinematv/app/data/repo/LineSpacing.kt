package com.cinematv.app.data.repo

/**
 * Subtitles' Line spacing ([AppSettings.subLineSpacing]): ×1.15 to ×2.0, a twentieth a step. Until 1.64 it went down to
 * ×0.90, and every step below ×1.15 looked the same (the owner, 25 Dec 14:59): two lines of Arabic are as close at
 * ×1.15 as they can be without touching, so the lower ones were set there too (`SubtitleChoices.lineSpacing`).
 */
const val LINE_SPACING_MIN = 1.15f
const val LINE_SPACING_MAX = 2.0f

/** A saved Line spacing as one of today's steps: one saved lower is read as ×1.15, which looks as it did with Arabic. */
fun lineSpacingKept(v: Float): Float = v.coerceIn(LINE_SPACING_MIN, LINE_SPACING_MAX)
