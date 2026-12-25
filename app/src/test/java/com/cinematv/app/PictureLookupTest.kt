package com.cinematv.app

import com.cinematv.app.data.model.Video
import com.cinematv.app.data.repo.FactKeeper
import com.cinematv.app.data.repo.TitleLanguages
import com.cinematv.app.data.repo.Tmdb
import com.cinematv.app.data.repo.TmdbMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.cinematv.app.data.repo.CardArt
import com.cinematv.app.data.repo.EpisodeTitles
import com.cinematv.app.data.repo.borrowedArt
import com.cinematv.app.data.repo.pagePicturesForCard
import com.cinematv.app.data.repo.tidyName
import com.cinematv.app.data.repo.yearsAround
import com.google.gson.JsonParser
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How a film is found on TMDB for its pictures (The Message, #240–#251): its name as Cinemana writes it, a common
 * name searched again within its year, then its director or actors. TMDB is a stand-in here (nothing goes out, no
 * key is used): it answers by address, and anything else is "not found".
 */
class PictureLookupTest {

    /** One address asked: its path, search words, language and year. */
    data class Ask(val path: String, val query: String?, val language: String?, val year: String?)

    /** A stand-in TMDB (and TVmaze): answers by [Ask]; null = not found (404). Keeps what was asked. */
    class FakeTmdb(val answer: (Ask) -> String?) {
        val asked = mutableListOf<Ask>()
        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val u = chain.request().url
            val ask = Ask(u.encodedPath, u.queryParameter("query"), u.queryParameter("language"), u.queryParameter("year"))
            synchronized(asked) { asked += ask }
            val body = answer(ask)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200).message(if (body == null) "Not Found" else "OK")
                .body((body ?: "{}").toResponseBody("application/json".toMediaType())).build()
        }).build()
    }

    private fun film(id: Int, title: String, original: String, lang: String, date: String, backdrop: String? = "/b$id.jpg") =
        """{"id":$id,"title":${q(title)},"original_title":${q(original)},"original_language":"$lang","release_date":"$date"""" +
            (if (backdrop != null) ""","backdrop_path":"$backdrop"""" else "") + ",\"vote_count\":10}"

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    private fun page(results: List<String>, total: Int = results.size) =
        """{"page":1,"results":[${results.joinToString(",")}],"total_results":$total}"""

    /** 20 other films a first page holds for a common name (none of them the one looked for). */
    private fun decoys(name: String) = (1..20).map { i ->
        val year = listOf(2009, 2012, 1999, 2021, 1965, 2016, 1940, 1987, 2004, 1959)[i % 10]
        film(5000 + i, if (i % 3 == 0) name else "$name $i", "Other $i", "en", "$year-05-01")
    }

    private fun images(wide: Boolean) =
        if (wide) """{"backdrops":[{"width":1920,"height":1080,"iso_639_1":null,"file_path":"/w.jpg"}]}""" else """{"backdrops":[]}"""

    private val arabicCast = JsonParser.parseString(
        """[{"nb":"1","name":"أحمد مرعي"},{"nb":"2","name":"حمدي غيث"},{"nb":"3","name":"عبدالله غيث"},{"nb":"4","name":"محمد العربي"},{"nb":"5","name":"منى واصف"}]"""
    )
    private val director = JsonParser.parseString("""[{"nb":"9","name":"مصطفى العقاد"}]""")
    private val englishCast = JsonParser.parseString(
        """[{"nb":"11","name":"Anthony Quinn"},{"nb":"12","name":"Irene Papas"},{"nb":"13","name":"Michael Ansara"}]"""
    )

    /** The Message as Cinemana lists it: its Arabic name only (with an invisible direction mark), 1977. */
    private val message = Video(nb = "8001", arTitle = "الرسالة\u200F", year = "1977", kind = "1", actorsInfo = arabicCast, directorsInfo = director)
    private val common = "الرسالة"

    /** A lookup with [fake] as TMDB, a stand-in key (the real one is never used here) and nothing kept on disk. */
    private fun lookUp(fake: FakeTmdb, v: Video, isShow: Boolean = false): Pair<String, Int>? {
        val keeper = FactKeeper(null, CoroutineScope(SupervisorJob() + Dispatchers.IO)) { emptyList() }
        val languages = TitleLanguages(null, keeper) {}
        return TmdbMatcher(Tmdb(fake.client, key = "test-key"), EpisodeTitles(fake.client, null), languages).lookUp(v, isShow)
    }

    // --- names as TMDB's search gets them

    @Test fun `names lose direction marks, joiners and stretching, and keep single spaces`() {
        assertEquals("الرسالة", tidyName("\u200Fالرسالة\u200E"))
        assertEquals("Ab", tidyName("A\u200Db\uFEFF"))
        assertEquals("الرسالة", tidyName("الرسـالة"))
        assertEquals("The Message", tidyName("  The\u00A0 Message \u2009 "))
        // short vowels stay (they're evened out later)
        assertEquals("الرِّسالة", tidyName("الرِّسالة"))
    }

    @Test fun `a common name is searched in its year, then the year before, then the year after`() {
        assertEquals(listOf(1977, 1976, 1978), yearsAround(1977))
    }

    // --- A film with a common name

    @Test fun `A - not on the first page - found among its year's films (TMDB's Arabic entry)`() {
        val a = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" && ask.query == common && ask.year == null -> page(decoys(common), total = 57)
                ask.path == "/3/search/movie" && ask.year == null -> page(emptyList())
                ask.path == "/3/search/movie" && ask.year == "1977" -> page(listOf(film(26842, "الرسالة", "The Message", "en", "1976-03-09")))
                ask.path == "/3/search/movie" && ask.year == "1976" -> page(listOf(
                    film(26842, "الرسالة", "The Message", "en", "1976-03-09"),
                    film(881210, "Al-risâlah", "Al-risâlah", "ar", "1976-07-30"),
                ))
                ask.path == "/3/search/movie" -> page(emptyList())
                ask.path == "/3/movie/881210/alternative_titles" -> """{"titles":[{"iso_3166_1":"SA","title":"الرسالة"}]}"""
                ask.path.endsWith("/alternative_titles") -> """{"titles":[]}"""
                ask.path == "/3/movie/881210/images" -> images(true)
                ask.path == "/3/movie/26842/images" -> images(true)
                else -> null
            }
        }
        assertEquals("movie" to 881210, lookUp(a, message))
        assertTrue("searched without the invisible mark", a.asked.none { it.query?.contains('\u200F') == true })
        assertTrue(
            "year-limited searches only after the first page missed",
            a.asked.indexOfFirst { it.year != null } > a.asked.indexOfFirst { it.query == common && it.year == null },
        )
    }

    @Test fun `B - the English entry doesn't know the Arabic name - found by the Arabic entry's own title`() {
        val b = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" && ask.query == common && ask.year == null -> page(decoys(common), total = 57)
                ask.path == "/3/search/movie" && ask.year == null -> page(emptyList())
                ask.path == "/3/search/movie" && ask.year == "1977" -> page(listOf(film(26842, "The Message", "The Message", "en", "1976-03-09")))
                ask.path == "/3/search/movie" && ask.year == "1976" -> page(listOf(
                    film(26842, "The Message", "The Message", "en", "1976-03-09"),
                    film(881210, "الرسالة", "Al-risâlah", "ar", "1976-07-30"),
                ))
                ask.path == "/3/search/movie" -> page(emptyList())
                ask.path.endsWith("/alternative_titles") -> """{"titles":[{"title":"Mohammad, Messenger of God"}]}"""
                ask.path == "/3/movie/881210/images" -> images(true)
                else -> null
            }
        }
        assertEquals("movie" to 881210, lookUp(b, message))
    }

    @Test fun `C - a name that isn't common - no year-limited search`() {
        val c = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" && ask.year == null -> page(listOf(film(700, "اسم آخر", "Other", "ar", "1990-01-01")))
                ask.path.endsWith("/alternative_titles") -> """{"titles":[]}"""
                else -> null
            }
        }
        assertNull(lookUp(c, Video(nb = "8002", arTitle = "فيلم نادر", year = "1977", kind = "1", actorsInfo = arabicCast)))
        assertTrue(c.asked.none { it.year != null })
    }

    @Test fun `D - a common English name - found within its year, stopping at the first year that finds it`() {
        val d = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" && ask.query == "The Message" && ask.year == null -> page(decoys("The Message"), total = 41)
                ask.path == "/3/search/movie" && ask.query == "The Message" && ask.year == "1977" ->
                    page(listOf(film(26842, "The Message", "The Message", "en", "1976-03-09")))
                ask.path == "/3/search/movie" -> page(emptyList())
                ask.path.endsWith("/alternative_titles") -> """{"titles":[]}"""
                ask.path == "/3/movie/26842/images" -> images(true)
                else -> null
            }
        }
        assertEquals("movie" to 26842, lookUp(d, Video(nb = "8003", enTitle = "The Message", year = "1977", kind = "1", actorsInfo = englishCast)))
        assertEquals(1, d.asked.count { it.year != null })
    }

    @Test fun `E - on the first page already - found as before, no year-limited search`() {
        val e = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" && ask.query == common && ask.year == null ->
                    page(decoys(common).take(5) + film(881210, "الرسالة", "Al-risâlah", "ar", "1976-07-30"), total = 57)
                ask.path == "/3/movie/881210/images" -> images(true)
                else -> null
            }
        }
        assertEquals("movie" to 881210, lookUp(e, message))
        assertTrue(e.asked.none { it.year != null })
    }

    @Test fun `F - a show with a common name is never searched within a year`() {
        val f = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/tv" && ask.year == null ->
                    page(decoys(common).map { it.replace("\"title\"", "\"name\"").replace("release_date", "first_air_date") }, total = 57)
                ask.path.endsWith("/alternative_titles") -> """{"results":[]}"""
                else -> null
            }
        }
        runCatching { lookUp(f, Video(nb = "8004", arTitle = common, year = "1977", kind = "2", actorsInfo = arabicCast), isShow = true) }
        assertTrue(f.asked.none { it.year != null })
    }

    // --- not found by any name: through the people Cinemana lists

    @Test fun `G - found through its director as Cinemana writes him - an Arabic cast takes the Arabic entry`() {
        val g = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" -> page(listOf(film(4001, "رسالة حب", "Love Letter", "en", "1995-01-01")))
                ask.path == "/3/search/person" && ask.query == "مصطفى العقاد" ->
                    """{"page":1,"results":[{"id":66203,"name":"Moustapha Akkad","known_for_department":"Production"}],"total_results":1}"""
                ask.path == "/3/search/person" -> page(emptyList())
                ask.path == "/3/person/66203/movie_credits" -> """{"cast":[],"crew":[
                    {"id":26842,"job":"Producer","title":"The Message","original_title":"The Message","original_language":"en","release_date":"1976-03-09"},
                    {"id":26842,"job":"Director","title":"The Message","original_title":"The Message","original_language":"en","release_date":"1976-03-09"},
                    {"id":881210,"job":"Director","title":"Al-risâlah","original_title":"Al-risâlah","original_language":"ar","release_date":"1976-07-30"},
                    {"id":38732,"job":"Director","title":"Lion of the Desert","original_title":"Lion of the Desert","original_language":"en","release_date":"1980-04-17"}]}"""
                ask.path.endsWith("/alternative_titles") -> """{"titles":[]}"""
                ask.path == "/3/movie/881210/images" -> images(true)
                else -> null
            }
        }
        assertEquals("movie" to 881210, lookUp(g, message))
        assertTrue(g.asked.any { it.path == "/3/search/person" && it.query == "مصطفى العقاد" })
    }

    @Test fun `H - the English entry carries the Arabic name - an Arabic cast still takes the Arabic version`() {
        val h = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" -> page(emptyList())
                ask.path == "/3/search/person" && ask.query == "مصطفى العقاد" -> """{"results":[{"id":66203,"name":"Moustapha Akkad"}],"total_results":1}"""
                ask.path == "/3/search/person" -> page(emptyList())
                ask.path == "/3/person/66203/movie_credits" -> """{"crew":[
                    {"id":26842,"job":"Director","title":"الرسالة","original_title":"The Message","original_language":"en","release_date":"1976-03-09"},
                    {"id":881210,"job":"Director","title":"Al-risâlah","original_title":"Al-risâlah","original_language":"ar","release_date":"1976-07-30"}]}"""
                ask.path == "/3/movie/881210/images" -> images(true)
                else -> null
            }
        }
        assertEquals("movie" to 881210, lookUp(h, message))
    }

    @Test fun `I - an actor's only film those years is not taken (it could be someone else's of the same name)`() {
        val i = FakeTmdb { ask ->
            when {
                ask.path == "/3/search/movie" -> page(emptyList())
                ask.path == "/3/search/person" && ask.query == "أحمد مرعي" -> """{"results":[{"id":777,"name":"Ahmed Marei"}],"total_results":1}"""
                ask.path == "/3/search/person" -> page(emptyList())
                ask.path == "/3/person/777/movie_credits" -> """{"cast":[
                    {"id":555,"title":"Another Film","original_title":"Another Film","original_language":"en","release_date":"1977-02-01"}]}"""
                else -> null
            }
        }
        val noDirector = Video(
            nb = "8005", arTitle = "فيلم آخر", year = "1977", kind = "1",
            actorsInfo = JsonParser.parseString("""[{"nb":"3","name":"أحمد مرعي"},{"nb":"1","name":"Someone Else"},{"nb":"2","name":"Another One"}]"""),
        )
        assertNull(lookUp(i, noDirector))
        assertTrue("the actor was looked up", i.asked.any { it.path == "/3/search/person" && it.query == "أحمد مرعي" })
    }

    // --- a card without a wide picture takes the title page's (#251)

    private val pagePics = listOf(
        "https://image.tmdb.org/t/p/original/a.jpg", "https://image.tmdb.org/t/p/w1280/b.jpg",
        "https://static.tvmaze.com/uploads/images/original_untouched/1/2.jpg", "https://image.tmdb.org/t/p/original/a.jpg",
    )

    @Test fun `the title page's pictures at a card's size - TMDB's only, each once`() {
        assertEquals(
            listOf("https://image.tmdb.org/t/p/w780/a.jpg", "https://image.tmdb.org/t/p/w780/b.jpg"),
            pagePicturesForCard(pagePics),
        )
    }

    @Test fun `the first page picture becomes the card's plain picture, its poster logo and names kept`() {
        val forCard = pagePicturesForCard(pagePics)
        val own = CardArt(poster = "https://image.tmdb.org/t/p/w342/p.jpg", name = "", nameAr = "الرسالة", logoAr = "https://image.tmdb.org/t/p/w300/l.png")
        val borrowed = borrowedArt(forCard, own)
        assertNotNull(borrowed)
        borrowed!!
        assertEquals(forCard[0], borrowed.scene)
        assertTrue(borrowed.hasWide)
        assertEquals(own.poster, borrowed.poster)
        assertEquals("الرسالة", borrowed.nameAr)
        assertEquals(own.logoAr, borrowed.logoAr)
        assertTrue(borrowed.titled.isEmpty())
        // Change picture offers them all
        assertEquals(2, borrowed.looks(arabic = true, more = forCard.drop(1)).count { it.picture.isNotEmpty() && it.picture != own.poster })
        // no page pictures: nothing borrowed
        assertNull(borrowedArt(emptyList(), own))
    }
}
