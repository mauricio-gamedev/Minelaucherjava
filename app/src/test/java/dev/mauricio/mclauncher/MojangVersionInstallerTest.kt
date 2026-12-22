package dev.mauricio.mclauncher

import dev.mauricio.mclauncher.download.MojangVersionInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class MojangVersionInstallerTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Test
    fun downloadsVersionClientLibrariesAndUniqueAssetsWithSha1() {
        val fixture = Fixture.create()
        val installer = fixture.installer()

        val result = installer.install("1.21.4", temporaryFolder.root)

        assertEquals("1.21.4", result.versionId)
        assertEquals(21, result.javaMajorVersion)
        assertEquals(1, result.libraryFiles.size)
        assertEquals(1, result.assetCount)
        assertTrue(result.versionJsonFile.isFile)
        assertTrue(result.clientJarFile.isFile)
        assertTrue(result.libraryFiles.single().isFile)
        assertTrue(result.assetIndexFile!!.isFile)
        assertTrue(
            temporaryFolder.root.resolve("assets/objects/${fixture.assetHash.take(2)}/${fixture.assetHash}").isFile
        )
    }

    @Test
    fun reusesEveryAlreadyVerifiedFileOnSecondInstall() {
        val fixture = Fixture.create()
        val installer = fixture.installer()

        installer.install("1.21.4", temporaryFolder.root)
        installer.install("1.21.4", temporaryFolder.root)

        assertEquals(2, fixture.calls(MojangVersionInstaller.MANIFEST_URL))
        assertEquals(1, fixture.calls(Fixture.VERSION_URL))
        assertEquals(1, fixture.calls(Fixture.CLIENT_URL))
        assertEquals(1, fixture.calls(Fixture.LIBRARY_URL))
        assertEquals(1, fixture.calls(Fixture.ASSET_INDEX_URL))
        assertEquals(1, fixture.calls(fixture.assetUrl))
    }

    @Test
    fun rejectsBadSha1AndDoesNotPromotePartFile() {
        val fixture = Fixture.create(clientShaOverride = "0000000000000000000000000000000000000000")

        try {
            fixture.installer().install("1.21.4", temporaryFolder.root)
            throw AssertionError("A client JAR with a wrong SHA-1 must be rejected")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("SHA-1"))
        }

        val versionDirectory = temporaryFolder.root.resolve("versions/1.21.4")
        assertFalse(versionDirectory.resolve("1.21.4.jar").exists())
        assertFalse(versionDirectory.resolve("1.21.4.jar.part").exists())
    }

    @Test
    fun rejectsLibraryPathsThatEscapeTheGameDirectory() {
        val fixture = Fixture.create(libraryPath = "../../outside.jar")

        try {
            fixture.installer().install("1.21.4", temporaryFolder.root)
            throw AssertionError("A library path outside the game directory must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("caminho"))
        }

        assertFalse(temporaryFolder.root.parentFile.resolve("outside.jar").exists())
    }

    @Test
    fun skipsLibrariesThatDoNotMatchAndroidArm64PlatformRules() {
        val fixture = Fixture.create(
            extraLibraries = """
                ,
                {
                  "name":"test:windows-only:1.0",
                  "rules":[{"action":"allow","os":{"name":"windows"}}],
                  "downloads":{"artifact":{
                    "path":"test/windows-only/1.0/windows-only-1.0.jar",
                    "url":"https://downloads.test/windows.jar",
                    "sha1":"${sha1("windows")}",
                    "size":7
                  }}
                },
                {
                  "name":"test:x64-only:1.0",
                  "rules":[{"action":"allow","os":{"name":"linux","arch":"x86_64"}}],
                  "downloads":{"artifact":{
                    "path":"test/x64-only/1.0/x64-only-1.0.jar",
                    "url":"https://downloads.test/x64.jar",
                    "sha1":"${sha1("x64only")}",
                    "size":6
                  }}
                }
            """.trimIndent(),
            extraResponses = mapOf(
                "https://downloads.test/windows.jar" to "windows".toByteArray(),
                "https://downloads.test/x64.jar" to "x64only".toByteArray()
            )
        )

        val result = fixture.installer().install("1.21.4", temporaryFolder.root)

        assertEquals(1, result.libraryFiles.size)
        assertFalse(temporaryFolder.root.resolve("libraries/test/windows-only").exists())
        assertFalse(temporaryFolder.root.resolve("libraries/test/x64-only").exists())
    }

    @Test
    fun failsClearlyWhenVersionIsNotInMojangManifest() {
        val fixture = Fixture.create()

        try {
            fixture.installer().install("does-not-exist", temporaryFolder.root)
            throw AssertionError("Unknown versions must not be guessed")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("não encontrada"))
        }
    }

    private class Fixture(
        val responses: Map<String, ByteArray>,
        val assetHash: String,
        val assetUrl: String
    ) {
        private val counts = ConcurrentHashMap<String, AtomicInteger>()

        fun calls(url: String): Int = counts[url]?.get() ?: 0

        fun installer() = MojangVersionInstaller { url ->
            val key = url.toString()
            counts.computeIfAbsent(key) { AtomicInteger() }.incrementAndGet()
            responses[key]?.inputStream() ?: throw IOException("Unexpected URL: $key")
        }

        companion object {
            const val VERSION_URL = "https://meta.test/1.21.4.json"
            const val CLIENT_URL = "https://downloads.test/client.jar"
            const val LIBRARY_URL = "https://downloads.test/library.jar"
            const val ASSET_INDEX_URL = "https://meta.test/assets.json"

            fun create(
                clientShaOverride: String? = null,
                libraryPath: String = "test/library/1.0/library-1.0.jar",
                extraLibraries: String = "",
                extraResponses: Map<String, ByteArray> = emptyMap()
            ): Fixture {
                val clientBytes = "client-jar".toByteArray()
                val libraryBytes = "library".toByteArray()
                val assetBytes = "asset-object".toByteArray()
                val clientHash = clientShaOverride ?: sha1(clientBytes)
                val libraryHash = sha1(libraryBytes)
                val assetHash = sha1(assetBytes)
                val assetUrl = "https://resources.download.minecraft.net/" + assetHash.take(2) + "/" + assetHash

                val versionJson = """
                    {
                      "id":"1.21.4",
                      "javaVersion":{"majorVersion":21},
                      "downloads":{"client":{
                        "url":"$CLIENT_URL",
                        "sha1":"$clientHash",
                        "size":${clientBytes.size}
                      }},
                      "libraries":[
                        {
                          "name":"test:library:1.0",
                          "downloads":{"artifact":{
                            "path":"$libraryPath",
                            "url":"$LIBRARY_URL",
                            "sha1":"$libraryHash",
                            "size":${libraryBytes.size}
                          }}
                        }$extraLibraries
                      ],
                      "assetIndex":{
                        "id":"1.21.4",
                        "url":"$ASSET_INDEX_URL",
                        "sha1":"${sha1(assetIndexJson(assetHash).toByteArray())}"
                      }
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

                return Fixture(
                    mapOf(
                        MojangVersionInstaller.MANIFEST_URL to manifestJson,
                        VERSION_URL to versionJson,
                        CLIENT_URL to clientBytes,
                        LIBRARY_URL to libraryBytes,
                        ASSET_INDEX_URL to assetIndexJson(assetHash).toByteArray(),
                        assetUrl to assetBytes
                    ) + extraResponses,
                    assetHash,
                    assetUrl
                )
            }

            private fun assetIndexJson(hash: String) = """
                {
                  "objects":{
                    "icons/icon.png":{"hash":"$hash","size":12},
                    "duplicate/path.png":{"hash":"$hash","size":12}
                  }
                }
            """.trimIndent()
        }
    }

    companion object {
        private fun sha1(value: String): String = sha1(value.toByteArray())

        private fun sha1(value: ByteArray): String =
            MessageDigest.getInstance("SHA-1").digest(value)
                .joinToString("") { "%02x".format(it) }
    }
}
