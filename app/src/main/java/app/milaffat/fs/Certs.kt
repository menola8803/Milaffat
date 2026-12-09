package app.milaffat.fs

import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import javax.security.auth.x500.X500Principal

/** Det som visas för ett certifikat. */
data class CertInfo(
    val subject: String,
    val issuer: String,
    val notBefore: Long,
    val notAfter: Long,
    val serial: String,
    val keyInfo: String,
    val sha256: String,
    val selfSigned: Boolean,
    val alias: String? = null,
    val hasPrivateKey: Boolean = false,
) {
    fun validAt(now: Long) = now in notBefore..notAfter
}

/** Läs certifikat ur .p12/.pfx (med lösenord), .cer/.crt/.der och .pem. */
object Certs {
    val certExt = setOf("p12", "pfx", "cer", "crt", "der", "pem")
    private val keystoreExt = setOf("p12", "pfx")

    fun isCert(ext: String) = ext.lowercase() in certExt
    fun needsPassword(ext: String) = ext.lowercase() in keystoreExt

    /** Fel lösenord eller lösenord saknas för en .p12/.pfx. */
    class PasswordException(val wrong: Boolean) : IOException("Lösenord")

    fun read(file: File, password: CharArray? = null): List<CertInfo> = read(file.readBytes(), file.extension, password)

    fun read(bytes: ByteArray, ext: String, password: CharArray? = null): List<CertInfo> {
        if (needsPassword(ext) || looksLikePkcs12(bytes)) {
            if (password == null) throw PasswordException(false)
            val ks = KeyStore.getInstance("PKCS12", BouncyCastleProvider())
            try {
                ks.load(ByteArrayInputStream(bytes), password)
            } catch (e: IOException) {
                throw PasswordException(true)
            }
            val out = mutableListOf<CertInfo>()
            for (alias in ks.aliases().toList()) {
                val key = ks.isKeyEntry(alias)
                val chain = ks.getCertificateChain(alias)?.toList() ?: listOfNotNull(ks.getCertificate(alias))
                chain.filterIsInstance<X509Certificate>().forEachIndexed { i, c ->
                    out += info(c).copy(alias = alias, hasPrivateKey = key && i == 0)
                }
            }
            if (out.isEmpty()) throw IOException("Inga certifikat i filen")
            return out
        }
        val certs = runCatching {
            CertificateFactory.getInstance("X.509").generateCertificates(ByteArrayInputStream(bytes)).filterIsInstance<X509Certificate>()
        }.getOrDefault(emptyList())
        if (certs.isEmpty()) throw IOException("Inga certifikat i filen")
        return certs.map { info(it) }
    }

    /** PKCS#12 börjar med en ASN.1 SEQUENCE följt av version 3 (INTEGER 3). */
    private fun looksLikePkcs12(b: ByteArray): Boolean {
        if (b.size < 8 || b[0] != 0x30.toByte()) return false
        val lenBytes = if (b[1].toInt() and 0x80 != 0) (b[1].toInt() and 0x7f) else 0
        val i = 2 + lenBytes
        return i + 2 < b.size && b[i] == 0x02.toByte() && b[i + 1] == 0x01.toByte() && b[i + 2] == 0x03.toByte()
    }

    fun info(c: X509Certificate): CertInfo {
        val key = c.publicKey
        val keyInfo = when (key) {
            is RSAPublicKey -> "RSA ${key.modulus.bitLength()} bit"
            is ECPublicKey -> "EC ${key.params.curve.field.fieldSize} bit"
            else -> key.algorithm
        }
        val sha = MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString(":") { "%02X".format(it) }
        return CertInfo(
            subject = c.subjectX500Principal.getName(X500Principal.RFC2253),
            issuer = c.issuerX500Principal.getName(X500Principal.RFC2253),
            notBefore = c.notBefore.time,
            notAfter = c.notAfter.time,
            serial = c.serialNumber.toString(16).uppercase(),
            keyInfo = "$keyInfo · ${c.sigAlgName}",
            sha256 = sha,
            selfSigned = c.subjectX500Principal == c.issuerX500Principal,
        )
    }
}
