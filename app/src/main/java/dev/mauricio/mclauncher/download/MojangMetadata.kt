package dev.mauricio.mclauncher.download

import com.google.gson.annotations.SerializedName

internal data class MojangVersionManifest(
    val latest: LatestVersions? = null,
    val versions: List<MojangManifestEntry> = emptyList()
)

internal data class LatestVersions(
    val release: String? = null,
    val snapshot: String? = null
)

internal data class MojangManifestEntry(
    val id: String? = null,
    val type: String? = null,
    val url: String? = null,
    val sha1: String? = null,
    val releaseTime: String? = null
)

internal data class MojangVersionMetadata(
    val id: String? = null,
    val downloads: VersionDownloads? = null,
    val libraries: List<MinecraftLibrary> = emptyList(),
    val assetIndex: AssetIndexReference? = null,
    val javaVersion: JavaVersionReference? = null
)

internal data class VersionDownloads(
    val client: DownloadArtifact? = null
)

internal data class JavaVersionReference(
    val majorVersion: Int? = null,
    val component: String? = null
)

internal data class MinecraftLibrary(
    val name: String? = null,
    val url: String? = null,
    val downloads: LibraryDownloads? = null,
    val rules: List<LibraryRule>? = null
)

internal data class LibraryDownloads(
    val artifact: DownloadArtifact? = null,
    val classifiers: Map<String, DownloadArtifact>? = null
)

internal data class LibraryRule(
    val action: String? = null,
    val os: LibraryRuleOs? = null,
    val features: Map<String, Boolean>? = null
)

internal data class LibraryRuleOs(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null
)

internal data class DownloadArtifact(
    val url: String? = null,
    val sha1: String? = null,
    val size: Long? = null,
    val path: String? = null
)

internal data class AssetIndexReference(
    val id: String? = null,
    val url: String? = null,
    val sha1: String? = null,
    val size: Long? = null
)

internal data class MinecraftAssetIndex(
    val objects: Map<String, MinecraftAssetObject> = emptyMap(),
    val virtual: Boolean = false,
    @SerializedName("map_to_resources")
    val mapToResources: Boolean = false
)

internal data class MinecraftAssetObject(
    val hash: String? = null,
    val size: Long? = null
)

data class AvailableMinecraftVersion(
    val id: String,
    val type: String,
    val releaseTime: String?
)

data class MinecraftVersionCatalog(
    val latestRelease: String?,
    val latestSnapshot: String?,
    val versions: List<AvailableMinecraftVersion>
)

data class MinecraftInstallProgress(
    val completed: Int,
    val total: Int,
    val resource: String
)

data class MinecraftInstallationResult(
    val versionId: String,
    val versionJsonFile: java.io.File,
    val clientJarFile: java.io.File,
    val libraryFiles: List<java.io.File>,
    val assetIndexFile: java.io.File?,
    val assetCount: Int,
    val javaMajorVersion: Int?
)
