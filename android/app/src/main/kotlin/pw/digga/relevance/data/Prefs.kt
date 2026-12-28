package pw.digga.relevance.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import pw.digga.relevance.BuildConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Settings, the last read store, and the GitHub token, which is encrypted with a key that never leaves the phone. */
class Prefs(private val context: Context) {
    private val p = context.getSharedPreferences("relevance", Context.MODE_PRIVATE)
    private val file = File(context.filesDir, "store.json")

    var repo: String?
        get() = p.getString("repo", null)
        set(v) = p.edit().putString("repo", v).apply()
    var login: String?
        get() = p.getString("login", null)
        set(v) = p.edit().putString("login", v).apply()
    var avatar: String?
        get() = p.getString("avatar", null)
        set(v) = p.edit().putString("avatar", v).apply()
    var autoUpdate: Boolean
        get() = p.getBoolean("autoUpdate", !BuildConfig.FDROID)
        set(v) = p.edit().putBoolean("autoUpdate", v).apply()
    var notify: Boolean
        get() = p.getBoolean("notify", true)
        set(v) = p.edit().putBoolean("notify", v).apply()

    /** The user knows that F-Droid doesn't check the apps of a store, and wants to install them */
    var agreed: Boolean
        get() = p.getBoolean("agreed", !BuildConfig.FDROID)
        set(v) = p.edit().putBoolean("agreed", v).apply()

    /** A Relevance server of the user's own */
    var site: String?
        get() = p.getString("site", null)
        set(v) = p.edit().putString("site", v).apply()

    /** null follows the phone */
    var dark: Boolean?
        get() = if (p.contains("dark")) p.getBoolean("dark", false) else null
        set(v) = p.edit().apply { if (v == null) remove("dark") else putBoolean("dark", v) }.apply()

    /** What the user was told about already */
    var told: Set<String>
        get() = p.getStringSet("told", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("told", v).apply()

    /** The version of this app the user was told about */
    var toldSelf: String?
        get() = p.getString("toldSelf", null)
        set(v) = p.edit().putString("toldSelf", v).apply()

    /** The secret half of a sign-in that is under way */
    var verifier: String?
        get() = p.getString("verifier", null)
        set(v) = p.edit().putString("verifier", v).apply()

    var snapshot: Snapshot?
        get() = runCatching { json.decodeFromString<Snapshot>(file.readText()) }.getOrNull()?.takeIf { it.repo == repo }
        set(v) {
            if (v == null) file.delete() else {
                val part = File(context.filesDir, "store.json.part")
                part.writeText(json.encodeToString(Snapshot.serializer(), v))
                part.renameTo(file)
            }
        }

    var token: String?
        get() = p.getString("token", null)?.let { s ->
            runCatching {
                val b = Base64.decode(s, Base64.NO_WRAP)
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
                String(c.doFinal(b, 12, b.size - 12))
            }.getOrNull()
        }
        set(v) {
            if (v == null) p.edit().remove("token").apply() else {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.ENCRYPT_MODE, key())
                p.edit().putString("token", Base64.encodeToString(c.iv + c.doFinal(v.toByteArray()), Base64.NO_WRAP)).apply()
            }
        }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("token", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder("token", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }
}
