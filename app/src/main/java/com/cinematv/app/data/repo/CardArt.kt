package com.cinematv.app.data.repo

// What a card's look is made from and how it's decided: plain types and rules (CardArtTest), used by the cards and by
// Change picture. Until 1.65 at the end of Backdrops.kt.

private val TMDB_SIZE = Regex("/t/p/[^/]+/")

/**
 * What a title's wide card is made from (TMDB; "" = none): wide pictures with the title written on
 * them ([titled], [titledAr]: English, Arabic), one without writing ([scene]), the title's logo
 * ([logo], [logoAr]: transparent, light enough for a dark picture), its [poster], and its names on TMDB
 * ([name], [nameAr]). [at]: when it was looked up. [spare]: for a title with no plain wide picture on TMDB, others of
 * the same title, in order (the page's and TVmaze's backgrounds, then an early episode's still): used only where nothing
 * is written on them. See [CardLooks.cardArt].
 */
class CardArt(
    val titled: String = "", val titledAr: String = "", val scene: String = "",
    val logo: String = "", val logoAr: String = "", val poster: String = "",
    val name: String = "", val nameAr: String = "",
    val at: Long = System.currentTimeMillis(),
    val spare: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = !hasWide && logo.isEmpty() && logoAr.isEmpty() && poster.isEmpty()

    /** Has a wide picture of its own on TMDB (with or without the title written on it). */
    val hasOwnWide: Boolean get() = titled.isNotEmpty() || titledAr.isNotEmpty() || scene.isNotEmpty()

    /** Has a wide picture ([spare] ones count). */
    val hasWide: Boolean get() = hasOwnWide || spare.isNotEmpty()

    /** The same with other [spare] pictures (and a [name] where it has none), looked up now. */
    fun with(spare: List<String>, name: String = ""): CardArt =
        CardArt(titled, titledAr, scene, logo, logoAr, poster, this.name.ifEmpty { name }, nameAr, spare = spare)

    /** What [before] had and this lookup didn't find again is kept (TMDB's search may not bring a title up this time). */
    fun filledFrom(before: CardArt): CardArt = CardArt(
        titled.ifEmpty { before.titled }, titledAr.ifEmpty { before.titledAr }, scene.ifEmpty { before.scene }, logo.ifEmpty { before.logo },
        logoAr.ifEmpty { before.logoAr }, poster.ifEmpty { before.poster }, name.ifEmpty { before.name }, nameAr.ifEmpty { before.nameAr },
        spare = spare.ifEmpty { before.spare },
    )

    /**
     * The look a card gets, the same way for every title: the picture with the title written on it;
     * else the plain picture with the logo; else the plain picture with the name; else a [spare] one with the logo
     * or the name; else the poster.
     * [arabic] (Arabic titles, or a title in Arabic): the Arabic picture and logo come first.
     * [plainOnly]: cards whose bottom says where you are (Continue watching, History) never show a picture
     * with the title written on it (it would sit under the bar and the time): the plain picture with the
     * logo or the name small in the top corner, else the poster card.
     *
     * Checked against what is really written on the pictures ([read]: the text reader's answer for a
     * picture, null while it isn't known; no reader: TMDB's marks are trusted):
     *  - a picture marked as having the title on it is used only when the title is seen written big on
     *    it. Seen tiny, or not seen (too small or too fancy to read), the plain picture with the logo (or
     *    the name) comes first; without one, the picture with a tiny title gets the logo or the name like a
     *    plain one, and one where nothing was read keeps its mark (a drawn logo the reader can't read);
     *  - a picture with the title written in two places or more is never used;
     *  - a plain picture that turns out to have the title written big on it shows as it is (no logo or
     *    name added over the title). Big writing the reader can't read (Arabic letters) counts as the title
     *    on TMDB's Arabic picture with the title; on a plain picture, as the title only for a title made in
     *    Arabic ([ownArabic]: Wanees's Diaries, its Arabic title on its picture); for an Arabic copy of a
     *    foreign title it's other writing (a sign, Buzz Lightyear's box on Toy Story's), and the Arabic logo
     *    is added as usual.
     *  - a [spare] picture (not TMDB's word that it's plain) only when nothing is seen on it: the title written big on
     *    it shows as it is; anything else written on it (another alphabet's title, subtitles: [low], writing low on the
     *    picture) leaves it out, and until it's read the poster stays.
     * [Decision.next]: the picture whose answer is still needed (the pick is final when it's null).
     */
    fun decide(
        arabic: Boolean, read: ((String) -> Writing?)?, plainOnly: Boolean = false, ownArabic: Boolean = false,
        low: (String) -> Boolean = { false },
    ): Decision {
        val logoFor = if (arabic) logoAr.ifEmpty { logo } else logo
        val options = buildList {
            if (arabic) {
                if (titledAr.isNotEmpty() && !plainOnly) add(Option.Titled(titledAr))
                if (logoAr.isNotEmpty() && scene.isNotEmpty()) add(Option.Plain(scene, logoAr))
            }
            if (titled.isNotEmpty() && !plainOnly) add(Option.Titled(titled))
            if (scene.isNotEmpty()) add(Option.Plain(scene, logoFor))
        }
        var tiny: String? = null
        var unsure: String? = null
        for (o in options) {
            val answer = read?.invoke(o.picture)
            if (read != null && answer == null) return Decision(o.pick(), o.picture)      // asked: meanwhile as marked
            // big writing that can't be read is the title on an Arabic title's picture
            val big = answer == Writing.BIG || (arabic && answer == Writing.OTHER)
            when (o) {
                is Option.Titled -> when {
                    read == null || big -> return Decision(o.pick(), null)
                    answer == Writing.SMALL -> if (tiny == null) tiny = o.picture
                    answer == Writing.TWICE -> {}
                    else -> if (unsure == null) unsure = o.picture
                }
                is Option.Plain -> when {
                    answer == Writing.TWICE -> {}
                    answer == Writing.BIG || (ownArabic && answer == Writing.OTHER) ->
                        if (!plainOnly) return Decision(ArtPick(ArtKind.TITLED, o.picture), null)
                    else -> return Decision(o.pick(), null)
                }
            }
        }
        // no plain picture: one where no title was read keeps its mark; one with a tiny title gets the logo
        // (or the name) as on a plain one
        unsure?.let { return Decision(ArtPick(ArtKind.TITLED, it), null) }
        tiny?.let { return Decision(if (logoFor.isNotEmpty()) ArtPick(ArtKind.LOGO, it, logoFor) else ArtPick(ArtKind.SCENE, it), null) }
        for (p in spare) {
            val plain = if (logoFor.isNotEmpty()) ArtPick(ArtKind.LOGO, p, logoFor) else ArtPick(ArtKind.SCENE, p)
            if (read == null) return Decision(plain, null)
            val answer = read(p) ?: return Decision(ArtPick(ArtKind.POSTER, poster), p, unread = plain)
            if (answer == Writing.NONE && !low(p)) return Decision(plain, null)
            if (answer == Writing.BIG && !plainOnly) return Decision(ArtPick(ArtKind.TITLED, p), null)
        }
        return Decision(ArtPick(ArtKind.POSTER, poster), null)
    }

    private sealed class Option(val picture: String) {
        abstract fun pick(): ArtPick
        class Titled(picture: String) : Option(picture) { override fun pick() = ArtPick(ArtKind.TITLED, picture) }
        class Plain(picture: String, val logo: String) : Option(picture) {
            override fun pick() = if (logo.isNotEmpty()) ArtPick(ArtKind.LOGO, picture, logo) else ArtPick(ArtKind.SCENE, picture)
        }
    }

    /**
     * Every look the card can have, for choosing one by hand (Change picture), one per picture: the pictures with
     * the title written on them (not on cards whose bottom says where you are: [plainOnly]), the plain picture and
     * the title's [more] plain pictures (its backgrounds), each with the logo as the card puts it ([arabic]: the
     * Arabic one first; no logo: the name), then the poster card.
     */
    fun looks(arabic: Boolean, plainOnly: Boolean = false, more: List<String> = emptyList()): List<ArtPick> = buildList {
        val logoFor = if (arabic) logoAr.ifEmpty { logo } else logo
        fun plain(picture: String) = if (logoFor.isNotEmpty()) ArtPick(ArtKind.LOGO, picture, logoFor) else ArtPick(ArtKind.SCENE, picture)
        if (!plainOnly) {
            if (arabic && titledAr.isNotEmpty()) add(ArtPick(ArtKind.TITLED, titledAr))
            if (titled.isNotEmpty()) add(ArtPick(ArtKind.TITLED, titled))
            if (!arabic && titledAr.isNotEmpty()) add(ArtPick(ArtKind.TITLED, titledAr))
        }
        if (scene.isNotEmpty()) add(plain(scene))
        more.forEach { add(plain(it)) }
        spare.forEach { add(plain(it)) }
        add(ArtPick(ArtKind.POSTER, poster))
    }.distinctBy { it.picture }

    /** The logo for the top of a page, at its size ([arabic]: the Arabic one first); "" = none. */
    fun bigLogo(arabic: Boolean): String =
        (if (arabic) logoAr.ifEmpty { logo } else logo).replace("/t/p/w300/", "/t/p/w500/")

    companion object {
        /** The most pictures the text reader is asked about for one card (three of TMDB's, then the [spare] ones). */
        const val READS = 8
    }
}

/**
 * The corners of a picture (as bits): where the text reader found writing ([PictureWriting.cornersOf]), so a card's
 * label (DUBBED…) goes to a corner where nothing is written. Measured on the picture, never mirrored.
 */
object Corners {
    const val TOP_LEFT = 1
    const val TOP_RIGHT = 2
    const val BOTTOM_LEFT = 4
    const val BOTTOM_RIGHT = 8
}

/**
 * What the text reader found written on a picture: the title written big, written tiny, written in two
 * places or more ([TWICE]), no title but other big writing it couldn't match ([OTHER]: Arabic letters, which
 * it can't read), or no title.
 */
enum class Writing { BIG, SMALL, NONE, TWICE, OTHER }

/**
 * A card's look ([pick]) and the picture still to be read before it's final ([next], null = final); [unread]: the look
 * when that picture can't be read.
 */
class Decision(val pick: ArtPick, val next: String?, val unread: ArtPick = pick)

/** How a wide card looks (see [CardArt.decide]). */
enum class ArtKind { TITLED, LOGO, SCENE, POSTER }

/** A card's look: its [picture] (POSTER: the poster, "" = Cinemana's own) and, for LOGO, the [logo]. */
data class ArtPick(val kind: ArtKind, val picture: String, val logo: String = "") {
    /** As a chosen look is kept on the TV. */
    val key: String get() = "${kind.name}|$picture|$logo"

    companion object {
        /** A look kept on the TV ([key]); null when it can't be read. */
        fun fromKey(key: String): ArtPick? {
            val parts = key.split('|', limit = 3)
            if (parts.size != 3) return null
            val kind = ArtKind.entries.firstOrNull { it.name == parts[0] } ?: return null
            return ArtPick(kind, parts[1], parts[2])
        }
    }
}

/** Where a card's pictures came from when they're the title page's ([CardLooks.artNote]: About's Pictures line). */
const val FROM_PAGE = "page"
/** The same, when they're TVmaze's (the title isn't on TMDB, or has none there). */
const val FROM_TVMAZE = "tvmaze"

/** The title page's saved pictures (TMDB's, at the screen's size) at a card's size: TMDB's only, each once. */
internal fun pagePicturesForCard(urls: List<String>): List<String> =
    urls.filter { it.startsWith("https://image.tmdb.org/t/p/") }
        .map { it.replace(TMDB_SIZE, "/t/p/w780/") }
        .distinct()

/**
 * A card's pictures with the title page's ([pics]) when its own ([art]) have no wide one: the first as its plain
 * picture (its name written on it as on any plain picture, or the logo when it has one), its poster, logo and
 * names kept. Null: no pictures to take.
 */
internal fun borrowedArt(pics: List<String>, art: CardArt): CardArt? {
    val first = pics.firstOrNull() ?: return null
    return CardArt(scene = first, logo = art.logo, logoAr = art.logoAr, poster = art.poster, name = art.name, nameAr = art.nameAr)
}

/**
 * Where a title's card pictures came from (About's Pictures line): [on] TMDB's entry ("movie/123"; "": not found
 * there; null: not looked up this session), [failed] why the last lookup failed (null: it didn't), [wide] how many
 * wide pictures the card has.
 */
class ArtNote(val on: String?, val failed: String?, val wide: Int)
