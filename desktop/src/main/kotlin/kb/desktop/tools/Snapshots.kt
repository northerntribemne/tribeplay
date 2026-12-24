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

/** Slobodni kratki filmovi (Blender Studio, CC BY) — u slikama ekrana nema zaštićenih naslova ni plakata. */
private class DemoFilm(val title: String, val year: Int, val director: String, val min: Int, val genres: List<String>, val text: String)

private val FILMS = listOf(
    DemoFilm("Sintel", 2010, "Colin Levy", 15, listOf("Animirani", "Fantastika"), "Djevojka Sintel putuje svijetom i traži izgubljenog zmaja sa kojim se sprijateljila. Put je vodi kroz snijeg, pustinju i gradove, sve do odgovora koji nije očekivala."),
    DemoFilm("Big Buck Bunny", 2008, "Sacha Goedegebure", 10, listOf("Animirani", "Komedija"), "Dobroćudni veliki zec uživa u livadi dok ga ne iznerviraju tri nestašna glodara. Tada smišlja plan."),
    DemoFilm("Tears of Steel", 2012, "Ian Hubert", 12, listOf("Naučna fantastika"), "Grupa boraca i naučnika okuplja se u Amsterdamu da spasi svijet od robota, a jedan davni raskid igra glavnu ulogu."),
    DemoFilm("Elephants Dream", 2006, "Bassam Kurdali", 11, listOf("Animirani", "Fantastika"), "Stari Pru vodi mladog Ema kroz ogromnu mašinu koju samo on razumije. Ili tako barem tvrdi."),
    DemoFilm("Cosmos Laundromat", 2015, "Mathieu Auvray", 12, listOf("Animirani", "Avantura"), "Na pustom ostrvu ovca Franck upoznaje čudnog trgovca koji joj nudi sve živote koje poželi."),
    DemoFilm("Spring", 2019, "Andy Goralczyk", 8, listOf("Animirani", "Fantastika"), "Pastirica i njen pas susreću se sa drevnim duhovima da bi se nastavio krug života i došlo proljeće."),
    DemoFilm("Agent 327", 2017, "Colin Levy", 4, listOf("Animirani", "Akcija"), "Tajni agent istražuje sumnjivu berbernicu u Amsterdamu."),
    DemoFilm("Hero", 2018, "Daniel Martinez Lara", 4, listOf("Animirani", "Avantura"), "Mali junak kreće u veliku avanturu nacrtanu rukom."),
    DemoFilm("Coffee Run", 2020, "Hjalti Hjalmarsson", 3, listOf("Animirani", "Drama"), "Uz jutarnju kafu mlada žena trči kroz uspomene na jednu vezu."),
    DemoFilm("Sprite Fright", 2021, "Matthew Luhn", 10, listOf("Animirani", "Komedija", "Horor"), "Grupa tinejdžera u šumi nailazi na slatka bića koja nisu tako bezazlena."),
    DemoFilm("Charge", 2022, "Hjalti Hjalmarsson", 5, listOf("Animirani", "Akcija"), "Starac u pustom svijetu provaljuje u fabriku baterija da bi preživio."),
    DemoFilm("Wing It!", 2023, "Rik Schutte", 4, listOf("Animirani", "Komedija"), "Mačka i pas pokušavaju da polete raketom od kućnih stvari."),
)

/**
 * Renderuje ekrane sa probnim podacima u PNG (za README i provjeru dizajna).
 * args: izlazni folder, folder probne biblioteke, [port] — sa portom poslije slika drži probni server dok se ne pojavi fajl „stop".
 */
fun main(args: Array<String>) {
    val out = File(args[0]).apply { mkdirs() }
    val base = File(args[1]).apply { mkdirs() }

    val core = KbCore(File(base, "TribePlay"))
    ImageCache.imagesDir = core.imagesDir
    val mv = File(base, "Filmovi").apply { mkdirs() }
    val sh = File(base, "Serije").apply { mkdirs() }
    core.repo.addFolder(mv.absolutePath, FolderKind.MOVIES)
    core.repo.addFolder(sh.absolutePath, FolderKind.SHOWS)
    core.settings.tmdbKey = "demo"
    core.settings.serverName = "Tribe Play"
    FILMS.forEachIndexed { i, d ->
        val f = File(mv, "${d.title.replace("!", "")} (${d.year}).mkv").apply { writeText("x") }
        val id = core.repo.insertMovie(f.absolutePath, 600_000_000L + i * 97_000_000L, d.title, d.year)
        val poster = fakeImage(core.imagesDir, "mp_$i.jpg", 500, 750, i, d.title)
        val back = fakeImage(core.imagesDir, "mb_$i.jpg", 1280, 720, i)
        core.repo.saveMovieMeta(
            id, MovieMeta(1000 + i, d.title, d.title, d.year, d.text, null, d.genres, emptyList(), d.director, null, d.min, poster, back),
            MatchState.MATCHED
        )
        if (i in listOf(0, 4, 5)) core.repo.saveProgress(movieKey(id), d.min * 60_000L * (3 + i) / 11, d.min * 60_000L)
        if (i in listOf(1, 3)) core.repo.setWatched(movieKey(id), true)
    }
    val showDir = File(sh, "Caminandes").apply { mkdirs() }
    val showId = core.repo.insertShow(showDir.absolutePath, "Caminandes", 2013)
    core.repo.saveShowMeta(
        showId, ShowMeta(
            77, "Caminandes", null, 2013, "Lama Koro u Patagoniji uporno pokušava da dođe do hrane, a put joj svaki put presijeca nova prepreka.",
            listOf("Animirani", "Komedija"), emptyList(), null,
            fakeImage(core.imagesDir, "sp_77.jpg", 500, 750, 3, "Caminandes"), fakeImage(core.imagesDir, "sb_77.jpg", 1280, 720, 3), "Ended",
        ), MatchState.MATCHED
    )
    listOf("Llama Drama" to "2013-01-01", "Gran Dillama" to "2013-11-22", "Llamigos" to "2016-01-30").forEachIndexed { i, (name, date) ->
        val e = i + 1
        val f = File(showDir, "Caminandes S01E%02d.mkv".format(e)).apply { writeText("x") }
        core.repo.insertEpisode(showId, 1, e, f.absolutePath, 120_000_000L)
        core.repo.saveEpisodeMeta(
            showId, 1, e, EpisodeMeta(name, "Koro ne odustaje, ma šta da mu se nađe na putu.", fakeImage(core.imagesDir, "es_77_1_$e.jpg", 600, 338, 3 + i), date, 3)
        )
    }
    core.repo.allEpisodes().firstOrNull()?.let { core.repo.setWatched(episodeKey(it.id), true) }
    core.devices.touch("192.168.1.31", "TribePlayTV/1.0 (Android TV)", "Sintel")

    val port = args.getOrNull(2)?.toIntOrNull()
    if (port != null) { core.settings.port = port; core.server.start(port); Thread.sleep(1500) }
    val st = AppState(core, CoroutineScope(Dispatchers.Default)).apply { reloadBlocking() }
    shoot(out, "server-filmovi", st, core)
    st.selection = Selection.OfMovie(st.movies.first { it.parsedTitle == "Sintel" }.id)
    shoot(out, "server-detalji", st, core)
    st.selection = null
    st.screen = Screen.FOLDERS
    shoot(out, "server-folderi", st, core)
    println("Snimci u ${out.absolutePath}")

    if (port != null) {
        println("Probni server na portu $port")
        val stop = File(base, "stop")
        while (!stop.exists()) Thread.sleep(500)
    }
    core.stop()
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

/** Probni plakat: slojevi planina, sunce i naslov. */
private fun fakeImage(dir: File, name: String, w: Int, h: Int, seed: Int, title: String? = null): String {
    val s = Surface.makeRasterN32Premul(w, h)
    val c = s.canvas
    // nebo gore, nebo dolje, najdalji sloj, najbliži sloj
    val pal = listOf(
        intArrayOf(0xFF1B2A4A.toInt(), 0xFFE08A4F.toInt(), 0xFF6B4A5E.toInt(), 0xFF141A2B.toInt()),
        intArrayOf(0xFF3E8FB0.toInt(), 0xFFF3E3A6.toInt(), 0xFF6FA287.toInt(), 0xFF1D4435.toInt()),
        intArrayOf(0xFF14323B.toInt(), 0xFF6FB7B2.toInt(), 0xFF3B6E75.toInt(), 0xFF0B1B21.toInt()),
        intArrayOf(0xFF5A3A6E.toInt(), 0xFFF2A66B.toInt(), 0xFF94546B.toInt(), 0xFF2A1733.toInt()),
        intArrayOf(0xFF2C3E63.toInt(), 0xFFB6C7D9.toInt(), 0xFF6C82A0.toInt(), 0xFF182235.toInt()),
        intArrayOf(0xFF4C6B3C.toInt(), 0xFFF0D98A.toInt(), 0xFF7E9A58.toInt(), 0xFF22351F.toInt()),
        intArrayOf(0xFF401C24.toInt(), 0xFFD9583B.toInt(), 0xFF7E3336.toInt(), 0xFF1C0D12.toInt()),
    )[seed % 7]
    val fw = w.toFloat(); val fh = h.toFloat()
    c.drawRect(Rect.makeWH(fw, fh), Paint().apply { shader = Shader.makeLinearGradient(0f, 0f, 0f, fh * 0.75f, intArrayOf(pal[0], pal[1])) })
    val rnd = java.util.Random(seed * 7919L + 13)
    val sx = fw * (0.25f + rnd.nextFloat() * 0.5f); val sy = fh * (0.3f + rnd.nextFloat() * 0.12f); val r = minOf(fw, fh) * 0.11f
    c.drawCircle(sx, sy, r * 1.7f, Paint().apply { color = 0x22FFFFFF; isAntiAlias = true })
    c.drawCircle(sx, sy, r, Paint().apply { color = 0xDDFFF3D6.toInt(); isAntiAlias = true })
    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = ((a shr sh and 255) * (1 - t) + (b shr sh and 255) * t).toInt() shl sh
        return 0xFF000000.toInt() or ch(16) or ch(8) or ch(0)
    }
    for (layer in 0..3) {
        val y0 = fh * (0.48f + layer * 0.12f); val amp = fh * (0.11f - layer * 0.015f)
        val p1 = rnd.nextFloat() * 6f; val p2 = rnd.nextFloat() * 6f; val f1 = 2.2f + rnd.nextFloat() * 2; val f2 = 6f + rnd.nextFloat() * 4
        val path = Path().moveTo(0f, fh)
        for (i in 0..60) {
            val x = i / 60f
            val ridge = kotlin.math.abs(kotlin.math.sin(x * f1 + p1)) * 0.75f + kotlin.math.abs(kotlin.math.sin(x * f2 + p2)) * 0.25f
            path.lineTo(x * fw, y0 - ridge * amp * 1.6f)
        }
        path.lineTo(fw, fh).closePath()
        c.drawPath(path, Paint().apply { color = mix(pal[2], pal[3], layer / 3f); isAntiAlias = true })
    }
    title?.let {
        val face = FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.BOLD)
        var size = fw * 0.15f
        val lines = if (it.length > 9 && ' ' in it) it.split(' ').let { p -> if (p.size > 2) listOf(p.dropLast(1).joinToString(" "), p.last()) else p } else listOf(it)
        while (lines.any { l -> Font(face, size).measureTextWidth(l) > fw * 0.84f }) size *= 0.95f
        val font = Font(face, size)
        lines.forEachIndexed { i, l ->
            c.drawString(l, (fw - font.measureTextWidth(l)) / 2, fh * 0.9f - (lines.size - 1 - i) * size * 1.1f, font, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        }
    }
    File(dir, name).writeBytes(s.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 90)!!.bytes)
    return name
}
