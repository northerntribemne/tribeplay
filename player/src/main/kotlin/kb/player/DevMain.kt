package kb.player

/** Proba bez servera-aplikacije: DevMain <adresa> <movie|episode|show> <id> */
fun main(args: Array<String>) {
    val base = args.getOrElse(0) { "http://127.0.0.1:8696" }
    TribePlayer.open(base, args.getOrElse(1) { "movie" }, args.getOrElse(2) { "63" }.toLong()) { kotlin.system.exitProcess(0) }
}
