package com.elf.assistant.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.elf.assistant.core.model.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

val AppJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

/** Chiffrement au repos ; remplaçable dans les tests JVM, où Android Keystore n'existe pas. */
interface Vault {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/** AES-256-GCM dont la clé, non exportable, réside dans Android Keystore. */
class KeystoreVault : Vault {
    private val key: SecretKey by lazy {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
            )
            generateKey()
        }
    }

    override fun seal(plain: ByteArray): ByteArray = Cipher.getInstance(ALGO).run { init(Cipher.ENCRYPT_MODE, key); iv + doFinal(plain) }
    override fun open(sealed: ByteArray): ByteArray = Cipher.getInstance(ALGO).run { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, 12)); doFinal(sealed, 12, sealed.size - 12) }

    private companion object { const val ALIAS = "elf_master"; const val ALGO = "AES/GCM/NoPadding" }
}

/** Réglages chiffrés : la matrice de responsabilités et le prompt sont des données d'entreprise. */
class SettingsStore(context: Context, vault: Vault, scope: CoroutineScope) {
    val data: DataStore<Settings> = DataStoreFactory.create(
        serializer = object : Serializer<Settings> {
            override val defaultValue = Settings()
            override suspend fun readFrom(input: InputStream): Settings = try {
                AppJson.decodeFromString(vault.open(input.readBytes()).decodeToString())
            } catch (e: Exception) { throw CorruptionException("Réglages illisibles", e) }
            override suspend fun writeTo(t: Settings, output: OutputStream) = output.write(vault.seal(AppJson.encodeToString(Settings.serializer(), t).encodeToByteArray()))
        },
        corruptionHandler = ReplaceFileCorruptionHandler { Settings() },
        scope = scope,
    ) { File(context.filesDir, "settings.bin") }

    suspend fun update(f: (Settings) -> Settings) { data.updateData { f(it) } }
}

/** Clé aléatoire de la base SQLCipher, scellée par Android Keystore. */
class DatabaseKey(private val context: Context, private val vault: Vault) {
    private val file get() = File(context.filesDir, "db.key")

    @Synchronized fun get(): ByteArray {
        if (file.exists()) runCatching { return vault.open(file.readBytes()) }
        // Clé irrécupérable (Keystore réinitialisé) : les bases, illisibles, sont recréées à partir de Microsoft 365.
        listOf(Databases.REAL, Databases.DEMO).forEach { context.deleteDatabase(it) }
        return ByteArray(32).also { SecureRandom().nextBytes(it); file.writeBytes(vault.seal(it)) }
    }
}
