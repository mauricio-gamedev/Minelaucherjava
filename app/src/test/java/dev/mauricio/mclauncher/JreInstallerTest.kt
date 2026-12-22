package dev.mauricio.mclauncher

import dev.mauricio.mclauncher.runtime.JreInstaller
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class JreInstallerTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Test
    fun verifiesHashesExtractsJreAndReturnsDiscoveredJavaHome() {
        val archive = createJreArchive()
        val logs = mutableListOf<String>()
        val result = installer(logs).installArchiveForTest(
            archive,
            archive.length(),
            sha1(archive),
            sha256(archive)
        )

        assertEquals(
            temporaryFolder.root.resolve("runtime/jre21").canonicalFile,
            result.javaHome.canonicalFile
        )
        assertEquals("21.0.1", result.javaVersion)
        assertEquals(
            File(result.javaHome, "lib/server/libjvm.so").canonicalFile,
            result.libJvmArchiveFile.canonicalFile
        )
        assertTrue(result.jarFiles.any { it.name == "modules-test.jar" })
        assertTrue(File(result.javaHome, "legal/jdk.dynalink/ADDITIONAL_LICENSE_INFO").isFile)
        assertTrue(logs.any { it.contains("java.home=") })
        assertTrue(logs.any { it.contains("lib/server/libjvm.so") })
        assertTrue(
            File(temporaryFolder.root, "runtime/jre21-android-arm64.tar.xz").isFile
        )
        assertFalse(
            File(temporaryFolder.root, "runtime/jre21-android-arm64.tar.xz.part").exists()
        )
    }

    @Test
    fun rejectsWrongSha1WithoutPromotingArchiveOrRuntime() {
        val archive = createJreArchive()

        try {
            installer().installArchiveForTest(
                archive,
                archive.length(),
                "0000000000000000000000000000000000000000",
                sha256(archive)
            )
            throw AssertionError("A JRE archive with a wrong SHA-1 must be rejected")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("SHA-1"))
        }

        assertFalse(File(temporaryFolder.root, "runtime/jre21-android-arm64.tar.xz").exists())
        assertFalse(File(temporaryFolder.root, "runtime/jre21").exists())
        assertFalse(File(temporaryFolder.root, "runtime/jre21-android-arm64.tar.xz.part").exists())
    }

    @Test
    fun rejectsPathTraversalAndDoesNotCreateRuntime() {
        val archive = createArchive { tar ->
            addFile(tar, "../outside.txt", "escape".toByteArray())
        }

        try {
            installer().installArchiveForTest(
                archive,
                archive.length(),
                sha1(archive),
                sha256(archive)
            )
            throw AssertionError("Path traversal must be rejected")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("path", ignoreCase = true))
        }

        assertFalse(File(temporaryFolder.root, "outside.txt").exists())
        assertFalse(File(temporaryFolder.root, "runtime/jre21").exists())
    }

    @Test
    fun rejectsSymbolicLinksThatEscapeRuntimeRoot() {
        val archive = createArchive { tar ->
            addDirectory(tar, "bin")
            addSymbolicLink(tar, "bin/java", "../../../outside")
        }

        try {
            installer().installArchiveForTest(
                archive,
                archive.length(),
                sha1(archive),
                sha256(archive)
            )
            throw AssertionError("An escaping symbolic link must be rejected")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("escape", ignoreCase = true))
        }

        assertFalse(File(temporaryFolder.root, "outside").exists())
        assertFalse(File(temporaryFolder.root, "runtime/jre21").exists())
    }

    @Test
    fun rejectsAbsoluteSymbolicLinkTargets() {
        val archive = createArchive { tar ->
            addDirectory(tar, "bin")
            addSymbolicLink(tar, "bin/java", "/system/bin/sh")
        }

        try {
            installer().installArchiveForTest(
                archive,
                archive.length(),
                sha1(archive),
                sha256(archive)
            )
            throw AssertionError("An absolute symbolic link must be rejected")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("absolute", ignoreCase = true))
        }
        assertFalse(File(temporaryFolder.root, "runtime/jre21").exists())
    }

    private fun installer(logs: MutableList<String> = mutableListOf()) =
        JreInstaller(temporaryFolder.root, logs::add)

    private fun createJreArchive(): File = createArchive { tar ->
        addDirectory(tar, "./")
        addDirectory(tar, "bin")
        addFile(tar, "bin/java", "java executable".toByteArray(), executable = true)
        addDirectory(tar, "conf")
        addDirectory(tar, "legal/java.base")
        addFile(tar, "legal/java.base/ADDITIONAL_LICENSE_INFO", "license".toByteArray())
        addDirectory(tar, "legal/jdk.dynalink")
        addSymbolicLink(
            tar,
            "legal/jdk.dynalink/ADDITIONAL_LICENSE_INFO",
            "../java.base/ADDITIONAL_LICENSE_INFO"
        )
        addDirectory(tar, "lib")
        addDirectory(tar, "lib/server")
        addFile(tar, "lib/server/libjvm.so", "jvm binary fixture".toByteArray())
        addFile(tar, "lib/server/libjsig.so", "jsig".toByteArray())
        addFile(tar, "lib/modules", "modules".toByteArray())
        addFile(tar, "lib/modules-test.jar", "jar fixture".toByteArray())
        addFile(tar, "release", "JAVA_VERSION=\"21.0.1\"\nOS_ARCH=\"aarch64\"\n".toByteArray())
    }

    private fun createArchive(writeEntries: (TarArchiveOutputStream) -> Unit): File {
        val archive = temporaryFolder.newFile("jre-fixture.tar.xz")
        val xz = XZOutputStream(FileOutputStream(archive), LZMA2Options())
        TarArchiveOutputStream(xz).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            writeEntries(tar)
        }
        return archive
    }

    private fun addDirectory(tar: TarArchiveOutputStream, name: String) {
        val entry = TarArchiveEntry(if (name == "./") name else "$name/")
        entry.mode = 0x1ED
        tar.putArchiveEntry(entry)
        tar.closeArchiveEntry()
    }

    private fun addFile(
        tar: TarArchiveOutputStream,
        name: String,
        bytes: ByteArray,
        executable: Boolean = false
    ) {
        val entry = TarArchiveEntry(name)
        entry.size = bytes.size.toLong()
        entry.mode = if (executable) 0x1ED else 0x1A4
        tar.putArchiveEntry(entry)
        tar.write(bytes)
        tar.closeArchiveEntry()
    }

    private fun addSymbolicLink(tar: TarArchiveOutputStream, name: String, target: String) {
        val entry = TarArchiveEntry(name, TarConstants.LF_SYMLINK)
        entry.linkName = target
        entry.mode = 0x1FF
        tar.putArchiveEntry(entry)
        tar.closeArchiveEntry()
    }

    private fun sha1(file: File): String = digest("SHA-1", file)

    private fun sha256(file: File): String = digest("SHA-256", file)

    private fun digest(algorithm: String, file: File): String =
        MessageDigest.getInstance(algorithm).digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
}
