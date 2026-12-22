package dev.mauricio.mclauncher.launch

import dev.mauricio.mclauncher.download.MinecraftInstallProgress
import dev.mauricio.mclauncher.download.MojangVersionInstaller
import dev.mauricio.mclauncher.instance.Instance
import java.io.File

/**
 * First launch-pipeline step: fetch the selected Mojang version and its verified game files.
 * LaunchPipeline.launch() must be called from a worker thread, never from the Android UI thread.
 */
class DownloadVersionStep(
    private val gameDirectory: File,
    private val installer: MojangVersionInstaller = MojangVersionInstaller(),
    private val onProgress: (MinecraftInstallProgress) -> Unit = {}
) : LaunchStep {
    override val name: String = "Download da versão"

    override fun run(instance: Instance) {
        installer.install(instance.version, gameDirectory, onProgress)
    }
}
