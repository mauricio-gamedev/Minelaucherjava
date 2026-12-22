package dev.mauricio.mclauncher.runtime

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

data class JreInstallProgress(
    val stage: String,
    val completedBytes: Long,
    val totalBytes: Long
)

data class JreInstallResult(
    val javaHome: File,
    val libJvmArchiveFile: File,
    val javaVersion: String,
    val jarFiles: List<File>,
    val jmodFiles: List<File>,
    val nativeLibraries: List<File>,
    val topLevelEntries: List<String>,
    val releaseContents: String,
    val archiveWasDownloaded: Boolean
)

class JreInstaller(
    private val filesDir: File,
    private val logger: (String) -> Unit = {}
) {
    private val runtimeDirectory = File(filesDir, "runtime")
    private val archiveFile = File(runtimeDirectory, ARCHIVE_NAME)
    private val partFile = File(runtimeDirectory, "$ARCHIVE_NAME.part")
    private val installedDirectory = File(runtimeDirectory, "jre21")
    private val stagingDirectory = File(runtimeDirectory, "jre21.staging")
    private val backupDirectory = File(runtimeDirectory, "jre21.previous")
    private val markerFile = File(runtimeDirectory, "jre21-installed.sha256")

    fun downloadAndInstall(
        onProgress: (JreInstallProgress) -> Unit = {}
    ): JreInstallResult {
        ensureRuntimeDirectory()

        if (isInstalledRuntimeValid()) {
            log("JRE 21 Android ARM64 já instalado em ${installedDirectory.absolutePath}.")
            return inspectInstalledRuntime(archiveWasDownloaded = false)
        }

        var downloaded = false
        if (!isVerifiedArchive(archiveFile)) {
            downloadArchive(onProgress)
            downloaded = true
        } else {
            log("Arquivo JRE 21 verificado já existe; reutilizando cache.")
        }

        return extractAndPromote(downloaded)
    }

    internal fun installArchiveForTest(
        sourceArchive: File,
        expectedSize: Long,
        expectedSha1: String,
        expectedSha256: String
    ): JreInstallResult {
        ensureRuntimeDirectory()
        deleteIfExists(partFile)
        sourceArchive.inputStream().buffered().use { input ->
            FileOutputStream(partFile).use { output ->
                input.copyTo(output)
                output.fd.sync()
            }
        }

        verifyArchive(partFile, expectedSize, expectedSha1, expectedSha256)
        promoteFileAtomically(partFile, archiveFile)
        return extractAndPromote(archiveWasDownloaded = true)
    }

    private fun ensureRuntimeDirectory() {
        val appRoot = filesDir.canonicalFile.toPath()
        if (!runtimeDirectory.exists() && !runtimeDirectory.mkdirs()) {
            throw IOException("Não foi possível criar a pasta privada de runtime: $runtimeDirectory")
        }
        val runtimePath = runtimeDirectory.canonicalFile.toPath()
        if (!runtimePath.startsWith(appRoot)) {
            throw IOException("A pasta de runtime saiu do armazenamento privado do aplicativo.")
        }
        if (runtimeDirectory.isSymbolicLink()) {
            throw IOException("A pasta de runtime não pode ser um link simbólico.")
        }
    }

    private fun isVerifiedArchive(file: File): Boolean {
        if (!file.isFile || file.isSymbolicLink()) return false
        return try {
            verifyArchive(file, EXPECTED_SIZE, EXPECTED_SHA1, EXPECTED_SHA256)
            true
        } catch (error: IOException) {
            log("Cache JRE inválido; será baixado novamente: ${error.message}")
            false
        }
    }

    private fun downloadArchive(onProgress: (JreInstallProgress) -> Unit) {
        deleteIfExists(partFile)
        val connection = URL(ARCHIVE_URL).openConnection() as? HttpsURLConnection
            ?: throw IOException("O download do JRE exige uma conexão HTTPS.")

        try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", "Minelaucherjava/0.1")
            connection.connect()

            if (!connection.url.protocol.equals("https", ignoreCase = true)) {
                throw IOException("O servidor redirecionou o JRE para uma URL não HTTPS.")
            }
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("Download do JRE falhou: HTTP $responseCode.")
            }

            val declaredLength = connection.contentLengthLong
            if (declaredLength >= 0 && declaredLength != EXPECTED_SIZE) {
                throw IOException(
                    "Tamanho HTTP do JRE inesperado: esperado $EXPECTED_SIZE, servidor informou $declaredLength."
                )
            }

            var totalRead = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalRead += count
                        if (totalRead > EXPECTED_SIZE) {
                            throw IOException("O arquivo JRE excedeu o tamanho esperado.")
                        }
                        output.write(buffer, 0, count)
                        onProgress(
                            JreInstallProgress(
                                stage = "Baixando JRE 21 Android ARM64",
                                completedBytes = totalRead,
                                totalBytes = EXPECTED_SIZE
                            )
                        )
                    }
                    output.fd.sync()
                }
            }

            verifyArchive(partFile, EXPECTED_SIZE, EXPECTED_SHA1, EXPECTED_SHA256)
            promoteFileAtomically(partFile, archiveFile)
            log("JRE 21 baixado, conferido por tamanho, SHA-1 e SHA-256.")
        } catch (error: Exception) {
            deleteIfExists(partFile)
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun verifyArchive(
        file: File,
        expectedSize: Long,
        expectedSha1: String,
        expectedSha256: String
    ) {
        if (!file.isFile || file.isSymbolicLink()) {
            throw IOException("Arquivo de runtime ausente ou inválido: $file")
        }
        if (file.length() != expectedSize) {
            throw IOException(
                "Tamanho do JRE incorreto: esperado $expectedSize bytes, recebido ${file.length()}."
            )
        }

        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha256 = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                sha1.update(buffer, 0, count)
                sha256.update(buffer, 0, count)
            }
        }

        val actualSha1 = sha1.digest().toHex()
        val actualSha256 = sha256.digest().toHex()
        if (!actualSha1.equals(expectedSha1, ignoreCase = true)) {
            throw IOException("SHA-1 do JRE não confere: esperado $expectedSha1, recebido $actualSha1.")
        }
        if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
            throw IOException("SHA-256 do JRE não confere: esperado $expectedSha256, recebido $actualSha256.")
        }
    }

    private fun extractAndPromote(archiveWasDownloaded: Boolean): JreInstallResult {
        if (!isVerifiedArchive(archiveFile)) {
            throw IOException("O arquivo JRE não passou na validação SHA-1/SHA-256.")
        }

        deleteTree(stagingDirectory)
        Files.createDirectories(stagingDirectory.toPath())

        try {
            extractTarXzSafely(archiveFile, stagingDirectory)
            val stagedJavaHome = findJavaHome(stagingDirectory)
            val stagedInfo = inspectJavaHome(stagedJavaHome)
            if (!stagedInfo.javaVersion.startsWith("21")) {
                throw IOException(
                    "Runtime extraído não é Java 21: release informa ${stagedInfo.javaVersion}."
                )
            }
            markRuntimeJarsReadOnly(stagedJavaHome)

            promoteDirectoryAtomically(stagingDirectory, installedDirectory)
            writeInstalledMarker()
            val installedInfo = inspectJavaHome(findJavaHome(installedDirectory))
            logLayout(installedInfo)
            return installedInfo.toInstallResult(archiveWasDownloaded)
        } catch (error: Exception) {
            deleteTree(stagingDirectory)
            throw error
        }
    }

    private fun extractTarXzSafely(archive: File, destination: File) {
        val root = destination.canonicalFile.toPath()
        val seen = HashMap<String, String>()
        val deferredSymlinks = ArrayList<DeferredSymlink>()
        val deferredHardlinks = ArrayList<DeferredHardlink>()
        var entryCount = 0
        var expandedBytes = 0L

        log("Extraindo TAR.XZ para ${destination.absolutePath}.")

        FileInputStream(archive).use { fileInput ->
            XZInputStream(BufferedInputStream(fileInput)).use { xzInput ->
                TarArchiveInputStream(xzInput).use { tarInput ->
                    while (true) {
                        val entry = tarInput.getNextTarEntry() ?: break
                        entryCount++
                        if (entryCount > MAX_TAR_ENTRIES) {
                            throw IOException("O JRE contém mais de $MAX_TAR_ENTRIES entradas TAR.")
                        }

                        val relative = safeArchivePath(entry.name)
                        if (relative.toString().isEmpty() || relative.toString() == ".") {
                            if (entry.isDirectory) continue
                            throw IOException("Entrada TAR de raiz não é diretório: ${entry.name}")
                        }

                        val target = root.resolve(relative).normalize()
                        requireInsideRoot(root, target, "Caminho TAR")
                        ensureNoSymlinkParents(root, target)

                        when {
                            entry.isDirectory -> {
                                val pathKey = relative.toString()
                                val previous = seen[pathKey]
                                if (previous != null && previous != "directory") {
                                    throw IOException("Entrada TAR duplicada com tipo conflitante: ${entry.name}")
                                }
                                seen[pathKey] = "directory"
                                Files.createDirectories(target)
                            }

                            entry.isSymbolicLink -> {
                                val pathKey = relative.toString()
                                if (seen.containsKey(pathKey)) {
                                    throw IOException("Caminho TAR duplicado: ${entry.name}")
                                }
                                seen[pathKey] = "symlink"
                                val linkName = entry.linkName
                                val resolvedTarget = resolveLinkTarget(root, target, linkName, hardLink = false)
                                deferredSymlinks += DeferredSymlink(target, linkName, resolvedTarget)
                            }

                            entry.isLink -> {
                                val pathKey = relative.toString()
                                if (seen.containsKey(pathKey)) {
                                    throw IOException("Caminho TAR duplicado: ${entry.name}")
                                }
                                seen[pathKey] = "hardlink"
                                val resolvedTarget = resolveLinkTarget(root, target, entry.linkName, hardLink = true)
                                deferredHardlinks += DeferredHardlink(target, resolvedTarget)
                            }

                            entry.isFile -> {
                                val pathKey = relative.toString()
                                if (seen.containsKey(pathKey)) {
                                    throw IOException("Caminho TAR duplicado: ${entry.name}")
                                }
                                seen[pathKey] = "file"
                                if (entry.size < 0L) {
                                    throw IOException("Tamanho de entrada TAR inválido: ${entry.name}")
                                }
                                expandedBytes += entry.size
                                if (expandedBytes > MAX_EXPANDED_BYTES) {
                                    throw IOException(
                                        "O JRE excede o limite de extração de $MAX_EXPANDED_BYTES bytes."
                                    )
                                }

                                target.parent?.let { Files.createDirectories(it) }
                                ensureNoSymlinkParents(root, target)
                                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                                    throw IOException("O TAR tentou sobrescrever uma entrada existente: ${entry.name}")
                                }

                                FileOutputStream(target.toFile()).use { output ->
                                    val lowerName = entry.name.lowercase(Locale.ROOT)
                                    if (lowerName.endsWith(".jar") || lowerName.endsWith(".jmod")) {
                                        if (!target.toFile().setReadOnly()) {
                                            throw IOException("Não foi possível marcar como somente leitura: ${entry.name}")
                                        }
                                    }
                                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                                    var written = 0L
                                    while (true) {
                                        val count = tarInput.read(buffer)
                                        if (count < 0) break
                                        written += count
                                        if (written > entry.size) {
                                            throw IOException("Entrada TAR maior que o tamanho declarado: ${entry.name}")
                                        }
                                        output.write(buffer, 0, count)
                                    }
                                    if (written != entry.size) {
                                        throw IOException(
                                            "Tamanho incorreto ao extrair ${entry.name}: esperado ${entry.size}, recebido $written."
                                        )
                                    }
                                    output.fd.sync()
                                }

                                if ((entry.mode and EXECUTABLE_MODE_MASK) != 0) {
                                    target.toFile().setExecutable(true, false)
                                }
                            }

                            else -> throw IOException(
                                "Tipo de entrada TAR não suportado: ${entry.name} (typeflag ${entry.linkFlag})."
                            )
                        }
                    }
                }
            }
        }

        createDeferredHardlinks(root, deferredHardlinks)
        createDeferredSymlinks(root, deferredSymlinks)
    }

    private fun createDeferredHardlinks(root: Path, links: List<DeferredHardlink>) {
        var pending = links.toList()
        while (pending.isNotEmpty()) {
            val unresolved = ArrayList<DeferredHardlink>()
            var progress = false

            for (link in pending) {
                requireInsideRoot(root, link.path, "Hardlink TAR")
                requireInsideRoot(root, link.target, "Destino hardlink TAR")
                ensureNoSymlinkParents(root, link.path)

                if (Files.isSymbolicLink(link.target)) {
                    throw IOException("Hardlink TAR não pode apontar para symlink: ${link.target}")
                }
                if (Files.isRegularFile(link.target)) {
                    link.path.parent?.let { Files.createDirectories(it) }
                    Files.createLink(link.path, link.target)
                    progress = true
                } else {
                    unresolved += link
                }
            }

            if (!progress) {
                val names = unresolved.map { it.path.toString() }
                throw IOException("Hardlinks TAR ausentes ou cíclicos: $names")
            }
            pending = unresolved
        }
    }

    private fun createDeferredSymlinks(root: Path, links: List<DeferredSymlink>) {
        for (link in links) {
            requireInsideRoot(root, link.path, "Symlink TAR")
            requireInsideRoot(root, link.resolvedTarget, "Destino symlink TAR")
            ensureNoSymlinkParents(root, link.path)
            link.path.parent?.let { Files.createDirectories(it) }
            if (Files.exists(link.path, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("O TAR tentou sobrescrever caminho com symlink: ${link.path}")
            }
            Files.createSymbolicLink(link.path, Paths.get(link.rawTarget))
        }

        for (link in links) {
            try {
                val resolved = link.path.toRealPath()
                requireInsideRoot(root, resolved, "Symlink TAR resolvido")
            } catch (error: Exception) {
                throw IOException("Symlink TAR quebrado, cíclico ou externo: ${link.path}", error)
            }
        }
    }

    private fun safeArchivePath(rawName: String): Path {
        if (rawName.isBlank() || rawName.contains('\u0000') || rawName.contains('\\')) {
            throw IOException("Caminho TAR inválido: $rawName")
        }
        if (rawName.startsWith("/")) {
            throw IOException("Caminho TAR absoluto rejeitado: $rawName")
        }
        val parts = rawName.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) {
            throw IOException("Path traversal rejeitado no TAR: $rawName")
        }
        if (parts.firstOrNull()?.contains(':') == true) {
            throw IOException("Caminho TAR com unidade de disco rejeitado: $rawName")
        }
        return if (parts.isEmpty()) Paths.get(".") else Paths.get(parts.joinToString("/"))
    }

    private fun resolveLinkTarget(root: Path, linkPath: Path, rawTarget: String, hardLink: Boolean): Path {
        if (rawTarget.isBlank() || rawTarget.contains('\u0000') || rawTarget.contains('\\')) {
            throw IOException("Destino de link TAR inválido: $rawTarget")
        }
        if (rawTarget.startsWith("/")) {
            throw IOException("Destino absoluto de link TAR rejeitado: $rawTarget")
        }
        if (rawTarget.substringBefore('/').contains(':')) {
            throw IOException("Destino de link TAR com unidade de disco rejeitado: $rawTarget")
        }

        val rawPath = Paths.get(rawTarget)
        val combined = if (hardLink) root.resolve(rawPath) else linkPath.parent.resolve(rawPath)
        val resolved = combined.normalize()
        requireInsideRoot(root, resolved, if (hardLink) "Hardlink TAR" else "Symlink TAR")
        return resolved
    }

    private fun ensureNoSymlinkParents(root: Path, target: Path) {
        requireInsideRoot(root, target, "Caminho de extração")
        val relative = root.relativize(target)
        var current = root
        for (index in 0 until (relative.nameCount - 1).coerceAtLeast(0)) {
            current = current.resolve(relative.getName(index))
            if (Files.isSymbolicLink(current)) {
                throw IOException("Extração tentaria atravessar symlink: $current")
            }
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(current)) {
                throw IOException("Componente pai do TAR não é diretório: $current")
            }
        }
    }

    private fun requireInsideRoot(root: Path, candidate: Path, description: String) {
        val normalizedRoot = root.toAbsolutePath().normalize()
        val normalizedCandidate = candidate.toAbsolutePath().normalize()
        if (normalizedCandidate != normalizedRoot && !normalizedCandidate.startsWith(normalizedRoot)) {
            throw IOException("$description escapou da raiz de extração: $candidate")
        }
    }

    private fun findJavaHome(root: File): File {
        val rootPath = root.canonicalFile.toPath()
        val candidates = ArrayList<Path>()
        Files.walk(rootPath).use { paths ->
            paths.forEach { path ->
                if (path.fileName?.toString() == "release" &&
                    Files.isRegularFile(path) &&
                    Files.isRegularFile(path.parent.resolve("bin/java")) &&
                    Files.isDirectory(path.parent.resolve("lib"))
                ) {
                    candidates += path.parent
                }
            }
        }
        if (candidates.size != 1) {
            throw IOException(
                "Esperava uma única java.home com release, bin/java e lib; encontrei ${candidates.size}: $candidates"
            )
        }
        return candidates.single().toFile().canonicalFile
    }

    private fun inspectJavaHome(javaHome: File): JreInstallResult {
        val releaseFile = File(javaHome, "release")
        val releaseContents = releaseFile.readText()
        val versionMatch = Regex("(?m)^JAVA_VERSION=\"([^\"]+)\"$").find(releaseContents)
            ?: throw IOException("O arquivo release não contém JAVA_VERSION.")
        val javaVersion = versionMatch.groupValues[1]
        val archMatch = Regex("(?m)^OS_ARCH=\"([^\"]+)\"$").find(releaseContents)
        if (archMatch != null && archMatch.groupValues[1] != "aarch64") {
            throw IOException("O runtime não é AArch64: OS_ARCH=${archMatch.groupValues[1]}.")
        }

        val libJvmMatches = findFilesNamed(javaHome, "libjvm.so")
        if (libJvmMatches.size != 1) {
            throw IOException("Esperava uma libjvm.so no JRE extraído; encontrei ${libJvmMatches.size}: $libJvmMatches")
        }
        val libJvm = libJvmMatches.single().canonicalFile
        val javaHomePath = javaHome.canonicalFile.toPath()
        if (!libJvm.toPath().startsWith(javaHomePath)) {
            throw IOException("O caminho de libjvm.so escapou de java.home: $libJvm")
        }

        val jars = findFilesWithExtension(javaHome, ".jar")
        val jmods = findFilesWithExtension(javaHome, ".jmod")
        val nativeLibraries = findFilesWithExtension(javaHome, ".so")
        val topLevel = javaHome.listFiles()?.map { it.name + if (it.isDirectory) "/" else "" }?.sorted()
            ?: emptyList()

        return JreInstallResult(
            javaHome = javaHome.canonicalFile,
            libJvmArchiveFile = libJvm,
            javaVersion = javaVersion,
            jarFiles = jars,
            jmodFiles = jmods,
            nativeLibraries = nativeLibraries,
            topLevelEntries = topLevel,
            releaseContents = releaseContents,
            archiveWasDownloaded = false
        )
    }

    private fun findFilesNamed(root: File, name: String): List<File> {
        val matches = ArrayList<File>()
        Files.walk(root.canonicalFile.toPath()).use { paths ->
            paths.forEach { path ->
                if (path.fileName?.toString() == name && Files.isRegularFile(path)) {
                    matches += path.toFile()
                }
            }
        }
        return matches
    }

    private fun findFilesWithExtension(root: File, extension: String): List<File> {
        val matches = ArrayList<File>()
        Files.walk(root.canonicalFile.toPath()).use { paths ->
            paths.forEach { path ->
                if (path.fileName?.toString()?.endsWith(extension, ignoreCase = true) == true &&
                    Files.isRegularFile(path)
                ) {
                    matches += path.toFile()
                }
            }
        }
        return matches.sortedBy { it.relativeTo(root).invariantSeparatorsPath }
    }

    private fun markRuntimeJarsReadOnly(javaHome: File) {
        (findFilesWithExtension(javaHome, ".jar") + findFilesWithExtension(javaHome, ".jmod"))
            .distinctBy { it.canonicalPath }
            .forEach { file ->
                if (!file.setReadOnly()) {
                    throw IOException("Não foi possível marcar arquivo de runtime como somente leitura: $file")
                }
            }
    }

    private fun isInstalledRuntimeValid(): Boolean {
        if (!installedDirectory.isDirectory || installedDirectory.isSymbolicLink()) return false
        if (!markerFile.isFile || markerFile.readText().trim() != EXPECTED_SHA256) return false
        return try {
            val info = inspectJavaHome(findJavaHome(installedDirectory))
            info.javaVersion.startsWith("21") && info.libJvmArchiveFile.isFile
        } catch (_: Exception) {
            false
        }
    }

    private fun inspectInstalledRuntime(archiveWasDownloaded: Boolean): JreInstallResult {
        val info = inspectJavaHome(findJavaHome(installedDirectory))
        logLayout(info)
        return info.copy(archiveWasDownloaded = archiveWasDownloaded)
    }

    private fun writeInstalledMarker() {
        val markerPart = File(runtimeDirectory, "jre21-installed.sha256.part")
        markerPart.writeText(EXPECTED_SHA256)
        promoteFileAtomically(markerPart, markerFile)
    }

    private fun promoteDirectoryAtomically(source: File, destination: File) {
        if (backupDirectory.exists()) deleteTree(backupDirectory)
        val hadPrevious = destination.exists()
        if (hadPrevious) {
            moveAtomically(destination, backupDirectory)
        }
        try {
            moveAtomically(source, destination)
            if (hadPrevious) deleteTree(backupDirectory)
        } catch (error: Exception) {
            if (hadPrevious && backupDirectory.exists() && !destination.exists()) {
                moveAtomically(backupDirectory, destination)
            }
            throw error
        }
    }

    private fun promoteFileAtomically(source: File, destination: File) {
        if (destination.exists() && !destination.delete()) {
            throw IOException("Não foi possível substituir o arquivo validado: $destination")
        }
        moveAtomically(source, destination)
    }

    private fun moveAtomically(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (error: AtomicMoveNotSupportedException) {
            throw IOException("Este armazenamento não oferece promoção atômica para $destination.", error)
        }
    }

    private fun deleteTree(file: File) {
        if (!file.exists() && !file.isSymbolicLink()) return
        if (file.isDirectory && !file.isSymbolicLink()) {
            file.listFiles()?.forEach(::deleteTree)
        }
        if (!file.delete() && file.exists()) {
            throw IOException("Não foi possível remover arquivo temporário: $file")
        }
    }

    private fun deleteIfExists(file: File) {
        if ((file.exists() || file.isSymbolicLink()) && !file.delete()) {
            throw IOException("Não foi possível remover arquivo temporário: $file")
        }
    }

    private fun logLayout(result: JreInstallResult) {
        log("JRE21_LAYOUT_BEGIN")
        log("java.home=${result.javaHome.absolutePath}")
        log("libjvm.so (JRE archive)=${result.libJvmArchiveFile.relativeTo(result.javaHome).invariantSeparatorsPath}")
        log("JAVA_VERSION=${result.javaVersion}")
        log("JAR count=${result.jarFiles.size}; JMOD count=${result.jmodFiles.size}; .so count=${result.nativeLibraries.size}")
        log("Top-level entries: ${result.topLevelEntries}")
        result.jarFiles.forEach { log("JAR: ${it.relativeTo(result.javaHome).invariantSeparatorsPath}") }
        result.jmodFiles.forEach { log("JMOD: ${it.relativeTo(result.javaHome).invariantSeparatorsPath}") }
        result.nativeLibraries.forEach { log("SO: ${it.relativeTo(result.javaHome).invariantSeparatorsPath}") }
        result.releaseContents.lineSequence().forEach { log("release: $it") }
        log("JRE21_LAYOUT_END")
    }

    private fun log(message: String) {
        logger(message)
    }

    private fun File.isSymbolicLink(): Boolean = Files.isSymbolicLink(toPath())

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    private data class DeferredSymlink(
        val path: Path,
        val rawTarget: String,
        val resolvedTarget: Path
    )

    private data class DeferredHardlink(
        val path: Path,
        val target: Path
    )

    companion object {
        const val ARCHIVE_URL =
            "https://github.com/AngelAuraMC/angelauramc-openjdk-build/releases/download/download_jre21/jre21-android-arm64.tar.xz"
        const val EXPECTED_SIZE = 28_675_516L
        const val EXPECTED_SHA1 = "524b8e71aa39dbceedfa4c24149886607aa19387"
        const val EXPECTED_SHA256 =
            "8d41ec401ee59f7722df60ed991f81ad146e130452804bfdd8a05d3436f7bbfe"

        private const val ARCHIVE_NAME = "jre21-android-arm64.tar.xz"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val COPY_BUFFER_SIZE = 64 * 1024
        private const val MAX_TAR_ENTRIES = 50_000
        private const val MAX_EXPANDED_BYTES = 512L * 1024L * 1024L
        private const val EXECUTABLE_MODE_MASK = 0x49
    }
}
