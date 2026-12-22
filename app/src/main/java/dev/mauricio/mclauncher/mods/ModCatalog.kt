package dev.mauricio.mclauncher.mods

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject

data class Mod(val id: String, val title: String, val description: String)

interface ModCatalog {
    /** Faz rede: chamar fora da thread principal. */
    fun search(query: String, gameVersion: String, loader: String): List<Mod>
}

class ModrinthCatalog : ModCatalog {
    override fun search(query: String, gameVersion: String, loader: String): List<Mod> {
        val facets = """[["project_type:mod"],["versions:$gameVersion"],["categories:$loader"]]"""
        val url = "https://api.modrinth.com/v2/search?query=${enc(query)}&facets=${enc(facets)}"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "mauricio-gamedev/Minelaucherjava")
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        try {
            val hits = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONArray("hits")
            return (0 until hits.length()).map {
                val h = hits.getJSONObject(it)
                Mod(h.getString("project_id"), h.getString("title"), h.getString("description"))
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
