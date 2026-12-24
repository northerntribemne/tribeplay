package kb.desktop.tools

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kb.core.*
import kb.desktop.AppState
import kb.desktop.Screen
import kb.desktop.Selection
import kb.desktop.loadIcon
import kb.desktop.ui.App
import kb.desktop.ui.ImageCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.*
import java.io.File

/** Renderuje ekrane sa probnim podacima u PNG (provjera dizajna bez pokretanja prozora). */
fun main(args: Array<String>) {
    val out = File(args[0]).apply { mkdirs() }
    val base = File(out, "_data").apply { deleteRecursively(); mkdirs() }

    // ---- prazna instalacija (uvodni ekran) ----
    val empty = KbCore(File(base, "empty"))
    shoot(out, "01-uvod", AppState(empty, CoroutineScope(Dispatchers.Default)).apply { reloadBlocking() }, empty)
    empty.stop()

    // ---- biblioteka sa probnim podacima ----
    val core = KbCore(File(base, "demo"))
    ImageCache.imagesDir = core.imagesDir
    val mv = File(base, "Filmovi").apply { mkdirs() }
    val sh = File(base, "Serije").apply { mkdirs() }
    core.repo.addFolder(mv.absolutePath, FolderKind.MOVIES)
    core.repo.addFolder(sh.absolutePath, FolderKind.SHOWS)
    core.settings.tmdbKey = "demo"
    val films = listOf(
        Triple("Ko to tamo peva", 1980, 8.4), Triple("Maratonci trče počasni krug", 1982, 8.6),
        Triple("Dune: Part Two", 2024, 8.2), Triple("Oppenheimer", 2023, 8.1), Triple("Blade Runner 2049", 2017, 7.9),
        Triple("Inception", 2010, 8.4), Triple("The Matrix", 1999, 8.2), Triple("Underground", 1995, 8.0),
        Triple("Parasite", 2019, 8.5), Triple("Whiplash", 2014, 8.4), Triple("Interstellar", 2014, 8.4),
        Triple("Skupljači perja", 1967, 7.6), Triple("Lepa sela lepo gore", 1996, 8.1), Triple("Spirited Away", 2001, 8.5),
    )
    films.forEachIndexed { i, (t, y, r) ->
        val f = File(mv, "$t ($y).mkv").apply { writeText("x") }
        val id = core.repo.insertMovie(f.absolutePath, 4_300_000_000L + i * 97_000_000L, t, y)
        val poster = fakeImage(core.imagesDir, "mp_$i.jpg", 500, 750, i)
        val back = fakeImage(core.imagesDir, "mb_$i.jpg", 1280, 720, i + 7)
        if (i == 11) core.repo.setMovieState(id, MatchState.NOT_FOUND)
        else core.repo.saveMovieMeta(
            id, MovieMeta(
                1000 + i, t, if (i == 2) "Dune: Part Two" else t, y,
                "Paul Atreides se ujedinjuje sa Čani i Fremenima dok traži osvetu protiv zavjerenika koji su uništili njegovu porodicu. Suočen sa izborom između ljubavi svog života i sudbine poznatog univerzuma, pokušava da spriječi strašnu budućnost koju samo on može da predvidi.",
                if (i % 3 == 0) "Dugo očekivani nastavak" else null,
                listOf("Drama", "Avantura", "Naučna fantastika").take(1 + i % 3),
                listOf("Timothée Chalamet", "Zendaya", "Rebecca Ferguson", "Javier Bardem", "Josh Brolin"),
                "Denis Villeneuve", r, 95 + i * 7, if (i % 5 == 4) null else poster, back,
            ), MatchState.MATCHED
        )
        if (i == 0) core.repo.saveProgress(movieKey(id), 2_400_000, 5_600_000)
        if (i == 3) core.repo.setWatched(movieKey(id), true)
    }
    val showDir = File(sh, "Grlom u jagode").apply { mkdirs() }
    val showId = core.repo.insertShow(showDir.absolutePath, "Grlom u jagode", 1975)
    core.repo.saveShowMeta(
        showId, ShowMeta(
            77, "Grlom u jagode", null, 1975,
            "Odrastanje Branka Bracike i njegovog društva u Beogradu šezdesetih — prve ljubavi, rokenrol i snovi o velikom svijetu.",
            listOf("Komedija", "Drama"), listOf("Branko Cvejić", "Bogdan Diklić", "Gordana Kosanović"), 9.1,
            fakeImage(core.imagesDir, "sp_77.jpg", 500, 750, 30), fakeImage(core.imagesDir, "sb_77.jpg", 1280, 720, 31), "Ended",
        ), MatchState.MATCHED
    )
    for (e in 1..10) {
        val f = File(showDir, "Grlom u jagode S01E%02d.avi".format(e)).apply { writeText("x") }
        core.repo.insertEpisode(showId, 1, e, f.absolutePath, 700_000_000L)
        core.repo.saveEpisodeMeta(
            showId, 1, e,
            EpisodeMeta(
                listOf("Uvod", "Prva ljubav", "Ekskurzija", "Svirka", "Matura", "Ispit", "Leto", "Vojska", "Brak", "Kraj")[e - 1],
                "Bracika i društvo upadaju u nove nevolje dok pokušavaju da organizuju žurku kakvu Beograd još nije vidio.",
                fakeImage(core.imagesDir, "es_77_1_$e.jpg", 300, 169, 40 + e), "1976-0${(e % 9) + 1}-1${e % 10}", 52,
            )
        )
    }
    core.repo.allEpisodes().take(3).forEach { core.repo.setWatched(episodeKey(it.id), true) }
    core.repo.allEpisodes().getOrNull(3)?.let { core.repo.saveProgress(episodeKey(it.id), 1_200_000, 3_100_000) }
    for (n in listOf("Sopranos", "Better Call Saul", "Južni vetar")) {
        val d = File(sh, n).apply { mkdirs() }
        val id = core.repo.insertShow(d.absolutePath, n, null)
        core.repo.insertEpisode(id, 1, 1, File(d, "$n S01E01.mkv").apply { writeText("x") }.absolutePath, 1_000_000_000)
    }
    core.devices.touch("192.168.1.31", "TribePlayTV/1.0 (TCL 55C745)", "Ko to tamo peva")
    core.devices.touch("192.168.1.44", "Hisense VIDAA DLNA/1.0")

    val st = AppState(core, CoroutineScope(Dispatchers.Default)).apply { reloadBlocking() }
    shoot(out, "02-filmovi", st, core)
    st.selection = Selection.OfMovie(st.movies.first { it.parsedTitle == "Dune: Part Two" }.id)
    shoot(out, "03-film-detalji", st, core)
    st.selection = null
    st.screen = Screen.SHOWS
    shoot(out, "04-serije", st, core)
    st.selection = Selection.OfShow(showId)
    shoot(out, "05-serija-detalji", st, core)
    st.selection = null
    st.screen = Screen.FOLDERS
    shoot(out, "06-folderi", st, core)
    st.screen = Screen.DEVICES
    shoot(out, "07-uredjaji", st, core)
    st.screen = Screen.SETTINGS
    shoot(out, "08-podesavanja", st, core)
    st.screen = Screen.MOVIES
    st.fixTarget = Selection.OfMovie(st.movies.first { it.matchState == MatchState.NOT_FOUND }.id)
    shoot(out, "09-ispravka", st, core)
    core.stop()
    println("Snimci u ${out.absolutePath}")
    System.exit(0)
}

private fun shoot(out: File, name: String, st: AppState, core: KbCore) {
    val icon = loadIcon()
    val scene = ImageComposeScene(1320, 860, Density(1f)) { App(st, icon) }
    var t = 0L
    var img: Image? = null
    repeat(14) {
        img = scene.render(t)
        t += 120_000_000L
        Thread.sleep(60)
    }
    File(out, "$name.png").writeBytes(img!!.encodeToData(EncodedImageFormat.PNG)!!.bytes)
    scene.close()
}

/** Probna „slika": gradijent sa par oblika. */
private fun fakeImage(dir: File, name: String, w: Int, h: Int, seed: Int): String {
    val s = Surface.makeRasterN32Premul(w, h)
    val c = s.canvas
    val hues = listOf(0xFF2B3A55.toInt(), 0xFF5B2E48.toInt(), 0xFF27484A.toInt(), 0xFF4A3B23.toInt(), 0xFF33295A.toInt(), 0xFF1F4D3A.toInt())
    val a = hues[seed % hues.size]
    val b = hues[(seed + 2) % hues.size]
    val p = Paint().apply {
        shader = Shader.makeLinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(a, b))
    }
    c.drawRect(Rect.makeWH(w.toFloat(), h.toFloat()), p)
    val glow = Paint().apply { color = 0x33FFD08A; isAntiAlias = true }
    c.drawCircle(w * (0.3f + (seed % 5) * 0.1f), h * 0.4f, w * 0.28f, glow)
    val dark = Paint().apply { color = 0x55000000; isAntiAlias = true }
    c.drawRect(Rect.makeXYWH(0f, h * 0.72f, w.toFloat(), h * 0.28f), dark)
    File(dir, name).writeBytes(s.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 88)!!.bytes)
    return name
}
