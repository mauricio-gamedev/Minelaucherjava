package dev.mauricio.mclauncher.renderer

import dev.mauricio.mclauncher.device.Gpu

enum class Renderer(val label: String) {
    MOBILEGLUES("MobileGlues"), LTW("LTW"), KRYPTON("Krypton Wrapper"), ZINK("Zink")
}

object RendererSelector {
    /**
     * Ordem de tentativa. É um PONTO DE PARTIDA, ainda não medido no aparelho.
     * Depois de testar, ajuste aqui por versão do jogo.
     */
    fun candidates(gpu: Gpu): List<Renderer> = when (gpu) {
        Gpu.MALI -> listOf(Renderer.MOBILEGLUES, Renderer.LTW, Renderer.KRYPTON)
        else -> listOf(Renderer.LTW, Renderer.MOBILEGLUES, Renderer.ZINK, Renderer.KRYPTON)
    }
}
