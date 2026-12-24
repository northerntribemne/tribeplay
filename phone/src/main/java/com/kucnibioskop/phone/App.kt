package com.kucnibioskop.phone

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import kb.core.KbCore
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Server", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Obavještenje dok Tribe Play server radi"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    companion object {
        const val CHANNEL = "server"
    }
}

/** Jedno jezgro za cijelu aplikaciju (dijele ga servis i ekran). */
object Engine {
    @Volatile private var core: KbCore? = null

    @Synchronized
    fun get(ctx: Context): KbCore {
        core?.let { return it }
        // sqlite-jdbc: nativnu biblioteku učitaj iz APK-a (jniLibs), ne raspakivanjem u podatke aplikacije
        System.setProperty("org.sqlite.lib.path", ctx.applicationInfo.nativeLibraryDir)
        System.setProperty("org.sqlite.lib.name", "libsqlitejdbc.so")
        // stalna oznaka ovog telefona za druge servere (režim „Samo odobreni" ga pamti i kad se IP promijeni)
        runCatching { android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.ANDROID_ID) }
            .getOrNull()?.takeIf { it.isNotBlank() }?.let { kb.core.LanSweep.deviceId = it }
        return KbCore(File(ctx.filesDir, "kb")).also {
            if (it.settings.serverName == "Tribe Play" && !prefs(ctx).getBoolean("name_set", false)) it.settings.serverName = "Tribe Play (telefon)"
            // preimenovan folder na telefonu (…/KucniBioskop → …/TribePlay): prati ga, skeniranje sredi ostalo
            it.repo.folders().forEach { f ->
                if (!File(f.path).isDirectory && f.path.contains("KucniBioskop")) {
                    val np = f.path.replace("KucniBioskop", "TribePlay")
                    if (File(np).isDirectory) it.repo.updateFolderPath(f.id, np)
                }
            }
            // stari raspored (…/Movies/TribePlay/Filmovi) → jedan folder Filmovi/Serije u korijenu interne memorije
            mergeLegacy(it)
            // poslati fajlovi bez foldera u biblioteci idu u /sdcard/Filmovi|Serije (ili SD karticu)
            it.transfer.defaultBase = uploadBase(ctx)
            syncVolumes(ctx, it)
            it.transfer.defaultAllowDelete = true   // brisanje sa TV-a / iz browser-a (vlasnik može isključiti)
            core = it
        }
    }

    /**
     * Interna memorija i SD kartica: na svakoj se koriste folderi „Filmovi" i „Serije".
     * Postojeći se dodaju u biblioteku; ako ih nema, prave se (gdje Android dozvoljava).
     * Na SD kartici Android 6–10 aplikaciji dozvoljava pisanje samo u njen folder (Android/data/…),
     * pa se i on koristi — tu idu primljeni filmovi, a ručno ubačeni u koren kartice (Filmovi/Serije) se samo čitaju.
     */
    fun syncVolumes(ctx: Context, core: KbCore) {
        runCatching {
            val roots = mutableListOf<File>()
            roots += android.os.Environment.getExternalStorageDirectory()
            val sdApp = ctx.getExternalFilesDirs(null).drop(1).filterNotNull()
            sdApp.forEach { d -> val i = d.path.indexOf("/Android/data/"); if (i > 0) roots += File(d.path.substring(0, i)) }
            val known = core.repo.folders().map { File(it.path).absoluteFile }.toMutableList()
            fun add(dir: File, kind: kb.core.FolderKind) {
                if (dir.isDirectory && dir.canRead() && known.none { it == dir.absoluteFile }) {
                    core.repo.addFolder(dir.absolutePath, kind); known += dir.absoluteFile
                }
            }
            val names = listOf("Filmovi" to kb.core.FolderKind.MOVIES, "Serije" to kb.core.FolderKind.SHOWS)
            for (r in roots) for ((n, k) in names) {
                val d = File(r, n)
                if (!d.exists()) runCatching { d.mkdirs() }
                add(d, k)
            }
            for (base in sdApp) for ((n, k) in names) {
                val d = File(base, n)
                if (!d.exists()) runCatching { d.mkdirs() }
                add(d, k)
            }
            core.library.notifyChanged()
        }
    }

    /**
     * Ranije su primljeni filmovi išli u /sdcard/Movies/TribePlay/Filmovi, a ručno ubačeni u /sdcard/Filmovi — dva foldera.
     * Premjesti sve u /sdcard/Filmovi i /sdcard/Serije (ista memorija → samo preimenovanje, trenutno) i prepiši putanje
     * u bazi, da napredak gledanja i prepoznati naslovi ostanu. Ono što već postoji pod istim imenom ostaje gdje jeste.
     */
    private fun mergeLegacy(core: KbCore) = runCatching {
        val root = android.os.Environment.getExternalStorageDirectory()
        val old = File(root, "Movies/TribePlay")
        if (!old.isDirectory) return@runCatching
        for (n in listOf("Filmovi", "Serije")) {
            val src = File(old, n)
            if (!src.isDirectory) continue
            val dst = File(root, n).apply { mkdirs() }
            fun move(from: File, to: File) {
                if (!to.exists()) {
                    if (from.renameTo(to)) { core.repo.movePaths(from.absolutePath, to.absolutePath); kb.core.Log.i("Premješteno: ${from.path} → ${to.path}") }
                } else if (from.isDirectory && to.isDirectory) {
                    from.listFiles()?.forEach { move(it, File(to, it.name)) }   // isti folder serije/filma već postoji → spoji sadržaj
                    if (from.listFiles()?.isEmpty() == true) from.delete()
                }
            }
            src.listFiles()?.forEach { move(it, File(dst, it.name)) }
            if (src.listFiles()?.isEmpty() == true) src.delete()
            if (core.repo.folders().none { File(it.path).absoluteFile == dst.absoluteFile })
                core.repo.addFolder(dst.absolutePath, if (n == "Filmovi") kb.core.FolderKind.MOVIES else kb.core.FolderKind.SHOWS)
        }
        // folderi biblioteke koji su pokazivali na stari raspored, a sad su prazni/nestali
        core.repo.folders().filter { it.path.startsWith(old.absolutePath) && File(it.path).listFiles().isNullOrEmpty() }
            .forEach { f -> File(f.path).delete(); core.repo.removeFolder(f.id) }
        if (old.listFiles()?.isEmpty() == true) old.delete()
    }.onFailure { kb.core.Log.e("spajanje foldera", it) }

    /**
     * Gdje idu primljeni fajlovi kad nijedan folder biblioteke nije upisiv.
     * Android 6–9 ne da aplikacijama da pišu po SD kartici, osim u njihov folder (Android/data/…) —
     * zato na starim tabletima sa SD karticom koristimo njega (ima mnogo više mjesta od interne memorije).
     */
    fun uploadBase(ctx: Context): File {
        val internal = android.os.Environment.getExternalStorageDirectory()   // → /sdcard/Filmovi, /sdcard/Serije
        if (android.os.Build.VERSION.SDK_INT >= 30) return internal
        val sd = ctx.getExternalFilesDirs(null).drop(1).filterNotNull()
            .firstOrNull { android.os.Environment.getExternalStorageState(it) == android.os.Environment.MEDIA_MOUNTED }
        return if (sd != null && sd.usableSpace > internal.parentFile.let { p -> (p ?: internal).usableSpace }) File(sd, "TribePlay") else internal
    }

    fun prefs(ctx: Context) = ctx.getSharedPreferences("server", Context.MODE_PRIVATE)
}
