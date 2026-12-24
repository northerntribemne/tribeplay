package com.kucnibioskop.tv

import android.content.Context
import android.net.Uri

/**
 * Google TV „Continue watching" je UKLONJEN (18.11.2026): Google prikazuje samo odobrene partnerske
 * aplikacije („Watch next verification data is empty"). Ovdje samo jednom brišemo stavke koje je
 * prethodna verzija upisala u sistem TV-a.
 */
object WatchNextCleanup {
    private val URI: Uri = Uri.parse("content://android.media.tv/watch_next_program")

    fun runOnce(ctx: Context) {
        val p = ctx.getSharedPreferences("kb", Context.MODE_PRIVATE)
        if (p.getBoolean("watch_next_cleaned", false)) return
        Thread {
            val n = runCatching { ctx.contentResolver.delete(URI, null, null) }.getOrNull()
            kbLog("Watch Next obrisano: $n")
            if (n != null) p.edit().putBoolean("watch_next_cleaned", true).apply()
        }.start()
    }
}
