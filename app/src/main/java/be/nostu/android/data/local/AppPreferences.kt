package be.nostu.android.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import be.nostu.android.core.nostr.BlossomServerConfig
import be.nostu.android.core.nostr.BrowseSource
import be.nostu.android.core.nostr.ChatImages
import be.nostu.android.core.nostr.ContentSafety
import be.nostu.android.core.nostr.DefaultNosTubeConfig
import be.nostu.android.core.nostr.NsfwFilterMode
import be.nostu.android.core.nostr.RelayBrowsing
import be.nostu.android.core.nostr.RelayConfig
import be.nostu.android.ui.theme.FontSizePreset
import be.nostu.android.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "nostube_settings")

/**
 * One video this device uploaded: where its blobs are and when its post expires, so the files can
 * be removed from the Blossom servers again. Only this device's publishes are recorded — a post
 * from another client is not in here.
 */
@Serializable
data class OwnUpload(
    val eventId: String,
    val coord: String,
    val title: String,
    val sha256: String,
    val servers: List<String>,
    val imageSha256: String? = null,
    val imageServer: String? = null,
    /** Unix seconds; 0 = the post never expires. */
    val expiresAt: Long = 0L,
    val createdAt: Long = 0L
)

@Immutable
data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val fontSizePreset: FontSizePreset = FontSizePreset.STANDARD,
    val relays: List<RelayConfig> = DefaultNosTubeConfig.DEFAULT_RELAYS,
    val privateRelays: List<String> = emptyList(),
    val blossomServers: List<BlossomServerConfig> = DefaultNosTubeConfig.DEFAULT_BLOSSOM_SERVERS,
    val preferredQuality: String = "highest",
    val nsfwFilterMode: NsfwFilterMode = NsfwFilterMode.HIDE,
    val nsfwAgeConfirmed: Boolean = false,
    val nwcUri: String = "",
    val chatImages: ChatImages = ChatImages.TRUSTED,
    val trustFilterEnabled: Boolean = true,
    val trustFilterWarningShown: Boolean = false,
    val groupPerDayEnabled: Boolean = true,
    val savedBrowseSources: List<BrowseSource> = emptyList(),
    val ownUploads: List<OwnUpload> = emptyList(),
    val autoCleanExpired: Boolean = true
) {
    val effectiveNsfwFilter: NsfwFilterMode
        get() = ContentSafety.effectiveNsfwFilter(nsfwFilterMode, nsfwAgeConfirmed)
    val hideNsfw: Boolean
        get() = effectiveNsfwFilter == NsfwFilterMode.HIDE
}

class AppPreferences(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val FONT_SIZE = stringPreferencesKey("font_size_preset")
        val RELAYS = stringPreferencesKey("relays_json")
        val PRIVATE_RELAYS = stringPreferencesKey("private_relays_json")
        val BLOSSOM = stringPreferencesKey("blossom_json")
        val QUALITY = stringPreferencesKey("preferred_quality")
        val NSFW_MODE = stringPreferencesKey("nsfw_filter_mode")
        val NSFW_AGE_CONFIRMED = booleanPreferencesKey("nsfw_age_confirmed")
        val NWC_URI = stringPreferencesKey("nwc_uri")
        val CHAT_IMAGES = stringPreferencesKey("chat_images")
        val TRUST_FILTER_ENABLED = booleanPreferencesKey("trust_filter_enabled")
        val TRUST_FILTER_WARNING_SHOWN = booleanPreferencesKey("trust_filter_warning_shown")
        val GROUP_PER_DAY_ENABLED = booleanPreferencesKey("group_per_day_enabled")
        val SAVED_BROWSE_SOURCES = stringPreferencesKey("saved_browse_sources_json")
        val OWN_UPLOADS = stringPreferencesKey("own_uploads_json")
        val AUTO_CLEAN_EXPIRED = booleanPreferencesKey("auto_clean_expired")
    }

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
            ?: ThemeMode.DARK
        val fontSize = prefs[Keys.FONT_SIZE]?.let { runCatching { FontSizePreset.valueOf(it) }.getOrNull() }
            ?: FontSizePreset.STANDARD
        val relays = prefs[Keys.RELAYS]?.let {
            runCatching { json.decodeFromString<List<RelayConfig>>(it) }.getOrNull()
        } ?: DefaultNosTubeConfig.DEFAULT_RELAYS
        val privateRelays = prefs[Keys.PRIVATE_RELAYS]?.let {
            runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
        } ?: emptyList()
        val blossom = prefs[Keys.BLOSSOM]?.let {
            runCatching { json.decodeFromString<List<BlossomServerConfig>>(it) }.getOrNull()
        } ?: DefaultNosTubeConfig.DEFAULT_BLOSSOM_SERVERS
        val savedSources = prefs[Keys.SAVED_BROWSE_SOURCES]?.let {
            runCatching { json.decodeFromString<List<BrowseSource>>(it) }.getOrNull()
        } ?: emptyList()
        val ownUploads = prefs[Keys.OWN_UPLOADS]?.let {
            runCatching { json.decodeFromString<List<OwnUpload>>(it) }.getOrNull()
        } ?: emptyList()

        UserSettings(
            themeMode = theme,
            fontSizePreset = fontSize,
            relays = relays,
            privateRelays = privateRelays,
            blossomServers = blossom,
            preferredQuality = prefs[Keys.QUALITY] ?: "highest",
            nsfwFilterMode = prefs[Keys.NSFW_MODE]?.let { runCatching { NsfwFilterMode.valueOf(it) }.getOrNull() }
                ?: NsfwFilterMode.HIDE,
            nsfwAgeConfirmed = prefs[Keys.NSFW_AGE_CONFIRMED] ?: false,
            nwcUri = prefs[Keys.NWC_URI] ?: "",
            chatImages = prefs[Keys.CHAT_IMAGES]?.let { runCatching { ChatImages.valueOf(it) }.getOrNull() }
                ?: ChatImages.TRUSTED,
            trustFilterEnabled = prefs[Keys.TRUST_FILTER_ENABLED] ?: true,
            trustFilterWarningShown = prefs[Keys.TRUST_FILTER_WARNING_SHOWN] ?: false,
            groupPerDayEnabled = prefs[Keys.GROUP_PER_DAY_ENABLED] ?: true,
            savedBrowseSources = savedSources,
            ownUploads = ownUploads,
            autoCleanExpired = prefs[Keys.AUTO_CLEAN_EXPIRED] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setFontSizePreset(preset: FontSizePreset) {
        context.dataStore.edit { it[Keys.FONT_SIZE] = preset.name }
    }

    suspend fun setRelays(relays: List<RelayConfig>) {
        context.dataStore.edit { it[Keys.RELAYS] = json.encodeToString(relays) }
    }

    suspend fun setPrivateRelays(relays: List<String>) {
        context.dataStore.edit { it[Keys.PRIVATE_RELAYS] = json.encodeToString(relays.distinct()) }
    }

    suspend fun setBlossomServers(servers: List<BlossomServerConfig>) {
        context.dataStore.edit { it[Keys.BLOSSOM] = json.encodeToString(servers) }
    }

    suspend fun setPreferredQuality(quality: String) {
        context.dataStore.edit { it[Keys.QUALITY] = quality }
    }

    suspend fun setNsfwFilter(mode: NsfwFilterMode, ageConfirmed: Boolean? = null) {
        context.dataStore.edit {
            it[Keys.NSFW_MODE] = mode.name
            if (ageConfirmed != null) it[Keys.NSFW_AGE_CONFIRMED] = ageConfirmed
        }
    }

    suspend fun setNwcUri(uri: String) {
        context.dataStore.edit { it[Keys.NWC_URI] = uri.trim() }
    }

    suspend fun setChatImages(mode: ChatImages) {
        context.dataStore.edit { it[Keys.CHAT_IMAGES] = mode.name }
    }

    suspend fun setTrustFilterEnabled(enabled: Boolean, markWarningShown: Boolean = false) {
        context.dataStore.edit {
            it[Keys.TRUST_FILTER_ENABLED] = enabled
            if (markWarningShown) it[Keys.TRUST_FILTER_WARNING_SHOWN] = true
        }
    }

    suspend fun setGroupPerDayEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GROUP_PER_DAY_ENABLED] = enabled }
    }

    suspend fun saveBrowseSource(source: BrowseSource) {
        val targetKey = RelayBrowsing.sourceKey(source)
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_BROWSE_SOURCES]?.let {
                runCatching { json.decodeFromString<List<BrowseSource>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { RelayBrowsing.sourceKey(it) == targetKey } + source
            prefs[Keys.SAVED_BROWSE_SOURCES] = json.encodeToString(updated)
        }
    }

    suspend fun removeBrowseSource(sourceKey: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.SAVED_BROWSE_SOURCES]?.let {
                runCatching { json.decodeFromString<List<BrowseSource>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = current.filterNot { RelayBrowsing.sourceKey(it) == sourceKey }
            prefs[Keys.SAVED_BROWSE_SOURCES] = json.encodeToString(updated)
        }
    }

    suspend fun addOwnUpload(upload: OwnUpload) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.OWN_UPLOADS]?.let {
                runCatching { json.decodeFromString<List<OwnUpload>>(it) }.getOrNull()
            } ?: emptyList()
            prefs[Keys.OWN_UPLOADS] = json.encodeToString(current.filterNot { it.eventId == upload.eventId } + upload)
        }
    }

    suspend fun removeOwnUpload(eventId: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.OWN_UPLOADS]?.let {
                runCatching { json.decodeFromString<List<OwnUpload>>(it) }.getOrNull()
            } ?: emptyList()
            prefs[Keys.OWN_UPLOADS] = json.encodeToString(current.filterNot { it.eventId == eventId })
        }
    }

    suspend fun setAutoCleanExpired(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CLEAN_EXPIRED] = enabled }
    }

    suspend fun loadLikedKeys(pubkey: String): Set<String> {
        val key = stringSetPreferencesKey("liked_keys_${pubkey.lowercase()}")
        return context.dataStore.data.first()[key] ?: emptySet()
    }

    suspend fun saveLikedKeys(pubkey: String, keys: Set<String>) {
        val key = stringSetPreferencesKey("liked_keys_${pubkey.lowercase()}")
        context.dataStore.edit { it[key] = keys }
    }

    suspend fun loadZappedIds(pubkey: String): Set<String> {
        val key = stringSetPreferencesKey("zapped_ids_${pubkey.lowercase()}")
        return context.dataStore.data.first()[key] ?: emptySet()
    }

    suspend fun saveZappedIds(pubkey: String, ids: Set<String>) {
        val key = stringSetPreferencesKey("zapped_ids_${pubkey.lowercase()}")
        context.dataStore.edit { it[key] = ids }
    }
}
