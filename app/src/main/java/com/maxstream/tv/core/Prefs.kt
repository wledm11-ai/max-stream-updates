package com.maxstream.tv.core

import android.content.Context
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Prefs @Inject constructor(@ApplicationContext context: Context, private val secrets: SecretStore) {
    private val storage = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val mutableSettings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = mutableSettings
    private val mutableActive = MutableStateFlow(storage.getString("active", "") ?: "")
    val activeId: StateFlow<String> = mutableActive
    private val mutableProfiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<ViewerProfile>> = mutableProfiles
    private val mutableProfileId = MutableStateFlow(storage.getString("viewerProfile", "main") ?: "main")
    val activeProfileId: StateFlow<String> = mutableProfileId
    private val mutableFavoriteKeys = MutableStateFlow(loadFavoriteKeys(mutableProfileId.value))
    val favoriteKeys: StateFlow<Set<String>> = mutableFavoriteKeys
    private var allWatch = loadWatch()
    private val mutableWatch = MutableStateFlow(allWatch.filter { it.profileId.ifBlank { "main" } == mutableProfileId.value })
    val watch: StateFlow<List<WatchRecord>> = mutableWatch
    private fun load(): AppSettings = runCatching {
        val s = storage.getString("json", null)?.let { json ->
            // Gson does not apply Kotlin constructor defaults to fields missing from
            // an older JSON document. Merge the current defaults first so v2.5.0
            // installations receive every v2.6.0 setting safely.
            val stored = JsonParser.parseString(json).asJsonObject
            val defaults = gson.toJsonTree(AppSettings()).asJsonObject
            defaults.entrySet().forEach { (key, value) ->
                if (!stored.has(key) || stored.get(key).isJsonNull) stored.add(key, value)
            }
            gson.fromJson(stored, AppSettings::class.java)
        } ?: AppSettings()
        s.copy(tmdbKey = secrets.decrypt(storage.getString("tmdb", "") ?: ""),
            subtitleKey = secrets.decrypt(storage.getString("subtitles", "") ?: ""))
    }.getOrDefault(AppSettings())
    @Synchronized fun updateSettings(block: (AppSettings) -> AppSettings) {
        val s = block(mutableSettings.value)
        storage.edit().putString("json", gson.toJson(s.copy(tmdbKey = "", subtitleKey = "")))
            .putString("tmdb", secrets.encrypt(s.tmdbKey)).putString("subtitles", secrets.encrypt(s.subtitleKey)).apply()
        mutableSettings.value = s
    }
    fun setActive(id: String) { storage.edit().putString("active", id).apply(); mutableActive.value = id }
    private fun loadProfiles(): List<ViewerProfile> = runCatching {
        val json = storage.getString("profiles", null)
        if (json.isNullOrBlank()) listOf(ViewerProfile("main", "أنا"), ViewerProfile("kids", "الأطفال"))
        else gson.fromJson<List<ViewerProfile>>(json, object : TypeToken<List<ViewerProfile>>() {}.type)
            ?.filter { it.id.isNotBlank() && it.name.isNotBlank() }.orEmpty()
            .ifEmpty { listOf(ViewerProfile("main", "أنا")) }
    }.getOrDefault(listOf(ViewerProfile("main", "أنا")))
    @Synchronized fun addProfile(name: String, avatar: String = "") {
        val clean = name.trim().take(32)
        if (clean.isBlank()) return
        val profile = ViewerProfile("profile_${System.currentTimeMillis()}", clean, avatar)
        val next = (mutableProfiles.value + profile).take(8)
        storage.edit().putString("profiles", gson.toJson(next)).apply()
        mutableProfiles.value = next
    }
    @Synchronized fun renameProfile(id: String, name: String) {
        val clean = name.trim().take(32)
        if (clean.isBlank() || mutableProfiles.value.none { it.id == id }) return
        val next = mutableProfiles.value.map { if (it.id == id) it.copy(name = clean) else it }
        storage.edit().putString("profiles", gson.toJson(next)).apply()
        mutableProfiles.value = next
    }
    @Synchronized fun updateProfileAvatar(id: String, avatar: String) {
        if (mutableProfiles.value.none { it.id == id }) return
        val next = mutableProfiles.value.map { if (it.id == id) it.copy(avatar = avatar.take(24)) else it }
        storage.edit().putString("profiles", gson.toJson(next)).apply()
        mutableProfiles.value = next
    }
    @Synchronized fun deleteProfile(id: String): Boolean {
        if (id == "main" || mutableProfiles.value.none { it.id == id }) return false
        val next = mutableProfiles.value.filterNot { it.id == id }
        storage.edit().putString("profiles", gson.toJson(next)).remove("favorites_$id").apply()
        allWatch = allWatch.filterNot { it.profileId == id }
        storage.edit().putString("watch", gson.toJson(allWatch)).apply()
        mutableProfiles.value = next
        if (mutableProfileId.value == id) switchProfile("main")
        return true
    }
    fun switchProfile(id: String) {
        if (mutableProfiles.value.none { it.id == id }) return
        storage.edit().putString("viewerProfile", id).apply()
        mutableProfileId.value = id
        mutableFavoriteKeys.value = loadFavoriteKeys(id)
        mutableWatch.value = allWatch.filter { it.profileId.ifBlank { "main" } == id }
    }
    private fun favoriteKey(subscriptionId: String, kind: String, itemId: String) = "$subscriptionId:$kind:$itemId"
    private fun loadFavoriteKeys(profileId: String): Set<String> = storage.getString("favorites_$profileId", "")
        ?.split('|')?.filter { it.isNotBlank() }?.toSet().orEmpty()
    fun isFavorite(subscriptionId: String, kind: String, itemId: String): Boolean =
        favoriteKey(subscriptionId, kind, itemId) in mutableFavoriteKeys.value
    fun toggleFavorite(subscriptionId: String, kind: String, itemId: String) {
        val key = favoriteKey(subscriptionId, kind, itemId)
        val next = mutableFavoriteKeys.value.toMutableSet().apply { if (!add(key)) remove(key) }.toSet()
        storage.edit().putString("favorites_${mutableProfileId.value}", next.joinToString("|")).apply()
        mutableFavoriteKeys.value = next
    }
    private fun loadWatch(): List<WatchRecord> = runCatching {
        val json = storage.getString("watch", null) ?: return emptyList()
        (gson.fromJson<List<WatchRecord>>(json, object : TypeToken<List<WatchRecord>>() {}.type) ?: emptyList())
            .map { if (it.profileId.isNullOrBlank()) it.copy(profileId = "main") else it }
    }.getOrDefault(emptyList())
    @Synchronized fun saveWatch(record: WatchRecord) {
        if (record.positionMs < 15_000L && record.kind != "LIVE") return
        if (record.durationMs > 0 && record.positionMs >= record.durationMs - 30_000L) return
        val profile = mutableProfileId.value
        val saved = record.copy(profileId = profile)
        val key: (WatchRecord) -> String = { "${it.profileId}:${it.subscriptionId}:${it.kind}:${it.itemId}" }
        allWatch = (allWatch.filterNot { key(it) == key(saved) } + saved)
            .sortedByDescending { it.updatedAt }.take(100)
        storage.edit().putString("watch", gson.toJson(allWatch)).apply()
        mutableWatch.value = allWatch.filter { it.profileId == profile }
    }
    @Synchronized fun removeWatch(subscriptionId: String, kind: String, itemId: String) {
        allWatch = allWatch.filterNot {
            it.profileId == mutableProfileId.value && it.subscriptionId == subscriptionId && it.kind == kind && it.itemId == itemId
        }
        storage.edit().putString("watch", gson.toJson(allWatch)).apply()
        mutableWatch.value = allWatch.filter { it.profileId == mutableProfileId.value }
    }
    fun savePin(pin: String) {
        require(pin.length in 4..12 && pin.all(Char::isDigit)) { "PIN must contain 4–12 digits" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        storage.edit().putString("pinSalt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pinHash", Base64.encodeToString(digest(salt, pin), Base64.NO_WRAP)).apply()
    }
    fun checkPin(pin: String): Boolean {
        val salt = storage.getString("pinSalt", null) ?: return false
        val hash = storage.getString("pinHash", null) ?: return false
        return runCatching { MessageDigest.isEqual(Base64.decode(hash, Base64.NO_WRAP), digest(Base64.decode(salt, Base64.NO_WRAP), pin)) }.getOrDefault(false)
    }
    private fun digest(salt: ByteArray, pin: String): ByteArray {
        var bytes = salt + pin.toByteArray()
        repeat(20_000) { bytes = MessageDigest.getInstance("SHA-256").digest(bytes) }
        return bytes
    }
}
