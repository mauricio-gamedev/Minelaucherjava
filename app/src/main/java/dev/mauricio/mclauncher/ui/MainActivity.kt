package dev.mauricio.mclauncher.ui

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import dev.mauricio.mclauncher.device.DeviceProfile
import dev.mauricio.mclauncher.download.MinecraftInstallProgress
import dev.mauricio.mclauncher.instance.Instance
import dev.mauricio.mclauncher.launch.DownloadVersionStep
import dev.mauricio.mclauncher.nativebridge.NativeBridge
import dev.mauricio.mclauncher.renderer.RendererSelector
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val downloadExecutor: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "minecraft-version-download")
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activityDestroyed = false

    private lateinit var downloadButton: Button
    private lateinit var downloadProgress: ProgressBar
    private lateinit var downloadStatus: TextView
    private var downloadInProgress = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val profile = DeviceProfile.detect(this)
        val rendererStatuses = RendererSelector.diagnostics(
            profile.gpu,
            File(applicationInfo.nativeLibraryDir)
        )
        val nativeBridgeStatus = try {
            val result = NativeBridge().add(19, 23)
            if (result == 42) {
                "OK — NativeBridge.add(19, 23) = 42."
            } else {
                "FALHA — NativeBridge.add(19, 23) retornou $result; esperado 42."
            }
        } catch (error: LinkageError) {
            val detail = error.cause?.message
                ?: error.message
                ?: error.javaClass.simpleName
            "FALHA — ${error.javaClass.simpleName}: $detail"
        } catch (error: Exception) {
            val detail = error.message?.takeIf { it.isNotBlank() }
                ?: error.javaClass.simpleName
            "FALHA — ${error.javaClass.simpleName}: $detail"
        }

        val diagnosticText = buildString {
            append("Diagnóstico do dispositivo\n")
            append("GPU: ${profile.gpuName}\n")
            append("RAM: ${profile.ramMb} MB\n")
            append("Heap sugerido: ${profile.heapMb} MB\n")
            append("Teste JNI: $nativeBridgeStatus\n")
            append("Runtime Java 21 ARM64: não instalado — download e extração ainda não implementados.\n")
            append("JVM: indisponível — JNI_CreateJavaVM ainda não foi implementado.\n")
            append("Renderizadores:\n")
            rendererStatuses.forEachIndexed { index, status ->
                if (index > 0) append("\n")
                append(status.renderer.label)
                append(": ")
                append(status.message)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 72, 48, 48)
        }

        root.addView(TextView(this).apply {
            textSize = 20f
            text = "MC Launcher"
        })

        root.addView(TextView(this).apply {
            textSize = 16f
            setPadding(0, 24, 0, 32)
            text = diagnosticText
        })

        downloadButton = Button(this).apply {
            text = "Baixar Minecraft 1.21.4"
            setOnClickListener { startVersionDownload() }
        }
        root.addView(
            downloadButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        downloadProgress = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            visibility = View.GONE
        }
        root.addView(
            downloadProgress,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 20
            }
        )

        downloadStatus = TextView(this).apply {
            textSize = 14f
            setPadding(0, 16, 0, 0)
            text = "Pronto para baixar a versão 1.21.4."
        }
        root.addView(downloadStatus)

        setContentView(ScrollView(this).apply {
            addView(root)
        })
    }

    private fun startVersionDownload() {
        if (downloadInProgress) return

        downloadInProgress = true
        downloadButton.isEnabled = false
        downloadProgress.visibility = View.VISIBLE
        downloadProgress.isIndeterminate = true
        downloadProgress.progress = 0
        downloadStatus.text = "Consultando o manifesto da Mojang..."

        val gameDirectory = File(filesDir, "minecraft")
        val instance = Instance(
            name = "Minecraft 1.21.4",
            version = DOWNLOAD_VERSION
        )
        val step = DownloadVersionStep(
            gameDirectory = gameDirectory,
            onProgress = ::showDownloadProgress
        )

        downloadExecutor.execute {
            try {
                step.run(instance)
                postDownloadUi {
                    downloadInProgress = false
                    downloadButton.isEnabled = true
                    downloadProgress.isIndeterminate = false
                    downloadProgress.progress = 100
                    downloadStatus.text =
                        "Arquivos base de Minecraft $DOWNLOAD_VERSION baixados e SHA-1 verificados. Natives Android e runtime Java ainda pendentes."
                }
            } catch (error: Exception) {
                val message = error.message?.takeIf { it.isNotBlank() }
                    ?: error.javaClass.simpleName
                postDownloadUi {
                    downloadInProgress = false
                    downloadButton.isEnabled = true
                    downloadProgress.isIndeterminate = false
                    downloadStatus.text = "Erro no download: $message"
                }
            }
        }
    }

    private fun showDownloadProgress(progress: MinecraftInstallProgress) {
        postDownloadUi {
            downloadProgress.isIndeterminate = false
            downloadProgress.progress = if (progress.total > 0) {
                progress.completed * 100 / progress.total
            } else {
                0
            }
            downloadStatus.text =
                "Baixando ${progress.resource} (${progress.completed}/${progress.total})"
        }
    }

    private fun postDownloadUi(action: () -> Unit) {
        if (activityDestroyed) return
        mainHandler.post {
            if (!activityDestroyed) action()
        }
    }

    override fun onDestroy() {
        activityDestroyed = true
        downloadExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val DOWNLOAD_VERSION = "1.21.4"
    }
}
