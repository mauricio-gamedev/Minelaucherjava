package dev.mauricio.mclauncher.renderer

import dev.mauricio.mclauncher.device.Gpu
import java.io.File

enum class Renderer(
    val label: String,
    val libraryFileName: String?
) {
    MOBILEGLUES("MobileGlues", "libmobileglues.so"),
    LTW("LTW", "libltw.so"),
    KRYPTON("Krypton Wrapper", null),
    ZINK("Zink", null)
}

data class RendererStatus(
    val renderer: Renderer,
    val packaged: Boolean,
    val message: String
)

object RendererSelector {
    /**
     * Returns preference order only. This list does not prove that a renderer is installed,
     * loadable, or compatible with the active GPU.
     */
    fun candidates(gpu: Gpu): List<Renderer> = when (gpu) {
        Gpu.MALI -> listOf(Renderer.MOBILEGLUES, Renderer.LTW, Renderer.KRYPTON)
        else -> listOf(Renderer.LTW, Renderer.MOBILEGLUES, Renderer.ZINK, Renderer.KRYPTON)
    }

    /**
     * Reports what is actually packaged in Android's native library directory.
     * A present file is not considered initialized or ABI-validated until the native loader
     * performs and records a successful load.
     */
    fun diagnostics(gpu: Gpu, nativeLibraryDirectory: File): List<RendererStatus> =
        candidates(gpu).map { renderer ->
            val libraryFileName = renderer.libraryFileName
            when {
                libraryFileName == null -> RendererStatus(
                    renderer = renderer,
                    packaged = false,
                    message = "indisponível — SONAME ARM64 não confirmado; biblioteca não empacotada."
                )

                else -> {
                    val libraryFile = File(nativeLibraryDirectory, libraryFileName)
                    when {
                        !libraryFile.isFile -> RendererStatus(
                            renderer = renderer,
                            packaged = false,
                            message = "indisponível — $libraryFileName não está empacotada."
                        )

                        libraryFile.length() <= 0L -> RendererStatus(
                            renderer = renderer,
                            packaged = false,
                            message = "indisponível — $libraryFileName está vazio."
                        )

                        else -> RendererStatus(
                            renderer = renderer,
                            packaged = true,
                            message = "binário presente; ABI, carregamento e inicialização ainda não validados."
                        )
                    }
                }
            }
        }
}
