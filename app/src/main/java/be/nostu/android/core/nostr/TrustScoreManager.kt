package be.nostu.android.core.nostr

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import be.nostu.android.data.local.TrustScoreDao
import be.nostu.android.util.ignoringErrors
import be.nostu.android.data.local.TrustScoreEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

data class TrustScoreDetail(
    val score: Double,
    val distanceWeight: Double? = null,
    val socialDistance: Double? = null,
    val normalizedDistance: Double? = null,
    val computedAtSeconds: Long? = null,
    val validators: Map<String, Double> = emptyMap(),
) {
    val percentage: Int get() = (score * 100.0).toInt().coerceIn(0, 100)

    /** Global NosTube User Level score: average of the available video indicators (matches contextvm.ts). */
    val globalScore: Double?
        get() {
            val videoScores = validators.entries.mapNotNull { (key, value) ->
                val indicator = key.substringAfter(':', key)
                if (indicator in VIDEO_INDICATORS) value else null
            }
            return if (videoScores.isEmpty()) null else videoScores.average()
        }

    val reportPenalty: Double?
        get() = validators.entries.firstOrNull { it.key.endsWith(":report_penalty") }?.value

    companion object {
        private val VIDEO_INDICATORS = setOf(
            "video_creator_activity",
            "video_viewer_engagement",
            "video_creator_comments",
        )
    }
}

/**
 * Trust Score Engine with two-tier caching (mirroring nostu.be's `trust-score-db.ts` + `trust-scores.json`):
 * 1. Bundled baseline snapshot (`assets/trust-scores.json` — 2,888+ video creators with full validator breakdown)
 * 2. Persistent Room SQLite cache (`trust_scores` table, 7d TTL, updated from search.nostu.be & relatr)
 */
class TrustScoreManager(
    private val context: Context,
    private val trustScoreDao: TrustScoreDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val scoreMap = ConcurrentHashMap<String, Double>()
    private val detailMap = ConcurrentHashMap<String, TrustScoreDetail>()
    private val _scores = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val _details = MutableStateFlow<Map<String, TrustScoreDetail>>(emptyMap())
    private val _isLoaded = MutableStateFlow(false)

    /** Map of pubkey -> trust percentage (0..100). */
    val scores: StateFlow<Map<String, Int>> = _scores.asStateFlow()

    /** Map of pubkey -> full TrustScoreDetail (validators, social distance, user level). */
    val details: StateFlow<Map<String, TrustScoreDetail>> = _details.asStateFlow()

    /** True once the bundled trust snapshot + Room cache have finished initial loading. */
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    init {
        scope.launch {
            loadBundledSnapshot()
            loadRoomCache()
            publishSnapshot()
            _isLoaded.value = true
        }
    }

    fun getScorePercent(pubkey: String): Int? =
        scoreMap[pubkey]?.let { (it * 100.0).toInt().coerceIn(0, 100) }

    fun getDetail(pubkey: String): TrustScoreDetail? = detailMap[pubkey]

    fun updateScores(newScores: Map<String, Double>) {
        if (newScores.isEmpty()) return
        val now = System.currentTimeMillis()
        val entities = mutableListOf<TrustScoreEntity>()
        newScores.forEach { (pk, raw) ->
            val normalized = if (raw > 1.0) (raw / 100.0).coerceIn(0.0, 1.0) else raw.coerceIn(0.0, 1.0)
            scoreMap[pk] = normalized
            val existing = detailMap[pk]
            detailMap[pk] = existing?.copy(score = normalized) ?: TrustScoreDetail(score = normalized, computedAtSeconds = now / 1000L)
            entities.add(TrustScoreEntity(pubkey = pk, score = normalized, updatedAt = now))
        }
        publishSnapshot()
        scope.launch {
            ignoringErrors { trustScoreDao.upsertAll(entities) }
        }
    }

    /**
     * Streams `assets/trust-scores.json` token-by-token using [JsonReader] so startup never
     * allocates a huge String or JsonElement AST in Large Object Space (eliminating ~80MB GC spikes).
     */
    private fun loadBundledSnapshot() {
        ignoringErrors {
            context.assets.open("trust-scores.json").use { stream ->
                JsonReader(BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 16 * 1024)).use { reader ->
                    val validatorKeys = mutableListOf<String>()
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "validatorKeys" -> {
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    if (reader.peek() == JsonToken.STRING) validatorKeys.add(reader.nextString())
                                    else reader.skipValue()
                                }
                                reader.endArray()
                            }
                            "scores" -> {
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    val pubkey = reader.nextName()
                                    if (reader.peek() != JsonToken.BEGIN_ARRAY) {
                                        reader.skipValue()
                                        continue
                                    }
                                    reader.beginArray()
                                    val scoreVal = readNullableDouble(reader)?.coerceIn(0.0, 1.0)
                                    val distanceWeight = readNullableDouble(reader)
                                    val socialDistance = readNullableDouble(reader)
                                    val normalizedDistance = readNullableDouble(reader)
                                    val computedAt = readNullableLong(reader)
                                    var validators: Map<String, Double> = emptyMap()
                                    if (reader.hasNext() && reader.peek() == JsonToken.BEGIN_ARRAY) {
                                        val map = LinkedHashMap<String, Double>(validatorKeys.size)
                                        reader.beginArray()
                                        var idx = 0
                                        while (reader.hasNext()) {
                                            val v = readNullableDouble(reader)
                                            if (v != null && idx < validatorKeys.size) {
                                                map[validatorKeys[idx]] = v.coerceIn(0.0, 1.0)
                                            }
                                            idx++
                                        }
                                        reader.endArray()
                                        validators = map
                                    }
                                    while (reader.hasNext()) reader.skipValue()
                                    reader.endArray()

                                    if (scoreVal != null) {
                                        scoreMap[pubkey] = scoreVal
                                        detailMap[pubkey] = TrustScoreDetail(
                                            score = scoreVal,
                                            distanceWeight = distanceWeight,
                                            socialDistance = socialDistance,
                                            normalizedDistance = normalizedDistance,
                                            computedAtSeconds = computedAt,
                                            validators = validators
                                        )
                                    }
                                }
                                reader.endObject()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
            }
        }
    }

    private fun readNullableDouble(reader: JsonReader): Double? {
        if (!reader.hasNext()) return null
        return when (reader.peek()) {
            JsonToken.NUMBER -> reader.nextDouble()
            JsonToken.NULL -> { reader.nextNull(); null }
            else -> { reader.skipValue(); null }
        }
    }

    private fun readNullableLong(reader: JsonReader): Long? {
        if (!reader.hasNext()) return null
        return when (reader.peek()) {
            JsonToken.NUMBER -> reader.nextLong()
            JsonToken.NULL -> { reader.nextNull(); null }
            else -> { reader.skipValue(); null }
        }
    }

    private suspend fun loadRoomCache() {
        ignoringErrors {
            val cached = trustScoreDao.getAll()
            cached.forEach { entry ->
                scoreMap[entry.pubkey] = entry.score
                val existing = detailMap[entry.pubkey]
                detailMap[entry.pubkey] = existing?.copy(score = entry.score)
                    ?: TrustScoreDetail(score = entry.score, computedAtSeconds = entry.updatedAt / 1000L)
            }
            val cutoff = System.currentTimeMillis() - (7L * 24L * 60L * 60L * 1000L)
            trustScoreDao.pruneOlderThan(cutoff)
        }
    }

    private fun publishSnapshot() {
        val percentMap = HashMap<String, Int>(scoreMap.size)
        scoreMap.forEach { (pk, score) ->
            percentMap[pk] = (score * 100.0).toInt().coerceIn(0, 100)
        }
        _scores.value = percentMap
        _details.value = HashMap(detailMap)
    }

    internal fun parseSnapshotScores(rawJson: String): Map<String, Double> =
        parseSnapshotDetails(rawJson).mapValues { it.value.score }

    internal fun parseSnapshotDetails(rawJson: String): Map<String, TrustScoreDetail> {
        val root = json.parseToJsonElement(rawJson) as? JsonObject ?: return emptyMap()
        val validatorKeys = root["validatorKeys"]?.jsonArray?.mapNotNull { it.jsonPrimitive.content }.orEmpty()
        val scoresObj = root["scores"]?.jsonObject ?: return emptyMap()
        val out = HashMap<String, TrustScoreDetail>(scoresObj.size)
        for ((pubkey, elem) in scoresObj) {
            val tuple = elem as? JsonArray ?: continue
            val scoreVal = tuple.getOrNull(0)?.jsonPrimitive?.doubleOrNull?.coerceIn(0.0, 1.0) ?: continue
            val distanceWeight = tuple.getOrNull(1)?.jsonPrimitive?.doubleOrNull
            val socialDistance = tuple.getOrNull(2)?.jsonPrimitive?.doubleOrNull
            val normalizedDistance = tuple.getOrNull(3)?.jsonPrimitive?.doubleOrNull
            val computedAt = tuple.getOrNull(4)?.jsonPrimitive?.longOrNull
            val validatorArr = tuple.getOrNull(5) as? JsonArray
            val validators = LinkedHashMap<String, Double>()
            if (validatorArr != null) {
                validatorKeys.forEachIndexed { idx, key ->
                    val v = validatorArr.getOrNull(idx)?.jsonPrimitive?.doubleOrNull
                    if (v != null) validators[key] = v.coerceIn(0.0, 1.0)
                }
            }
            out[pubkey] = TrustScoreDetail(
                score = scoreVal,
                distanceWeight = distanceWeight,
                socialDistance = socialDistance,
                normalizedDistance = normalizedDistance,
                computedAtSeconds = computedAt,
                validators = validators,
            )
        }
        return out
    }
}
