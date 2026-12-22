package dev.mauricio.mclauncher.instance

import dev.mauricio.mclauncher.device.Gpu
import dev.mauricio.mclauncher.renderer.Renderer
import dev.mauricio.mclauncher.renderer.RendererSelector

enum class Loader { VANILLA, FABRIC, FORGE, NEOFORGE }

data class Instance(
    val name: String,
    val version: String,
    val loader: Loader = Loader.VANILLA,
    val renderer: Renderer? = null, // null = automático
    val resolutionScale: Float = 0.75f
) {
    init {
        require(name.isNotBlank()) { "Nome vazio" }
        require(resolutionScale in 0.25f..1f) { "Escala fora de 0.25..1" }
    }

    /**
     * Estimativa pelo número da versão. null = não reconhecida (ex.: snapshot).
     * O download deve preferir o campo javaVersion do JSON da Mojang.
     */
    val javaVersion: Int? get() {
        val m = Regex("""^(\d+)\.(\d+)(?:\.(\d+))?(?:-.*)?$""").find(version) ?: return null
        val major = m.groupValues[1].toInt()
        val minor = m.groupValues[2].toInt()
        val patch = m.groupValues[3].toIntOrNull() ?: 0
        return when {
            major >= 26 -> 25
            major != 1 -> null
            minor > 20 || (minor == 20 && patch >= 5) -> 21
            minor >= 17 -> 17
            else -> 8
        }
    }

    /** A escolha manual vem primeiro; os outros ficam de reserva. */
    fun renderers(gpu: Gpu): List<Renderer> =
        (listOfNotNull(renderer) + RendererSelector.candidates(gpu)).distinct()

    fun jvmArgs(heapMb: Int) = listOf("-Xms512M", "-Xmx${heapMb}M")
}
