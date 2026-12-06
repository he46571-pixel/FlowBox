package com.flowbox.core.data.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.flowbox.core.data.RemoteCredentials
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

interface SecureCredentialStore {
    fun save(accountId: String, credentials: RemoteCredentials)
    fun get(accountId: String): RemoteCredentials?
    fun delete(accountId: String)
}

class InMemoryCredentialStore : SecureCredentialStore {
    private val map = ConcurrentHashMap<String, RemoteCredentials>()

    override fun save(accountId: String, credentials: RemoteCredentials) {
        map[accountId] = credentials
    }

    override fun get(accountId: String): RemoteCredentials? = map[accountId]

    override fun delete(accountId: String) {
        map.remove(accountId)
    }
}

class EncryptedPrefsCredentialStore(
    context: Context,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SecureCredentialStore {

    private val prefs: android.content.SharedPreferences by lazy {
        val appCtx = context.applicationContext
        fun createEncrypted(): android.content.SharedPreferences {
            val masterKey = MasterKey.Builder(appCtx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appCtx,
                "flowbox_secure_credentials",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
        runCatching { createEncrypted() }.getOrElse {
            runCatching {
                appCtx.deleteSharedPreferences("flowbox_secure_credentials")
                createEncrypted()
            }.getOrElse {
                appCtx.getSharedPreferences("flowbox_secure_credentials_fallback", Context.MODE_PRIVATE)
            }
        }
    }

    override fun save(accountId: String, credentials: RemoteCredentials) {
        prefs.edit().putString(keyFor(accountId), json.encodeToString(credentials)).apply()
    }

    override fun get(accountId: String): RemoteCredentials? {
        val raw = prefs.getString(keyFor(accountId), null) ?: return null
        return runCatching { json.decodeFromString<RemoteCredentials>(raw) }.getOrNull()
    }

    override fun delete(accountId: String) {
        prefs.edit().remove(keyFor(accountId)).apply()
    }

    private fun keyFor(accountId: String): String = "cred_$accountId"
}
