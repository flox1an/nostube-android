package be.nostu.android.core.nostr

import android.content.Context
import android.content.Intent
import android.net.Uri
import be.nostu.android.util.ignoringErrors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

enum class SignerMode {
    GUEST,
    LOCAL_NSEC,
    AMBER_NIP55,
    READ_ONLY_NPUB
}

data class AccountState(
    val mode: SignerMode = SignerMode.GUEST,
    val pubkeyHex: String? = null,
    val amberPackageName: String? = null
) {
    val isLoggedIn: Boolean get() = pubkeyHex != null
    val canSign: Boolean get() = mode == SignerMode.LOCAL_NSEC || mode == SignerMode.AMBER_NIP55
    val npub: String? get() = pubkeyHex?.let { Nip19.encodeNpub(it) }
}

/**
 * Manages Nostr identity & event signing:
 * - Guest (instant browse, zero friction)
 * - Local nsec / generated key stored in Android Keystore via EncryptedSharedPreferences
 * - NIP-55 Amber external signer (Intent + ContentResolver)
 * - Read-only npub watch mode
 */
class SignerManager(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Fast plain SharedPreferences mirror for non-secret public account metadata (`signer_mode`,
     * `pubkey_hex`, `amber_pkg`). Avoids blocking cold start with Android Keystore / Tink init;
     * secret `privkey_hex` remains strictly inside [encryptedPrefs].
     */
    private val publicPrefs by lazy {
        context.getSharedPreferences("nostube_account_public", Context.MODE_PRIVATE)
    }

    private val encryptedPrefs by lazy { SecurePrefs(context) }

    private val _account = MutableStateFlow(loadPublicAccountFast())
    val account: StateFlow<AccountState> = _account.asStateFlow()

    init {
        if (!publicPrefs.getBoolean("migrated", false)) {
            ioScope.launch {
                ignoringErrors {
                    val modeName = encryptedPrefs.getString("signer_mode", SignerMode.GUEST.name)
                    val mode = runCatching { SignerMode.valueOf(modeName ?: SignerMode.GUEST.name) }
                        .getOrDefault(SignerMode.GUEST)
                    val pubkey = encryptedPrefs.getString("pubkey_hex", null)
                    val amberPkg = encryptedPrefs.getString("amber_pkg", null)
                    val state = AccountState(mode = mode, pubkeyHex = pubkey, amberPackageName = amberPkg)
                    mirrorPublicAccount(state)
                    _account.value = state
                }
            }
        }
    }

    private fun loadPublicAccountFast(): AccountState {
        val modeName = publicPrefs.getString("signer_mode", SignerMode.GUEST.name)
        val mode = runCatching { SignerMode.valueOf(modeName ?: SignerMode.GUEST.name) }
            .getOrDefault(SignerMode.GUEST)
        val pubkey = publicPrefs.getString("pubkey_hex", null)
        val amberPkg = publicPrefs.getString("amber_pkg", null)
        return AccountState(mode = mode, pubkeyHex = pubkey, amberPackageName = amberPkg)
    }

    private fun mirrorPublicAccount(state: AccountState) {
        publicPrefs.edit()
            .putBoolean("migrated", true)
            .putString("signer_mode", state.mode.name)
            .putString("pubkey_hex", state.pubkeyHex)
            .putString("amber_pkg", state.amberPackageName)
            .apply()
    }

    fun loginWithNewKeyPair(): AccountState {
        val (privHex, pubHex) = NostrCrypto.generateKeyPair()
        return saveLocalKey(privHex, pubHex)
    }

    fun loginWithNsecOrHex(input: String): Result<AccountState> = runCatching {
        val trimmed = input.trim().removePrefix("nostr:")
        val privHex = when {
            trimmed.startsWith("nsec1", ignoreCase = true) -> {
                val decoded = Nip19.decodeToHex(trimmed)
                require(decoded != null && decoded.first == "nsec") { "Invalid nsec key" }
                decoded.second
            }
            trimmed.length == 64 && trimmed.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } -> {
                trimmed.lowercase()
            }
            else -> error("Enter a valid nsec1... or 64-char hex private key")
        }
        val pubHex = NostrCrypto.derivePubkeyHex(privHex)
        saveLocalKey(privHex, pubHex)
    }

    fun loginReadOnlyNpub(input: String): Result<AccountState> = runCatching {
        val trimmed = input.trim().removePrefix("nostr:")
        val pubHex = when {
            trimmed.startsWith("npub1", ignoreCase = true) -> {
                val decoded = Nip19.decodeToHex(trimmed)
                require(decoded != null && decoded.first == "npub") { "Invalid npub" }
                decoded.second
            }
            trimmed.length == 64 -> trimmed.lowercase()
            else -> error("Enter a valid npub1... or hex pubkey")
        }
        encryptedPrefs.remove("privkey_hex")
        encryptedPrefs.putString("pubkey_hex", pubHex)
        encryptedPrefs.putString("signer_mode", SignerMode.READ_ONLY_NPUB.name)
        val state = AccountState(mode = SignerMode.READ_ONLY_NPUB, pubkeyHex = pubHex)
        mirrorPublicAccount(state)
        _account.value = state
        state
    }

    fun loginWithAmberResult(pubkeyOrNpub: String, packageName: String?): Result<AccountState> = runCatching {
        val pubHex = if (pubkeyOrNpub.startsWith("npub1", ignoreCase = true)) {
            Nip19.decodeToHex(pubkeyOrNpub)?.second ?: error("Invalid Amber npub")
        } else {
            pubkeyOrNpub.lowercase()
        }
        encryptedPrefs.remove("privkey_hex")
        encryptedPrefs.putString("pubkey_hex", pubHex)
        encryptedPrefs.putString("signer_mode", SignerMode.AMBER_NIP55.name)
        if (packageName == null) encryptedPrefs.remove("amber_pkg")
        else encryptedPrefs.putString("amber_pkg", packageName)
        val state = AccountState(mode = SignerMode.AMBER_NIP55, pubkeyHex = pubHex, amberPackageName = packageName)
        mirrorPublicAccount(state)
        _account.value = state
        state
    }

    fun buildAmberGetPublicKeyIntent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:")).apply {
        putExtra("type", "get_public_key")
        putExtra(
            "permissions",
            """[{"type":"sign_event"},{"type":"nip44_decrypt"},{"type":"nip04_decrypt"},{"type":"nip44_encrypt"}]"""
        )
    }

    fun isAmberInstalled(): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:"))
        return context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
    }

    fun exportNsec(): String? {
        val privHex = encryptedPrefs.getString("privkey_hex", null) ?: return null
        return Nip19.encodeNsec(privHex)
    }

    fun logout() {
        encryptedPrefs.clear()
        val guest = AccountState()
        mirrorPublicAccount(guest)
        _account.value = guest
    }

    suspend fun signEvent(unsigned: UnsignedNostrEvent): NostrEvent? {
        val state = _account.value
        if (!state.canSign || state.pubkeyHex == null || state.pubkeyHex != unsigned.pubkey) return null
        val signed = when (state.mode) {
            SignerMode.LOCAL_NSEC -> {
                val privHex = encryptedPrefs.getString("privkey_hex", null) ?: return null
                NostrCrypto.signEvent(unsigned, privHex)
            }
            SignerMode.AMBER_NIP55 -> {
                signViaAmberContentResolver(unsigned, state.amberPackageName ?: "com.greenart7c3.nostrsigner")
            }
            else -> return null
        } ?: return null
        // A key change during approval must never publish or authorize an event.
        val current = _account.value
        if (!current.canSign || current.pubkeyHex != unsigned.pubkey || current.mode != state.mode) return null
        return signed.takeIf { isValidSignature(unsigned, it, verifyCrypto = state.mode == SignerMode.AMBER_NIP55) }
    }

    private fun isValidSignature(unsigned: UnsignedNostrEvent, signed: NostrEvent, verifyCrypto: Boolean): Boolean {
        if (signed.pubkey != unsigned.pubkey ||
            signed.kind != unsigned.kind ||
            signed.createdAt != unsigned.createdAt ||
            signed.content != unsigned.content ||
            signed.tags != unsigned.tags
        ) return false
        if (signed.id != NostrCrypto.computeEventId(unsigned)) return false
        return !verifyCrypto || NostrCrypto.verifyEvent(signed)
    }

    private fun signViaAmberContentResolver(unsigned: UnsignedNostrEvent, pkg: String): NostrEvent? = runCatching {
        val eventJson = buildJsonObject {
            put("pubkey", JsonPrimitive(unsigned.pubkey))
            put("created_at", JsonPrimitive(unsigned.createdAt))
            put("kind", JsonPrimitive(unsigned.kind))
            put("tags", JsonArray(unsigned.tags.map { t -> JsonArray(t.map { JsonPrimitive(it) }) }))
            put("content", JsonPrimitive(unsigned.content))
        }.toString()

        val uri = Uri.parse("content://$pkg.SIGN_EVENT")
        context.contentResolver.query(uri, arrayOf(eventJson, "", unsigned.pubkey), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val eventIdx = cursor.getColumnIndex("event")
                val sigIdx = cursor.getColumnIndex("signature")
                if (eventIdx >= 0) {
                    val signedJson = cursor.getString(eventIdx)
                    if (!signedJson.isNullOrBlank()) {
                        return@runCatching json.decodeFromString<NostrEvent>(signedJson)
                    }
                }
                if (sigIdx >= 0) {
                    val sig = cursor.getString(sigIdx)
                    if (!sig.isNullOrBlank()) {
                        return@runCatching NostrEvent(
                            id = NostrCrypto.computeEventId(unsigned),
                            pubkey = unsigned.pubkey,
                            createdAt = unsigned.createdAt,
                            kind = unsigned.kind,
                            tags = unsigned.tags,
                            content = unsigned.content,
                            sig = sig
                        )
                    }
                }
            }
        }
        null
    }.getOrNull()

    /**
     * Decrypts a NIP-44 (or legacy NIP-04) payload encrypted to the signed-in user's own pubkey,
     * used for NIP-51 private lists (e.g. kind 10000 private mutes).
     */
    suspend fun decryptFromSelf(ciphertext: String): String? {
        val trimmed = ciphertext.trim()
        if (trimmed.isEmpty()) return null
        val state = _account.value
        val pubHex = state.pubkeyHex ?: return null
        if (!state.canSign) return null
        val isNip04 = trimmed.contains("?iv=")
        return when (state.mode) {
            SignerMode.LOCAL_NSEC -> {
                val privHex = encryptedPrefs.getString("privkey_hex", null) ?: return null
                runCatching {
                    if (isNip04) Nip44.decryptNip04(trimmed, privHex, pubHex)
                    else Nip44.decrypt(trimmed, Nip44.conversationKey(privHex, pubHex))
                }.getOrNull()
            }
            SignerMode.AMBER_NIP55 -> {
                val pkg = state.amberPackageName ?: "com.greenart7c3.nostrsigner"
                val op = if (isNip04) "NIP04_DECRYPT" else "NIP44_DECRYPT"
                queryAmberCryptoContentResolver(pkg, op, trimmed, pubHex, pubHex)
            }
            else -> null
        }
    }

    /**
     * Encrypts plaintext to the signed-in user's own pubkey using NIP-44 v2,
     * used when updating NIP-51 private lists (e.g. removing a privately muted author).
     */
    suspend fun encryptToSelf(plaintext: String): String? {
        val state = _account.value
        val pubHex = state.pubkeyHex ?: return null
        if (!state.canSign) return null
        return when (state.mode) {
            SignerMode.LOCAL_NSEC -> {
                val privHex = encryptedPrefs.getString("privkey_hex", null) ?: return null
                runCatching {
                    Nip44.encrypt(plaintext, Nip44.conversationKey(privHex, pubHex))
                }.getOrNull()
            }
            SignerMode.AMBER_NIP55 -> {
                val pkg = state.amberPackageName ?: "com.greenart7c3.nostrsigner"
                queryAmberCryptoContentResolver(pkg, "NIP44_ENCRYPT", plaintext, pubHex, pubHex)
            }
            else -> null
        }
    }

    private fun queryAmberCryptoContentResolver(
        pkg: String,
        operation: String,
        payload: String,
        peerPubkey: String,
        currentUserPubkey: String
    ): String? = runCatching {
        val uri = Uri.parse("content://$pkg.$operation")
        context.contentResolver.query(
            uri,
            arrayOf(payload, peerPubkey, currentUserPubkey),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                for (col in listOf("result", "signature")) {
                    val idx = cursor.getColumnIndex(col)
                    if (idx >= 0) {
                        val value = cursor.getString(idx)
                        if (!value.isNullOrBlank()) return@runCatching value
                    }
                }
            }
        }
        null
    }.getOrNull()

    private fun saveLocalKey(privHex: String, pubHex: String): AccountState {
        encryptedPrefs.putString("privkey_hex", privHex)
        encryptedPrefs.putString("pubkey_hex", pubHex)
        encryptedPrefs.putString("signer_mode", SignerMode.LOCAL_NSEC.name)
        val state = AccountState(mode = SignerMode.LOCAL_NSEC, pubkeyHex = pubHex)
        mirrorPublicAccount(state)
        _account.value = state
        return state
    }
}
