package dev.mauricio.mclauncher

import dev.mauricio.mclauncher.device.Gpu
import dev.mauricio.mclauncher.renderer.Renderer
import dev.mauricio.mclauncher.renderer.RendererSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RendererAvailabilityTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Test
    fun maliBackendOrderIsPreservedButMissingNativeLibrariesAreUnavailable() {
        val statuses = RendererSelector.diagnostics(Gpu.MALI, temporaryFolder.root)

        assertEquals(
            listOf(Renderer.MOBILEGLUES, Renderer.LTW, Renderer.KRYPTON),
            statuses.map { it.renderer }
        )
        assertTrue(statuses.all { !it.packaged })
        assertTrue(statuses[0].message.contains("libmobileglues.so"))
        assertTrue(statuses[1].message.contains("libltw.so"))
        assertTrue(statuses[2].message.contains("SONAME ARM64"))
    }

    @Test
    fun unknownKryptonLibraryNameIsNotGuessed() {
        val status = RendererSelector.diagnostics(Gpu.MALI, temporaryFolder.root)
            .single { it.renderer == Renderer.KRYPTON }

        assertFalse(status.packaged)
        assertTrue(status.message.contains("SONAME ARM64 não confirmado"))
        assertEquals(null, Renderer.KRYPTON.libraryFileName)
    }
}
