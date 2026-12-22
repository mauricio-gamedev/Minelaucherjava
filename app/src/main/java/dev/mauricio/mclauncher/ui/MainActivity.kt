package dev.mauricio.mclauncher.ui

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import dev.mauricio.mclauncher.device.DeviceProfile
import dev.mauricio.mclauncher.renderer.RendererSelector

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = DeviceProfile.detect(this)
        setContentView(TextView(this).apply {
            textSize = 18f
            setPadding(48, 96, 48, 48)
            text = "GPU: ${p.gpuName}\nRAM: ${p.ramMb} MB\nHeap sugerido: ${p.heapMb} MB\n" +
                "Renderizadores: ${RendererSelector.candidates(p.gpu).joinToString { it.label }}"
        })
    }
}
