package dev.lif.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A login on one server. The password is never kept, only the [token] the server gave for it. */
@Serializable
data class Account(
    val host: String,
    val name: String,
    val personId: Long,
    val token: String,
    /** Feed to open first, from the user's own Lemmy settings. */
    val listing: String,
) {
    val address get() = "$name@$host"
    override fun toString() = address // Keeps the token out of logs.
}

private val Context.accountData by preferencesDataStore("accounts")

/** Saved logins, encrypted with a key that never leaves this device. */
class AccountStore(private val context: Context) {
    private val list = stringPreferencesKey("list")

    val accounts: Flow<List<Account>> = context.accountData.data.map { decode(it[list]) }

    suspend fun save(account: Account) = change { old ->
        if (old.any { it.address == account.address }) old.map { if (it.address == account.address) account else it }
        else old + account
    }

    suspend fun remove(address: String) = change { old -> old.filter { it.address != address } }

    private suspend fun change(edit: (List<Account>) -> List<Account>) {
        context.accountData.edit { it[list] = SecretBox.lock(Json.encodeToString(edit(decode(it[list])))) }
    }

    // Unreadable data, such as after a phone transfer without the key, means logging in again.
    private fun decode(stored: String?): List<Account> = try {
        stored?.let { Json.decodeFromString<List<Account>>(SecretBox.unlock(it)) }.orEmpty()
    } catch (_: GeneralSecurityException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }
}

private object SecretBox {
    private const val ALIAS = "accounts"
    private const val STORE = "AndroidKeyStore"
    private const val IV_BYTES = 12

    @Synchronized
    private fun key(): SecretKey {
        (KeyStore.getInstance(STORE).apply { load(null) }.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply { init(spec) }.generateKey()
    }

    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    fun lock(text: String): String {
        val cipher = cipher().apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    fun unlock(text: String): String {
        val bytes = Base64.decode(text, Base64.NO_WRAP)
        require(bytes.size > IV_BYTES)
        val cipher = cipher().apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES)) }
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
    }
}
