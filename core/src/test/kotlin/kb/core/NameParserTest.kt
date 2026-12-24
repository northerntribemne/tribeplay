package kb.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class NameParserTest {
    private fun movie(path: String) = NameParser.parseMovie(File(path))
    private fun ep(path: String) = NameParser.parseEpisode(File(path))

    @Test fun movies() {
        assertEquals(NameParser.MovieGuess("The Matrix", 1999), movie("D:/Filmovi/The.Matrix.1999.1080p.BluRay.x264.mkv"))
        assertEquals(NameParser.MovieGuess("Blade Runner 2049", 2017), movie("D:/Filmovi/Blade Runner 2049 (2017).mkv"))
        assertEquals(NameParser.MovieGuess("2012", 2009), movie("D:/Filmovi/2012 (2009).mp4"))
        assertEquals(NameParser.MovieGuess("1917", 2019), movie("D:/Filmovi/1917.2019.2160p.mkv"))
        assertEquals(NameParser.MovieGuess("Inception", null), movie("D:/Filmovi/Inception.1080p.BluRay.x264.mkv"))
        assertEquals(NameParser.MovieGuess("Ko to tamo peva", 1980), movie("D:/Filmovi/Ko to tamo peva (1980)/movie.avi"))
        assertEquals(NameParser.MovieGuess("Maratonci trče počasni krug", 1982), movie("D:/Filmovi/Maratonci trče počasni krug (1982)/Maratonci.avi"))
        assertEquals(NameParser.MovieGuess("Charlottes Web", 2006), movie("D:/Filmovi/Charlottes.Web.2006.DVDRip.avi"))
        assertEquals(NameParser.MovieGuess("Dune Part Two", 2024), movie("D:/Filmovi/[YTS] Dune.Part.Two.2024.1080p.WEBRip.mp4"))
    }

    @Test fun episodes() {
        assertEquals(NameParser.EpisodeGuess("Breaking Bad", 1, 2), ep("D:/Serije/Breaking Bad/Season 1/Breaking.Bad.S01E02.720p.mkv"))
        assertEquals(NameParser.EpisodeGuess("The Office", 3, 12), ep("D:/Serije/The Office/The.Office.US.3x12.avi")?.copy(show = "The Office"))
        assertEquals(NameParser.EpisodeGuess(null, 2, 5), ep("D:/Serije/Grlom u jagode/Sezona 2/05 - Naslov.avi"))
        assertEquals(2, ep("D:/Serije/Mini/Mini Ep02.mkv")?.episode)
        assertNull(ep("D:/Serije/Nesto/Film.1920x1080.mkv"))
        val g = assertNotNull(ep("D:/Serije/Show (2008)/Show.2008.S02E10.mkv"))
        assertEquals("Show", g.show)
    }

    @Test fun realShowFolders() {
        assertEquals(NameParser.MovieGuess("Alien - Earth", 2025), NameParser.parseMovieName("Alien - Earth (2025)"))
        assertEquals(NameParser.MovieGuess("Crystal Lake", 2026), NameParser.parseMovieName("Crystal.Lake.2026.S01.1080p.WEB.H264-CAKES"))
        assertEquals(NameParser.MovieGuess("Dexter - Resurrection", null), NameParser.parseMovieName("Dexter - Resurrection"))
        val e = assertNotNull(ep("M:/TV Shows/Alien - Earth (2025)/Season 01/Alien - Earth (2025) - S01E05 - In Space, No One Can Hear You Scream.mkv"))
        assertEquals(1, e.season); assertEquals(5, e.episode); assertEquals("Alien - Earth", e.show)
        assertEquals(NameParser.norm("Alien: Earth"), NameParser.norm("Alien - Earth"))
        assertEquals(FolderKind.SHOWS, NameParser.guessKind(File("M:/SHARING/TV Shows")))
        kotlin.test.assertTrue(NameParser.looksLikeEpisode("Carrie (2026) - S01E01 - First Period"))
        kotlin.test.assertTrue(!NameParser.looksLikeEpisode("Blade Runner 2049 (2017)"))
    }

    @Test fun translit() {
        assertEquals("Ljubav i Džez — Đorđe Ćirić", Translit.toLatin("Љубав и Џез — Ђорђе Ћирић"))
        assertEquals("LJUBAV", Translit.toLatin("ЉУБАВ"))
    }

    @Test fun plurals() {
        assertEquals("1 film", plural(1, "film", "filma", "filmova"))
        assertEquals("3 filma", plural(3, "film", "filma", "filmova"))
        assertEquals("12 filmova", plural(12, "film", "filma", "filmova"))
        assertEquals("21 film", plural(21, "film", "filma", "filmova"))
    }
}
