package app.milaffat

import androidx.compose.ui.test.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.TestSupport.waitForText
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date

/** .p12 och .cer: val, lösenord och certifikatets uppgifter. Okänd filtyp: öppna som text. */
@RunWith(AndroidJUnit4::class)
class CertOpenUiTest : UiTestBase("MilaffatCert") {

    private fun makeFiles(d: File) {
        val bc = BouncyCastleProvider()
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val name = X500Name("CN=Menola Test,O=Milaffat,C=SE")
        val cert = JcaX509CertificateConverter().setProvider(bc).getCertificate(
            JcaX509v3CertificateBuilder(
                name, BigInteger.TEN, Date(System.currentTimeMillis() - 86_400_000L),
                Date(System.currentTimeMillis() + 365L * 86_400_000L), name, kp.public,
            ).build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private)),
        )
        val ks = KeyStore.getInstance("PKCS12", bc).apply { load(null, null) }
        ks.setKeyEntry("nyckel", kp.private, "Kanel-7429!".toCharArray(), arrayOf(cert))
        File(d, "legitimation.p12").outputStream().use { ks.store(it, "Kanel-7429!".toCharArray()) }
        File(d, "server.cer").writeBytes(cert.encoded)
        File(d, "anteckning.qqq").writeText("Okänd filtyp men vanlig text")
    }

    @Test fun p12AsksPasswordThenShowsCertificate() {
        start { makeFiles(it) }
        openFolder()
        tapFile("legitimation.p12")
        waitTag("open_choice")
        TestSupport.shot(rule, "78-val-p12")
        rule.onNodeWithTag("open_cert").performClick()
        waitTag("arc_unlock_pw")
        rule.onNodeWithTag("arc_unlock_pw").performTextInput("fel")
        rule.onNodeWithTag("arc_unlock").performClick()
        rule.waitForText(s(R.string.arc_wrong_password), timeout = 10_000)
        rule.onNodeWithTag("arc_unlock_pw").performTextClearance()
        rule.onNodeWithTag("arc_unlock_pw").performTextInput("Kanel-7429!")
        rule.onNodeWithTag("arc_unlock").performClick()
        waitTag("cert_subject_0", timeout = 15_000)
        rule.onNodeWithTag("cert_subject_0").assertTextContains("CN=Menola Test", substring = true)
        rule.onNodeWithTag("cert_valid_0").assertTextContains(s(R.string.cert_valid_now), substring = true)
        rule.onNodeWithTag("cert_key_0").assertTextContains(s(R.string.cert_has_private_key), substring = true)
        TestSupport.shot(rule, "79-certifikat")
    }

    @Test fun cerAndUnknownFile() {
        start { makeFiles(it) }
        openFolder()
        tapFile("server.cer")
        waitTag("open_choice")
        rule.waitForIdle()
        rule.onNodeWithTag("open_cert").performClick()
        // Ett tryck medan rutan fortfarande öppnas kan gå förlorat: tryck igen om rutan ligger kvar
        rule.waitUntil(15_000) {
            val left = rule.onAllNodes(hasTestTag("open_cert")).fetchSemanticsNodes().isNotEmpty()
            if (left) runCatching { rule.onNodeWithTag("open_cert").performClick() }
            rule.onAllNodes(hasTestTag("cert_issuer_0")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("cert_issuer_0").assertTextContains(s(R.string.cert_self_signed), substring = true)
        rule.onNode(hasText(s(R.string.action_ok), ignoreCase = true) and hasAnyAncestor(isDialog())).performClick()

        tapFile("anteckning.qqq")
        waitTag("open_choice")
        // För okända filer: text först, certifikat sist
        val tags = rule.onAllNodes(hasTestTag("open_text") or hasTestTag("open_other") or hasTestTag("open_cert"))
            .fetchSemanticsNodes().sortedBy { it.boundsInRoot.top }
            .map { it.config[androidx.compose.ui.semantics.SemanticsProperties.TestTag] }
        assertTrue(tags.toString(), tags == listOf("open_text", "open_other", "open_cert"))
        TestSupport.shot(rule, "80-val-okand-fil")
        rule.onNodeWithTag("open_text").performClick()
        rule.waitForText("Okänd filtyp men vanlig text", substring = true, timeout = 10_000)
    }
}
