package app.milaffat

import app.milaffat.fs.Certs
import app.milaffat.ui.files.OpenRouting
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date

/** Visa som certifikat: .p12/.pfx med lösenord, .cer/.crt (DER) och .pem. */
class CertsTest {
    private val bc = BouncyCastleProvider()
    private val from = Date(System.currentTimeMillis() - 86_400_000L)
    private val to = Date(System.currentTimeMillis() + 365L * 86_400_000L)

    private fun cert(): Pair<X509Certificate, java.security.PrivateKey> {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val name = X500Name("CN=Menola Test,O=Milaffat,C=SE")
        val b = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(0x1234ABCD), from, to, name, kp.public)
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(kp.private)
        return JcaX509CertificateConverter().setProvider(bc).getCertificate(b.build(signer)) to kp.private
    }

    @Test fun derAndPem() {
        val (c, _) = cert()
        val pem = "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(c.encoded) + "\n-----END CERTIFICATE-----\n"
        for ((bytes, ext) in listOf(c.encoded to "cer", c.encoded to "crt", pem.toByteArray() to "pem")) {
            val info = Certs.read(bytes, ext).single()
            assertTrue(ext, info.subject.contains("CN=Menola Test"))
            assertTrue(info.selfSigned)
            assertEquals("1234ABCD", info.serial)
            assertTrue(info.keyInfo.startsWith("RSA 2048"))
            assertTrue(info.validAt(System.currentTimeMillis()))
            assertFalse(info.validAt(to.time + 1000))
            assertEquals(32 * 3 - 1, info.sha256.length)
        }
    }

    @Test fun p12NeedsPassword() {
        val (c, key) = cert()
        val ks = KeyStore.getInstance("PKCS12", bc).apply { load(null, null) }
        ks.setKeyEntry("min nyckel", key, "Kanel-7429!".toCharArray(), arrayOf(c))
        val bytes = ByteArrayOutputStream().also { ks.store(it, "Kanel-7429!".toCharArray()) }.toByteArray()
        try { Certs.read(bytes, "p12"); fail() } catch (e: Certs.PasswordException) { assertFalse(e.wrong) }
        try { Certs.read(bytes, "pfx", "fel".toCharArray()); fail() } catch (e: Certs.PasswordException) { assertTrue(e.wrong) }
        val info = Certs.read(bytes, "p12", "Kanel-7429!".toCharArray()).single()
        assertTrue(info.subject.contains("O=Milaffat"))
        assertTrue(info.hasPrivateKey)
        assertEquals("min nyckel", info.alias)
    }

    @Test fun notACertificate() {
        try { Certs.read("inget certifikat".toByteArray(), "pem"); fail() } catch (e: IOException) { assertFalse(e is Certs.PasswordException) }
    }

    @Test fun unknownFileTypes() {
        val known = mapOf("pdf" to "application/pdf", "jpg" to "image/jpeg")
        assertTrue(OpenRouting.unknown("") { known[it] })
        assertTrue(OpenRouting.unknown("xyz") { known[it] })
        assertFalse(OpenRouting.unknown("PDF") { known[it] })
        assertTrue(Certs.isCert("P12") && Certs.isCert("pem") && !Certs.isCert("pdf"))
    }
}
