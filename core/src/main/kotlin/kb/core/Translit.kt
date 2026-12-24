package kb.core

/** Ćirilica → latinica (srpski/crnogorski). TMDB srpske prevode daje ćirilicom. */
object Translit {
    private val map: Map<Char, String> = buildMap {
        val pairs = listOf(
            "А" to "A", "Б" to "B", "В" to "V", "Г" to "G", "Д" to "D", "Ђ" to "Đ", "Е" to "E", "Ж" to "Ž",
            "З" to "Z", "И" to "I", "Ј" to "J", "К" to "K", "Л" to "L", "Љ" to "Lj", "М" to "M", "Н" to "N",
            "Њ" to "Nj", "О" to "O", "П" to "P", "Р" to "R", "С" to "S", "Т" to "T", "Ћ" to "Ć", "У" to "U",
            "Ф" to "F", "Х" to "H", "Ц" to "C", "Ч" to "Č", "Џ" to "Dž", "Ш" to "Š",
        )
        for ((c, l) in pairs) {
            put(c[0], l)
            put(c.lowercase()[0], l.lowercase())
        }
        // ruska slova koja se ponekad provuku
        put('Й', "J"); put('й', "j"); put('Ы', "Y"); put('ы', "y"); put('Э', "E"); put('э', "e")
        put('Ю', "Ju"); put('ю', "ju"); put('Я', "Ja"); put('я', "ja"); put('Щ', "Šč"); put('щ', "šč")
        put('Ъ', ""); put('ъ', ""); put('Ь', ""); put('ь', ""); put('Ё', "E"); put('ё', "e")
    }

    fun hasCyrillic(s: String) = s.any { it in 'Ѐ'..'ӿ' }

    fun toLatin(s: String): String {
        if (!hasCyrillic(s)) return s
        val sb = StringBuilder(s.length + 8)
        for (i in s.indices) {
            val c = s[i]
            val l = map[c]
            if (l == null) { sb.append(c); continue }
            // "Љубав" → "Ljubav", ali "ЉУБАВ" → "LJUBAV"
            if (l.length == 2 && c.isUpperCase()) {
                val nextUpper = s.getOrNull(i + 1)?.isUpperCase() == true
                sb.append(if (nextUpper) l.uppercase() else l)
            } else sb.append(l)
        }
        return sb.toString()
    }
}
