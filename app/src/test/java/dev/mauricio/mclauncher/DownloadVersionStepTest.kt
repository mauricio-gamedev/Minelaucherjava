package dev.mauricio.mclauncher

import dev.mauricio.mclauncher.download.MinecraftInstallProgress
import dev.mauricio.mclauncher.download.MojangVersionInstaller
import dev.mauricio.mclauncher.instance.Instance
import dev.mauricio.mclauncher.launch.DownloadVersionStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest

class DownloadVersionStepTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Test
    fun downloadsRequestedVersionAndForwardsProgress() {
        val clientJar = "minecraft-client".toByteArray()
        val versionJson = """
            {
              "id":"1.21.4",
              "javaVersion":{"majorVersion":21},
              "downloads":{"client":{
                "url":"$CLIENT_URL",
                "sha1":"${sha1(clientJar)}",
                "size":${clientJar.size}
              }},
              "libraries":[]
            }
        """.trimIndent().toByteArray()
        val manifestJson = """
            {
              "latest":{"release":"1.21.4","snapshot":"1.21.4"},
              "versions":[{
                "id":"1.21.4",
                "type":"release",
                "url":"$VERSION_URL",
                "sha1":"${sha1(versionJson)}"
              }]
            }
        """.trimIndent().toByteArray()
        val responses = mapOf(
            MojangVersionInstaller.MANIFEST_URL to manifestJson,
            VERSION_URL to versionJson,
            CLIENT_URL to clientJar
        )
        val gameDirectory = temporaryFolder.newFolder("minecraft")
        val progress = mutableListOf<MinecraftInstallProgress>()
        val installer = MojangVersionInstaller { url ->
            responses[url.toString()]?.inputStream()
                ?: throw IOException("URL inesperada no teste: $url")
        }
        val step = DownloadVersionStep(gameDirectory, installer, progress::add)

        step.run(Instance(name = "Minecraft 1.21.4", version = "1.21.4"))

        assertTrue(gameDirectory.resolve("versions/1.21.4/1.21.4.json").isFile)
        assertTrue(gameDirectory.resolve("versions/1.21.4/1.21.4.jar").isFile)
        assertEquals(listOf(1, 2), progress.map { it.completed })
        assertTrue(progress.all { it.total == 2 })
        assertEquals("1.21.4.jar", progress.last().resource)
    }

    companion object {
        private const val VERSION_URL = "https://meta.test/1.21.4.json"
        private const val CLIENT_URL = "https://downloads.test/client.jar"

        private fun sha1(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-1").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
