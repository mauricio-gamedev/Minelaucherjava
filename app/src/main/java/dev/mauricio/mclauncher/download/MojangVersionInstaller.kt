package dev.mauricio.mclauncher.download

import com.google.gson.Gson
import com.google.gson.JsonParseException
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

/**
 * Downloads Mojang version metadata and all ordinary client dependencies.
 *
 * The caller must execute install() away from Android's main thread. LaunchPipeline already
 * documents that requirement; this class deliberately performs blocking I/O.
 */
class MojangVersionInstaller(
    private val openResource: (URL) -> InputStream = ::openHttpResource
) {
    private val gson = Gson()

    fun listVersions(): MinecraftVersionCatalog {
        val manifest = fetchManifest()
        val versions = manifest.versions.map { entry ->
            AvailableMinecraftVersion(
                id = required(entry.id, "ID de versão no manifesto"),
                type = required(entry.type, "tipo da versão"),
                releaseTime = entry.releaseTime
            )
        }
        return MinecraftVersionCatalog(
            latestRelease = manifest.latest?.release,
            latestSnapshot = manifest.latest?.snapshot,
            versions = versions
        )
    }

    fun install(
        versionId: String,
        gameDirectory: File,
        onProgress: (MinecraftInstallProgress) -> Unit = {}
    ): MinecraftInstallationResult {
        require(VERSION_ID.matches(versionId)) { "ID de versão inválido: $versionId" }
        ensureDirectory(gameDirectory)

        val manifest = fetchManifest()
        val entry = manifest.versions.firstOrNull { it.id == versionId }
            ?: throw IOException("Versão $versionId não encontrada no manifesto da Mojang.")

        val versionSha1 = requiredSha1(entry.sha1, "JSON da versão $versionId")
        val versionUrl = httpsUrl(required(entry.url, "URL do JSON da versão $versionId"))
        val versionDirectory = resolveWithin(gameDirectory, "versions/$versionId")
        ensureDirectory(versionDirectory)
        val versionJsonFile = downloadVerified(
            versionUrl,
            versionSha1,
            null,
            resolveWithin(gameDirectory, "versions/$versionId/$versionId.json")
        )

        val metadata = parseJson(
            versionJsonFile.readText(Charsets.UTF_8),
            MojangVersionMetadata::class.java,
            "JSON da versão $versionId"
        )
        if (metadata.id != versionId) {
            throw IOException("O JSON recebido identifica a versão '" + metadata.id + "', não '" + versionId + "'.")
        }

        val client = metadata.downloads?.client
            ?: throw IOException("O JSON de $versionId não contém downloads.client.")
        val clientSpec = artifactSpec(
            client,
            "client.jar da versão $versionId",
            resolveWithin(gameDirectory, "versions/$versionId/$versionId.jar")
        )

        val librarySpecs = librarySpecs(metadata.libraries, gameDirectory)
        val assetReference = metadata.assetIndex
        val assetIndexId = assetReference?.let { required(it.id, "ID do índice de assets") }
        if (assetIndexId != null) {
            require(VERSION_ID.matches(assetIndexId)) { "ID do índice de assets inválido: $assetIndexId" }
        }
        val assetIndexFile = if (assetReference == null) {
            null
        } else {
            val indexUrl = httpsUrl(required(assetReference.url, "URL do índice de assets"))
            downloadVerified(
                indexUrl,
                requiredSha1(assetReference.sha1, "índice de assets $assetIndexId"),
                assetReference.size,
                resolveWithin(gameDirectory, "assets/indexes/$assetIndexId.json")
            )
        }

        val assetIndex = assetIndexFile?.let {
            parseJson(
                it.readText(Charsets.UTF_8),
                MinecraftAssetIndex::class.java,
                "índice de assets de $versionId"
            )
        }
        val assetSpecs = assetSpecs(assetIndex, gameDirectory)

        val total = 1 + 1 + librarySpecs.size + (if (assetIndexFile != null) 1 else 0) + assetSpecs.size
        var completed = 1
        onProgress(MinecraftInstallProgress(completed, total, "$versionId.json"))

        downloadVerified(clientSpec.url, clientSpec.sha1, clientSpec.size, clientSpec.file)
        completed++
        onProgress(MinecraftInstallProgress(completed, total, "$versionId.jar"))

        val libraryFiles = ArrayList<File>(librarySpecs.size)
        for (spec in librarySpecs) {
            downloadVerified(spec.url, spec.sha1, spec.size, spec.file)
            libraryFiles += spec.file
            completed++
            onProgress(MinecraftInstallProgress(completed, total, spec.file.name))
        }

        if (assetIndexFile != null) {
            completed++
            onProgress(MinecraftInstallProgress(completed, total, assetIndexFile.name))
        }

        for (spec in assetSpecs) {
            downloadVerified(spec.url, spec.sha1, spec.size, spec.file)
            completed++
            onProgress(MinecraftInstallProgress(completed, total, spec.file.name))
        }

        if (assetIndex != null && assetIndexId != null) {
            materializeLegacyAssets(assetIndex, assetIndexId, gameDirectory)
        }

        return MinecraftInstallationResult(
            versionId = versionId,
            versionJsonFile = versionJsonFile,
            clientJarFile = clientSpec.file,
            libraryFiles = libraryFiles,
            assetIndexFile = assetIndexFile,
            assetCount = assetSpecs.size,
            javaMajorVersion = metadata.javaVersion?.majorVersion
        )
    }

    private fun fetchManifest(): MojangVersionManifest {
        val url = httpsUrl(MANIFEST_URL)
        val json = openResource(url).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val manifest = parseJson(json, MojangVersionManifest::class.java, "manifesto de versões da Mojang")
        if (manifest.versions.isEmpty()) {
            throw IOException("O manifesto da Mojang não contém versões.")
        }
        return manifest
    }

    private fun librarySpecs(
        libraries: List<MinecraftLibrary>,
        gameDirectory: File
    ): List<DownloadSpec> {
        val byPath = linkedMapOf<String, DownloadSpec>()

        for (library in libraries) {
            if (!isLibraryAllowed(library.rules)) continue

            val name = required(library.name, "nome de biblioteca")
            val artifact = library.downloads?.artifact
            if (artifact == null) {
                // Classifier-only entries are native payloads. Android-compatible natives are
                // selected and installed with the native bridge/rendering integration stage.
                if (!library.downloads?.classifiers.isNullOrEmpty()) continue
                throw IOException("A biblioteca $name não fornece downloads.artifact com SHA-1.")
            }

            val path = artifact.path ?: mavenPath(name)
                ?: throw IOException("A biblioteca $name não informa um caminho de arquivo válido.")
            val file = resolveWithin(gameDirectory, "libraries/$path")
            val url = artifact.url?.let(::httpsUrl) ?: run {
                val base = httpsUrl(library.url ?: DEFAULT_LIBRARY_BASE)
                httpsUrl(base.toExternalForm().trimEnd('/') + "/" + path)
            }
            val spec = artifactSpec(artifact, "biblioteca $name", file, url)
            val key = file.canonicalPath
            val previous = byPath[key]
            if (previous != null && previous.sha1 != spec.sha1) {
                throw IOException("Duas bibliotecas apontam para o mesmo arquivo com SHA-1 diferentes: $path")
            }
            byPath[key] = spec
        }

        return byPath.values.toList()
    }

    private fun assetSpecs(
        index: MinecraftAssetIndex?,
        gameDirectory: File
    ): List<DownloadSpec> {
        if (index == null) return emptyList()

        val byHash = linkedMapOf<String, Long?>()
        for ((assetName, asset) in index.objects) {
            val hash = requiredSha1(asset.hash, "asset '$assetName'").lowercase(Locale.ROOT)
            val previous = byHash[hash]
            if (previous != null && asset.size != null && previous != asset.size) {
                throw IOException("O índice informa tamanhos diferentes para o mesmo asset $hash.")
            }
            byHash[hash] = asset.size ?: previous
        }

        return byHash.map { (hash, size) ->
            if (size != null && size < 0L) {
                throw IOException("Tamanho inválido para o asset $hash.")
            }
            DownloadSpec(
                url = httpsUrl(ASSET_BASE + hash.take(2) + "/" + hash),
                sha1 = hash,
                size = size,
                file = resolveWithin(gameDirectory, "assets/objects/" + hash.take(2) + "/" + hash)
            )
        }
    }

    private fun materializeLegacyAssets(
        index: MinecraftAssetIndex,
        indexId: String,
        gameDirectory: File
    ) {
        if (!index.virtual && !index.mapToResources) return

        for ((assetName, asset) in index.objects) {
            val hash = requiredSha1(asset.hash, "asset '$assetName'").lowercase(Locale.ROOT)
            val source = resolveWithin(gameDirectory, "assets/objects/" + hash.take(2) + "/" + hash)
            if (!source.isFile) throw IOException("Asset validado não foi encontrado: $hash")

            if (index.virtual) {
                val target = resolveWithin(gameDirectory, "assets/virtual/$indexId/$assetName")
                copyIfDifferent(source, target)
            }
            if (index.mapToResources) {
                val target = resolveWithin(gameDirectory, "resources/$assetName")
                copyIfDifferent(source, target)
            }
        }
    }

    private fun copyIfDifferent(source: File, target: File) {
        if (target.isFile && target.length() == source.length() &&
            calculateSha1(target) == calculateSha1(source)
        ) {
            return
        }
        target.parentFile?.let(::ensureDirectory)
        Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun isLibraryAllowed(rules: List<LibraryRule>?): Boolean {
        if (rules.isNullOrEmpty()) return true

        var allowed = false
        for (rule in rules) {
            if (!ruleMatches(rule)) continue
            when (rule.action) {
                "allow" -> allowed = true
                "disallow" -> allowed = false
                else -> throw IOException("A regra de biblioteca contém uma ação inválida: " + rule.action + ".")
            }
        }
        return allowed
    }

    private fun ruleMatches(rule: LibraryRule): Boolean {
        if (rule.features?.values?.any { it } == true) return false

        val os = rule.os ?: return true
        if (os.name != null && !os.name.equals(TARGET_OS, ignoreCase = true)) return false
        if (os.arch != null) {
            val matches = listOf(TARGET_ARCH, "arm64").any { candidate ->
                try {
                    Regex(os.arch).matches(candidate)
                } catch (_: IllegalArgumentException) {
                    false
                }
            }
            if (!matches) return false
        }
        return true
    }

    private fun artifactSpec(
        artifact: DownloadArtifact,
        description: String,
        file: File,
        fallbackUrl: URL? = null
    ): DownloadSpec {
        val url = artifact.url?.let(::httpsUrl) ?: fallbackUrl
            ?: throw IOException("$description não informa uma URL HTTPS.")
        val sha1 = requiredSha1(artifact.sha1, description)
        if (artifact.size != null && artifact.size < 0L) {
            throw IOException("$description informa um tamanho inválido.")
        }
        return DownloadSpec(url, sha1, artifact.size, file)
    }

    private fun downloadVerified(
        url: URL,
        expectedSha1: String,
        expectedSize: Long?,
        target: File
    ): File {
        val sha1 = requiredSha1(expectedSha1, target.name)
        target.parentFile?.let(::ensureDirectory)

        if (target.isFile && (expectedSize == null || target.length() == expectedSize) &&
            calculateSha1(target) == sha1
        ) {
            return target
        }

        if (target.exists() && !target.delete()) {
            throw IOException("Não foi possível remover o arquivo inválido: $target")
        }

        val part = File(target.parentFile, target.name + ".part")
        if (part.exists() && !part.delete()) {
            throw IOException("Não foi possível remover o download temporário: $part")
        }

        try {
            val digest = MessageDigest.getInstance("SHA-1")
            openResource(url).use { input ->
                BufferedInputStream(input).use { bufferedInput ->
                    BufferedOutputStream(FileOutputStream(part)).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            val count = bufferedInput.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                        }
                    }
                }
            }

            if (expectedSize != null && part.length() != expectedSize) {
                throw IOException("Tamanho incorreto ao baixar $target: esperado $expectedSize, recebido " + part.length() + ".")
            }

            val actualSha1 = digest.digest().toHex()
            if (!actualSha1.equals(sha1, ignoreCase = true)) {
                throw IOException("SHA-1 incorreto ao baixar $target: esperado $sha1, recebido $actualSha1.")
            }

            promotePartFile(part, target)
            return target
        } catch (error: Exception) {
            part.delete()
            throw error
        }
    }

    private fun promotePartFile(part: File, target: File) {
        try {
            Files.move(
                part.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun <T : Any> parseJson(json: String, type: Class<T>, description: String): T {
        try {
            return gson.fromJson(json, type)
                ?: throw IOException("Resposta vazia ao ler $description.")
        } catch (error: JsonParseException) {
            throw IOException("JSON inválido em " + description + ": " + error.message, error)
        }
    }

    private fun calculateSha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun resolveWithin(root: File, relativePath: String): File {
        require(relativePath.isNotBlank()) { "O caminho de download está vazio." }
        val canonicalRoot = root.canonicalFile
        val candidate = File(canonicalRoot, relativePath.replace('/', File.separatorChar)).canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator
        require(candidate.path.startsWith(rootPrefix)) {
            "O caminho de download sai da pasta do Minecraft: $relativePath"
        }
        return candidate
    }

    private fun ensureDirectory(directory: File) {
        if (directory.exists()) {
            if (!directory.isDirectory) throw IOException("O caminho não é uma pasta: $directory")
        } else if (!directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Não foi possível criar a pasta: $directory")
        }
    }

    private fun httpsUrl(raw: String): URL {
        val url = try {
            URL(raw)
        } catch (error: Exception) {
            throw IOException("URL inválida nos metadados da Mojang: $raw", error)
        }
        if (!url.protocol.equals("https", ignoreCase = true) || url.host.isBlank() || url.userInfo != null) {
            throw IOException("A URL precisa usar HTTPS e não pode conter credenciais: $raw")
        }
        return url
    }

    private fun required(value: String?, description: String): String =
        value?.takeIf { it.isNotBlank() }
            ?: throw IOException("O manifesto/metadado não informa $description.")

    private fun requiredSha1(value: String?, description: String): String {
        val hash = required(value, "SHA-1 de $description")
        if (!SHA1.matches(hash)) throw IOException("SHA-1 inválido para $description.")
        return hash.lowercase(Locale.ROOT)
    }

    private fun mavenPath(coordinate: String): String? {
        val extensionSplit = coordinate.split('@', limit = 2)
        val parts = extensionSplit[0].split(':')
        if (parts.size < 3 || parts.any { it.isBlank() }) return null

        val group = parts[0].replace('.', '/')
        val artifact = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3)?.let { "-$it" } ?: ""
        val extension = extensionSplit.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "jar"
        val filename = "$artifact-$version$classifier.$extension"
        return "$group/$artifact/$version/$filename"
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }

    private data class DownloadSpec(
        val url: URL,
        val sha1: String,
        val size: Long?,
        val file: File
    )

    companion object {
        const val MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

        private const val DEFAULT_LIBRARY_BASE = "https://libraries.minecraft.net/"
        private const val ASSET_BASE = "https://resources.download.minecraft.net/"
        private const val TARGET_OS = "linux"
        private const val TARGET_ARCH = "aarch64"
        private val VERSION_ID = Regex("[A-Za-z0-9._-]+")
        private val SHA1 = Regex("[a-fA-F0-9]{40}")

        private fun openHttpResource(url: URL): InputStream {
            val connection = url.openConnection() as? HttpURLConnection
                ?: throw IOException("Conexão HTTP inválida para " + url.host + ".")
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("User-Agent", "Minelaucherjava/0.1")

            try {
                val status = connection.responseCode
                if (status !in 200..299) {
                    throw IOException("HTTP $status ao baixar de " + url.host + ".")
                }
                if (!connection.url.protocol.equals("https", ignoreCase = true)) {
                    throw IOException("O servidor redirecionou para uma conexão que não usa HTTPS.")
                }

                val input = connection.inputStream
                return object : FilterInputStream(input) {
                    override fun close() {
                        try {
                            super.close()
                        } finally {
                            connection.disconnect()
                        }
                    }
                }
            } catch (error: Exception) {
                connection.disconnect()
                throw error
            }
        }
    }
}
