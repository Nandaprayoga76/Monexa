/**
 * Penyimpanan aman token JWT menggunakan Jetpack DataStore + Google Tink (AEAD)
 * dengan master key berbasis Android Keystore.
 */
package com.cashflow.app.core.security

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.tink.AeadSerializer
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private const val KEYSET_PREFS_NAME = "tink_auth_keyset_prefs"
private const val KEYSET_NAME = "auth_master_keyset"
private const val MASTER_KEY_ALIAS = "cashflow_auth_master_key"
private const val DATASTORE_DIR_NAME = "datastore"
private const val DATASTORE_FILE_NAME = "auth_session.enc"
private val ASSOCIATED_DATA = "cashflow_auth_session_v1".toByteArray(Charsets.UTF_8)

interface TokenStore {
    fun getAccessToken(): String?
    fun getRefreshToken(): String?
    fun getUsername(): String?
    fun isDemoAccount(): Boolean
    fun saveTokens(
        accessToken: String,
        refreshToken: String,
        username: String? = null,
        isDemo: Boolean? = null
    )
    fun clear()
}

@Serializable
internal data class StoredAuthSession(
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val username: String? = null,
    val isDemo: Boolean = false
)

internal object StoredAuthSessionSerializer : Serializer<StoredAuthSession> {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override val defaultValue: StoredAuthSession = StoredAuthSession()

    override suspend fun readFrom(input: InputStream): StoredAuthSession {
        val text = input.readBytes().toString(Charsets.UTF_8)
        if (text.isBlank()) return defaultValue
        return try {
            json.decodeFromString(StoredAuthSession.serializer(), text)
        } catch (exc: SerializationException) {
            throw CorruptionException("Gagal membaca sesi auth dari DataStore.", exc)
        }
    }

    override suspend fun writeTo(t: StoredAuthSession, output: OutputStream) {
        val encoded = json.encodeToString(StoredAuthSession.serializer(), t)
        output.write(encoded.toByteArray(Charsets.UTF_8))
        output.flush()
    }
}

class EncryptedTokenStore(context: Context) : TokenStore {
    private val appContext = context.applicationContext
    private val dataStoreFile = File(File(appContext.filesDir, DATASTORE_DIR_NAME), DATASTORE_FILE_NAME)
    private val cachedSession = AtomicReference<StoredAuthSession?>(null)
    private val dataStore: DataStore<StoredAuthSession>

    init {
        dataStoreFile.parentFile?.mkdirs()
        val aead = buildOrRecoverAead()
        dataStore = DataStoreFactory.create(
            serializer = AeadSerializer(
                aead = aead,
                wrappedSerializer = StoredAuthSessionSerializer,
                associatedData = ASSOCIATED_DATA
            ),
            corruptionHandler = ReplaceFileCorruptionHandler { StoredAuthSession() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { dataStoreFile }
        )
    }

    override fun getAccessToken(): String? = currentSession().accessToken

    override fun getRefreshToken(): String? = currentSession().refreshToken

    override fun getUsername(): String? = currentSession().username

    override fun isDemoAccount(): Boolean = currentSession().isDemo

    override fun saveTokens(
        accessToken: String,
        refreshToken: String,
        username: String?,
        isDemo: Boolean?
    ) {
        val updated = currentSession().let { current ->
            current.copy(
                accessToken = accessToken,
                refreshToken = refreshToken,
                username = username ?: current.username,
                isDemo = isDemo ?: current.isDemo
            )
        }
        cachedSession.set(updated)
        runBlocking(Dispatchers.IO) {
            dataStore.updateData { updated }
        }
    }

    override fun clear() {
        val empty = StoredAuthSession()
        cachedSession.set(empty)
        runBlocking(Dispatchers.IO) {
            dataStore.updateData { empty }
        }
    }

    // Cache memori menjaga akses sinkron interceptor OkHttp tetap cepat tanpa blok I/O berulang.
    private fun currentSession(): StoredAuthSession {
        cachedSession.get()?.let { return it }
        val loaded = runBlocking(Dispatchers.IO) { dataStore.data.first() }
        cachedSession.compareAndSet(null, loaded)
        return cachedSession.get() ?: loaded
    }

    private fun buildOrRecoverAead(): Aead {
        AeadConfig.register()
        return try {
            createAead()
        } catch (_: GeneralSecurityException) {
            // Pada korupsi keystore OEM, reset keyset + file terenkripsi agar pengguna bisa login ulang bersih.
            appContext.getSharedPreferences(KEYSET_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            dataStoreFile.delete()
            createAead()
        }
    }

    private fun createAead(): Aead {
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(appContext, KEYSET_PREFS_NAME, KEYSET_NAME)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri("android-keystore://$MASTER_KEY_ALIAS")
            .build()
            .keysetHandle
        return keysetHandle.getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
}
