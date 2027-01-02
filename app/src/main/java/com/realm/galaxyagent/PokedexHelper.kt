package com.realm.galaxyagent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class PokedexEntry(
    val id: Int,
    val displayName: String,
    val typesLabel: String,
    val colorHex: Int,
    val bitmap: Bitmap
) {
    val badgeTitle: String
        get() = "#${id.toString().padStart(4, '0')} $displayName"
}

/**
 * Full 1,025-Pokémon Pokédex powered by PokéAPI + official high-res artwork sprites,
 * with local disk caching in cacheDir/pokedex/ and type-matched neon glass colors.
 */
object PokedexHelper {
    private const val TAG = "GalaxyPokedex"
    private const val API_BASE = "https://pokeapi.co/api/v2/pokemon/"
    private const val ART_BASE = "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/official-artwork/"

    private val TYPE_COLORS = mapOf(
        "electric" to "#FFD740",
        "fire" to "#FF7043",
        "water" to "#40C4FF",
        "grass" to "#69F0AE",
        "psychic" to "#FF80AB",
        "ghost" to "#B388FF",
        "poison" to "#CE93D8",
        "dragon" to "#7C4DFF",
        "ice" to "#84FFFF",
        "fairy" to "#F48FB1",
        "dark" to "#90A4AE",
        "steel" to "#B0BEC5",
        "fighting" to "#FF8A65",
        "ground" to "#FFCC80",
        "rock" to "#BCAAA4",
        "bug" to "#C5E1A5",
        "flying" to "#81D4FA",
        "normal" to "#E2E8F0"
    )

    /** Quick list of popular Pokémon names so direct "draw pikachu" works even without typing "pokemon". */
    val POPULAR_POKEMON = setOf(
        "pikachu", "raichu", "pichu", "charizard", "charmander", "charmeleon",
        "bulbasaur", "ivysaur", "venusaur", "squirtle", "wartortle", "blastoise",
        "eevee", "vaporeon", "jolteon", "flareon", "espeon", "umbreon", "leafeon", "glaceon", "sylveon",
        "mewtwo", "mew", "lugia", "ho-oh", "rayquaza", "kyogre", "groudon", "jirachi", "deoxys",
        "gengar", "haunter", "gastly", "snorlax", "munchlax", "dragonite", "gyarados", "lapras",
        "arcanine", "alakazam", "machamp", "golem", "ninetales", "jigglypuff", "psyduck", "meowth",
        "lucario", "riolu", "garchomp", "greninja", "froakie", "cinderace", "scorbunny", "decidueye",
        "mimikyu", "dragapult", "corviknight", "gardevoir", "gallade", "metagross", "salamence", "tyranitar",
        "zoroark", "zorua", "arceus", "dialga", "palkia", "giratina", "darkrai", "reshiram", "zekrom",
        "kyurem", "xerneas", "yveltal", "zygarde", "solgaleo", "lunala", "necrozma", "eternatus",
        "zacian", "zamazenta", "koraidon", "miraidon", "sprigatito", "fuecoco", "quaxly", "tinkaton",
        "ceruledge", "armarouge", "mudkip", "swampert", "torchic", "blaziken", "treecko", "sceptile",
        "chikorita", "cyndaquil", "typhlosion", "totodile", "scizor", "ampharos", "togepi", "wobbuffet",
        "ditto", "magikarp", "onix", "steelix", "absol", "flygon", "milotic", "chandelure", "hydreigon",
        "volcarona", "infernape", "empoleon", "torterra", "baxcalibur", "annihilape", "flutter-mane",
        "garchomp", "aegislash", "talonflame", "goodra", "noivern", "rowlet", "litten", "popplio",
        "lycanroc", "incineroar", "rillaboom", "inteleon", "meowscarada", "skeledirge", "quaquaval",
        "pokeball", "poke ball"
    )

    private const val ALL_NAMES_URL = "https://pokeapi.co/api/v2/pokemon?limit=1025"
    @Volatile
    private var allPokemonNames: Set<String> = emptySet()

    fun looksLikePokemonRequest(raw: String): Boolean {
        val k = raw.lowercase(Locale.US).trim()
        if (k.contains("pokemon") || k.contains("pokémon") || k.contains("pokedex") || k.contains("pokédex")) return true
        if (Regex("""(?i)^#?\d{1,4}$""").matches(k)) return false
        val slug = extractPokemonSlug(raw)
        if (slug.isNotEmpty() && allPokemonNames.contains(slug)) return true
        return POPULAR_POKEMON.any { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(k) }
    }

    /** Loads & caches the complete list of all 1,025 Pokémon names (Gen 1–9) once. */
    suspend fun ensureAllNamesLoaded(context: Context): Set<String> = withContext(Dispatchers.IO) {
        if (allPokemonNames.size >= 900) return@withContext allPokemonNames
        val dir = File(context.cacheDir, "pokedex").apply { mkdirs() }
        val file = File(dir, "all_names.json")
        if (file.exists()) {
            val loaded = runCatching {
                val arr = JSONObject(file.readText()).optJSONArray("results")
                val set = mutableSetOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val n = arr.optJSONObject(i)?.optString("name", "")?.lowercase(Locale.US).orEmpty()
                        if (n.isNotEmpty()) set.add(n)
                    }
                }
                set
            }.getOrDefault(emptySet())
            if (loaded.size >= 900) {
                allPokemonNames = loaded
                return@withContext loaded
            }
        }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(ALL_NAMES_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 10000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android")
            }
            if (conn.responseCode in 200..299) {
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(raw).optJSONArray("results")
                val set = mutableSetOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val n = arr.optJSONObject(i)?.optString("name", "")?.lowercase(Locale.US).orEmpty()
                        if (n.isNotEmpty()) set.add(n)
                    }
                }
                if (set.isNotEmpty()) {
                    file.writeText(raw)
                    allPokemonNames = set
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cache full 1,025 Pokédex index: ${e.message}")
        } finally {
            conn?.disconnect()
        }
        allPokemonNames
    }

    /** Returns true if the query matches ANY of the 1,025 Pokémon (Gen 1–9). */
    suspend fun isKnownPokemon(context: Context, raw: String): Boolean {
        if (looksLikePokemonRequest(raw)) return true
        val slug = extractPokemonSlug(raw)
        if (slug.length < 3) return false
        val names = ensureAllNamesLoaded(context)
        return names.contains(slug)
    }

    fun extractPokemonSlug(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("""(?i)\b(?:draw|sketch|show|paint|picture of|image of|pic of|pokemon|pokémon|pokedex|pokédex|a|an|the|me|on|screen|please)\b"""), " ")
            .replace(Regex("""[#]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .lowercase(Locale.US)
        return cleaned.replace(' ', '-').replace(".", "").replace("'", "")
    }

    /** Fetches any of the 1,025 Pokémon (with local PNG + JSON caching). Returns null if not found/offline. */
    suspend fun fetchPokemon(context: Context, rawQuery: String): PokedexEntry? = withContext(Dispatchers.IO) {
        val slug = extractPokemonSlug(rawQuery)
        if (slug.isEmpty() || slug == "pokeball" || slug == "poke-ball") return@withContext null

        val dir = File(context.cacheDir, "pokedex").apply { mkdirs() }
        val metaFile = File(dir, "$slug.json")
        val imgFile = File(dir, "$slug.png")

        // Serve instantly from disk cache if present.
        if (metaFile.exists() && imgFile.exists()) {
            val cached = runCatching {
                val obj = JSONObject(metaFile.readText())
                val bmp = BitmapFactory.decodeFile(imgFile.absolutePath) ?: return@runCatching null
                buildEntry(obj, bmp)
            }.getOrNull()
            if (cached != null) return@withContext cached
        }

        // Fetch PokéAPI metadata JSON.
        var metaConn: HttpURLConnection? = null
        val jsonText = try {
            metaConn = (URL("$API_BASE$slug").openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android")
            }
            if (metaConn.responseCode !in 200..299) {
                Log.w(TAG, "PokéAPI HTTP ${metaConn.responseCode} for '$slug'")
                return@withContext null
            }
            metaConn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "PokéAPI error for '$slug': ${e.message}")
            return@withContext null
        } finally {
            metaConn?.disconnect()
        }

        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return@withContext null
        val id = obj.optInt("id", 0)
        if (id <= 0) return@withContext null

        val artworkUrl = obj.optJSONObject("sprites")
            ?.optJSONObject("other")
            ?.optJSONObject("official-artwork")
            ?.optString("front_default", "")
            ?.takeIf { it.startsWith("http") }
            ?: "$ART_BASE$id.png"

        // Download high-res official artwork PNG.
        var imgConn: HttpURLConnection? = null
        val bytes = try {
            imgConn = (URL(artworkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 12000
                setRequestProperty("User-Agent", "GalaxyAgent-Android")
            }
            if (imgConn.responseCode !in 200..299) return@withContext null
            imgConn.inputStream.use { it.readBytes() }
        } catch (e: Exception) {
            Log.w(TAG, "Artwork download error for '$slug': ${e.message}")
            return@withContext null
        } finally {
            imgConn?.disconnect()
        }

        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
        runCatching {
            val compactMeta = JSONObject()
                .put("id", id)
                .put("name", obj.optString("name", slug))
                .put("types", obj.optJSONArray("types"))
            metaFile.writeText(compactMeta.toString())
            imgFile.writeBytes(bytes)
        }
        buildEntry(obj, bmp)
    }

    private fun buildEntry(obj: JSONObject, bmp: Bitmap): PokedexEntry {
        val id = obj.optInt("id", 0)
        val rawName = obj.optString("name", "Pokemon")
        val displayName = rawName.split('-')
            .joinToString(" ") { part -> part.replaceFirstChar { c -> c.uppercase(Locale.US) } }
        val typesArr = obj.optJSONArray("types")
        val typeNames = mutableListOf<String>()
        if (typesArr != null) {
            for (i in 0 until typesArr.length()) {
                val t = typesArr.optJSONObject(i)?.optJSONObject("type")?.optString("name", "")?.lowercase(Locale.US)
                if (!t.isNullOrBlank()) typeNames.add(t)
            }
        }
        val primaryType = typeNames.firstOrNull() ?: "normal"
        val colorHex = Color.parseColor(TYPE_COLORS[primaryType] ?: "#80D8FF")
        val typesLabel = typeNames.joinToString(" / ") { it.replaceFirstChar { c -> c.uppercase(Locale.US) } }
            .ifBlank { "Pokémon" }
        return PokedexEntry(id = id, displayName = displayName, typesLabel = typesLabel, colorHex = colorHex, bitmap = bmp)
    }
}
