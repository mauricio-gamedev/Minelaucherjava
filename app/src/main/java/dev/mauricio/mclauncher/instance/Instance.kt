package dev.mauricio.mclauncher.instance

import dev.mauricio.mclauncher.renderer.Renderer

enum class Loader { VANILLA, FABRIC, FORGE, NEOFORGE }

data class Instance(
    val name: String,
    val version: String,
    val loader: Loader = Loader.VANILLA,
    val renderer: Renderer? = null, // null = automático
    val resolutionScale: Float = 0.75f
) {
    /** Só para versões finais (ex.: 1.21.4, 26.1); snapshots devem usar o JSON da Mojang. */
    val javaVersion: Int get() {
        val p = version.split(".").map { it.toIntOrNull() ?: 0 }
        if (p[0] >= 26) return 25
        val minor = p.getOrElse(1) { 0 }
        val patch = p.getOrElse(2) { 0 }
        return when {
            minor > 20 || (minor == 20 && patch >= 5) -> 21
            minor >= 17 -> 17
            else -> 8
        }
    }

    fun jvmArgs(heapMb: Int) = listOf("-Xms512M", "-Xmx${heapMb}M")
}
