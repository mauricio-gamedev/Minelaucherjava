package dev.mauricio.mclauncher.mods

import dev.mauricio.mclauncher.instance.Loader
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

data class Mod(val id: String, val title: String, val description: String)

interface ModCatalog {
    /** Faz rede: chamar fora da thread principal. Lança IOException em falha. */
    fun search(query: String, gameVersion: String, loader: Loader): List<Mod>
}

class ModrinthCatalog : ModCatalog {
    override fun search(query: String, gameVersion: String, loader: Loader): List<Mod> {
        if (loader == Loader.VANILLA) return emptyList()
        val facets = JSONArray()
        listOf("project_type:mod", "versions:$gameVersion", "categories:${loader.name.lowercase()}")
            .forEach { facets.put(JSONArray().put(it)) }
        val url = "https://api.modrinth.com/v2/search?query=${enc(query)}&facets=${enc(facets.toString())}"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "mauricio-gamedev/Minelaucherjava")
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        try {
            if (conn.responseCode != 200) throw IOException("Modrinth respondeu ${conn.responseCode}")
            val hits = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONArray("hits")
            return (0 until hits.length()).map {
                val h = hits.getJSONObject(it)
                Mod(h.getString("project_id"), h.getString("title"), h.optString("description"))
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
