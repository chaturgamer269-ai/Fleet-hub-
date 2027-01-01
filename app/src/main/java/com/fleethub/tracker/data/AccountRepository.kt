package com.fleethub.tracker.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Stores transporter accounts, encrypted credentials, settings, and fallback
 * cookie snapshots exclusively inside [Context.getNoBackupFilesDir].
 */
class AccountRepository(private val context: Context) {
    private val vaultFile: File
        get() = File(context.noBackupFilesDir, "transporters.vault")

    private val settingsFile: File
        get() = File(context.noBackupFilesDir, "settings.json")

    private val fallbackCookiesFile: File
        get() = File(context.noBackupFilesDir, "cookies_fallback.vault")

    private val lock = Any()

    private val _accounts = MutableStateFlow<List<TransporterAccount>>(emptyList())
    val accounts: StateFlow<List<TransporterAccount>> = _accounts.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init {
        loadAll()
    }

    private fun loadAll() {
        synchronized(lock) {
            _settings.value = loadSettingsFromDisk()
            _accounts.value = loadAccountsFromDisk()
        }
    }

    fun saveAccount(account: TransporterAccount) {
        synchronized(lock) {
            val current = _accounts.value.toMutableList()
            val index = current.indexOfFirst { it.id == account.id }
            val normalizedAccount = account.copy(
                displayName = account.displayName.trim(),
                portalUrl = UrlSecurityHelper.normalizeUrl(account.portalUrl),
                username = account.username.trim()
            )
            if (index >= 0) {
                current[index] = normalizedAccount
            } else {
                current.add(normalizedAccount)
            }
            persistAccounts(current)
            _accounts.value = current
        }
    }

    fun deleteAccount(accountId: String) {
        synchronized(lock) {
            val updated = _accounts.value.filterNot { it.id == accountId }
            persistAccounts(updated)
            _accounts.value = updated
            removeFallbackCookies(accountId)
        }
    }

    fun updateSessionStatus(accountId: String, status: SessionStatus, touchTimestamp: Boolean = true) {
        synchronized(lock) {
            val current = _accounts.value.toMutableList()
            val index = current.indexOfFirst { it.id == accountId }
            if (index < 0) return
            val existing = current[index]
            val updated = existing.copy(
                lastStatus = status,
                lastOpenedAt = if (touchTimestamp) System.currentTimeMillis() else existing.lastOpenedAt
            )
            if (updated == existing) return
            current[index] = updated
            persistAccounts(current)
            _accounts.value = current
        }
    }

    fun togglePinned(accountId: String) {
        synchronized(lock) {
            val current = _accounts.value.toMutableList()
            val index = current.indexOfFirst { it.id == accountId }
            if (index < 0) return
            current[index] = current[index].copy(isPinned = !current[index].isPinned)
            persistAccounts(current)
            _accounts.value = current
        }
    }

    fun updateDesktopView(accountId: String, enabled: Boolean) {
        synchronized(lock) {
            val current = _accounts.value.toMutableList()
            val index = current.indexOfFirst { it.id == accountId }
            if (index < 0) return
            current[index] = current[index].copy(useDesktopView = enabled)
            persistAccounts(current)
            _accounts.value = current
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        synchronized(lock) {
            val updated = transform(_settings.value)
            persistSettings(updated)
            _settings.value = updated
        }
    }

    /** Fallback encrypted cookie store for older WebViews lacking MULTI_PROFILE support. */
    fun saveFallbackCookies(accountId: String, cookieMap: Map<String, String>) {
        synchronized(lock) {
            val root = loadFallbackCookieJson()
            val obj = JSONObject()
            cookieMap.forEach { (url, cookies) -> obj.put(url, cookies) }
            root.put(accountId, obj)
            val encrypted = KeystoreCrypto.encrypt(root.toString())
            atomicWrite(fallbackCookiesFile, encrypted)
        }
    }

    fun loadFallbackCookies(accountId: String): Map<String, String> {
        synchronized(lock) {
            val root = loadFallbackCookieJson()
            val obj = root.optJSONObject(accountId) ?: return emptyMap()
            val result = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optString(key, "")
                if (value.isNotBlank()) result[key] = value
            }
            return result
        }
    }

    fun removeFallbackCookies(accountId: String) {
        synchronized(lock) {
            if (!fallbackCookiesFile.exists()) return
            val root = loadFallbackCookieJson()
            if (root.has(accountId)) {
                root.remove(accountId)
                val encrypted = KeystoreCrypto.encrypt(root.toString())
                atomicWrite(fallbackCookiesFile, encrypted)
            }
        }
    }

    fun clearAllData() {
        synchronized(lock) {
            vaultFile.delete()
            fallbackCookiesFile.delete()
            settingsFile.delete()
            _accounts.value = emptyList()
            _settings.value = AppSettings()
            runCatching { KeystoreCrypto.deleteKey() }
        }
    }

    private fun loadFallbackCookieJson(): JSONObject {
        if (!fallbackCookiesFile.exists()) return JSONObject()
        return try {
            val decrypted = KeystoreCrypto.decrypt(fallbackCookiesFile.readBytes())
            JSONObject(decrypted)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun loadAccountsFromDisk(): List<TransporterAccount> {
        if (!vaultFile.exists()) return emptyList()
        return try {
            val decrypted = KeystoreCrypto.decrypt(vaultFile.readBytes())
            val array = JSONArray(decrypted)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val platform = TrackingPlatform.fromId(obj.optString("platform", "custom"))
                    add(
                        TransporterAccount(
                            id = obj.getString("id"),
                            displayName = obj.getString("displayName"),
                            platform = platform,
                            portalUrl = obj.getString("portalUrl"),
                            customPlatformLabel = obj.optString("customPlatformLabel", ""),
                            username = obj.optString("username", ""),
                            password = obj.optString("password", ""),
                            notes = obj.optString("notes", ""),
                            colorHex = obj.optLong("colorHex", platform.accentHex),
                            isPinned = obj.optBoolean("isPinned", false),
                            useDesktopView = obj.optBoolean("useDesktopView", platform.defaultDesktopView),
                            autoRefreshEnabled = obj.optBoolean("autoRefreshEnabled", true),
                            lastStatus = runCatching {
                                SessionStatus.valueOf(obj.optString("lastStatus", SessionStatus.NEW.name))
                            }.getOrDefault(SessionStatus.NEW),
                            lastOpenedAt = obj.optLong("lastOpenedAt", 0L),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistAccounts(accounts: List<TransporterAccount>) {
        val array = JSONArray()
        accounts.forEach { acct ->
            array.put(
                JSONObject().apply {
                    put("id", acct.id)
                    put("displayName", acct.displayName)
                    put("platform", acct.platform.id)
                    put("portalUrl", acct.portalUrl)
                    put("customPlatformLabel", acct.customPlatformLabel)
                    put("username", acct.username)
                    put("password", acct.password)
                    put("notes", acct.notes)
                    put("colorHex", acct.colorHex)
                    put("isPinned", acct.isPinned)
                    put("useDesktopView", acct.useDesktopView)
                    put("autoRefreshEnabled", acct.autoRefreshEnabled)
                    put("lastStatus", acct.lastStatus.name)
                    put("lastOpenedAt", acct.lastOpenedAt)
                    put("createdAt", acct.createdAt)
                }
            )
        }
        val encrypted = KeystoreCrypto.encrypt(array.toString())
        atomicWrite(vaultFile, encrypted)
    }

    private fun loadSettingsFromDisk(): AppSettings {
        if (!settingsFile.exists()) return AppSettings()
        return try {
            val obj = JSONObject(settingsFile.readText(Charsets.UTF_8))
            val version = obj.optInt("settingsVersion", 1)
            val legacyClearOnExit = obj.optBoolean("clearCacheOnExit", true)
            val policy = if (obj.has("cacheCleanupPolicy")) {
                CacheCleanupPolicy.fromId(obj.optString("cacheCleanupPolicy", CacheCleanupPolicy.SMART_25MB.id))
            } else if (legacyClearOnExit) {
                CacheCleanupPolicy.SMART_25MB
            } else {
                CacheCleanupPolicy.OFF
            }
            val lowCache = if (version < 2) {
                // Upgrade from v1.0.6: avoid LOAD_NO_CACHE LTE re-download battery drain
                false
            } else {
                obj.optBoolean("lowCacheMode", false)
            }
            val loaded = AppSettings(
                autoFillEnabled = obj.optBoolean("autoFillEnabled", true),
                biometricLockEnabled = obj.optBoolean("biometricLockEnabled", false),
                screenshotProtectionEnabled = obj.optBoolean("screenshotProtectionEnabled", true),
                keepTabsAliveCount = obj.optInt("keepTabsAliveCount", 4).coerceIn(1, 10),
                autoRefreshEnabled = obj.optBoolean("autoRefreshEnabled", true),
                backgroundRefreshEnabled = obj.optBoolean("backgroundRefreshEnabled", true),
                autoRefreshIntervalMinutes = obj.optInt(
                    "autoRefreshIntervalMinutes",
                    AutoRefreshPolicy.DEFAULT_INTERVAL_MINUTES
                ).coerceIn(5, 240),
                clearCacheOnExit = policy != CacheCleanupPolicy.OFF,
                cacheCleanupPolicy = policy,
                lowCacheMode = lowCache
            )
            if (version < 2) {
                persistSettings(loaded)
            }
            loaded
        } catch (_: Exception) {
            AppSettings()
        }
    }

    private fun persistSettings(settings: AppSettings) {
        val obj = JSONObject().apply {
            put("settingsVersion", 2)
            put("autoFillEnabled", settings.autoFillEnabled)
            put("biometricLockEnabled", settings.biometricLockEnabled)
            put("screenshotProtectionEnabled", settings.screenshotProtectionEnabled)
            put("keepTabsAliveCount", settings.keepTabsAliveCount)
            put("autoRefreshEnabled", settings.autoRefreshEnabled)
            put("backgroundRefreshEnabled", settings.backgroundRefreshEnabled)
            put("autoRefreshIntervalMinutes", settings.autoRefreshIntervalMinutes)
            put("clearCacheOnExit", settings.cacheCleanupPolicy != CacheCleanupPolicy.OFF)
            put("cacheCleanupPolicy", settings.cacheCleanupPolicy.id)
            put("lowCacheMode", settings.lowCacheMode)
        }
        atomicWrite(settingsFile, obj.toString().toByteArray(Charsets.UTF_8))
    }

    private fun atomicWrite(target: File, data: ByteArray) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeBytes(data)
        if (!temp.renameTo(target)) {
            target.writeBytes(data)
            temp.delete()
        }
    }
}
