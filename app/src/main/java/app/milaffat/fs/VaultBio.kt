package app.milaffat.fs

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Fingeravtryck för valvet: huvudnyckeln sparas krypterad med en nyckel i Android Keystore
 * som bara går att använda direkt efter ett godkänt fingeravtryck.
 */
object VaultBio {
    private const val ALIAS = "milaffat-vault-bio"
    private const val PREFS = "vault"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun available(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun enabled(ctx: Context): Boolean = prefs(ctx).contains("key")

    fun disable(ctx: Context) {
        prefs(ctx).edit().remove("key").remove("iv").apply()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) }
    }

    private fun newKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(b.build())
        return gen.generateKey()
    }

    private fun existingKey(): SecretKey? =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(ALIAS, null) as? SecretKey

    private fun prompt(
        activity: FragmentActivity,
        title: String,
        cancel: String,
        cipher: Cipher,
        onResult: (Cipher?) -> Unit,
    ) {
        val p = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onResult(result.cryptoObject?.cipher)
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(null)
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText(cancel)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .build()
        p.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    /** Sparar huvudnyckeln bakom fingeravtryck. */
    fun enable(activity: FragmentActivity, master: ByteArray, title: String, cancel: String, onDone: (Boolean) -> Unit) {
        val cipher = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, newKey()) }
        } catch (e: Exception) {
            master.fill(0); onDone(false); return
        }
        prompt(activity, title, cancel, cipher) { c ->
            val ok = c != null && runCatching {
                val enc = c.doFinal(master)
                prefs(activity).edit()
                    .putString("key", Base64.encodeToString(enc, Base64.NO_WRAP))
                    .putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
                    .apply()
            }.isSuccess
            master.fill(0)
            onDone(ok)
        }
    }

    /** Ber om fingeravtryck och ger tillbaka huvudnyckeln, eller null. */
    fun unlock(activity: FragmentActivity, title: String, cancel: String, onKey: (ByteArray?) -> Unit) {
        val pr = prefs(activity)
        val enc = pr.getString("key", null)
        val iv = pr.getString("iv", null)
        if (enc == null || iv == null) { onKey(null); return }
        val cipher = try {
            val key = existingKey() ?: run { disable(activity); onKey(null); return }
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            // Nya fingeravtryck har lagts till: kräv lösenordet igen
            disable(activity); onKey(null); return
        } catch (e: Exception) {
            onKey(null); return
        }
        prompt(activity, title, cancel, cipher) { c ->
            onKey(c?.let { runCatching { it.doFinal(Base64.decode(enc, Base64.NO_WRAP)) }.getOrNull() })
        }
    }
}
