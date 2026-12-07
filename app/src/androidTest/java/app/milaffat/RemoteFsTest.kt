package app.milaffat

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.milaffat.net.ConnStore
import app.milaffat.net.Proto
import app.milaffat.net.RemoteConn
import app.milaffat.net.RemoteFs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

/**
 * Riktiga servrar som workflowen startar i Docker på datorn som kör emulatorn.
 * 10.0.2.2 är den datorn sedd från emulatorn.
 */
object TestServers {
    const val HOST = "10.0.2.2"
    val smb = RemoteConn("t-smb", "SMB", Proto.SMB, HOST, 1445, "share", "test", "pass")
    val sftp = RemoteConn("t-sftp", "SFTP", Proto.SFTP, HOST, 2222, "", "test", "pass")
    val ftp = RemoteConn("t-ftp", "FTP", Proto.FTP, HOST, 2121, "", "test", "pass")
    val webdav = RemoteConn("t-dav", "WebDAV", Proto.WEBDAV, HOST, 8088, "", "test", "pass")
}

@RunWith(AndroidJUnit4::class)
class RemoteFsTest {

    private fun roundTrip(conn: RemoteConn, writable: String = "") {
        RemoteFs.connect(conn).use { fs ->
            val parent = writable
            val dir = (if (parent.isEmpty()) "" else "$parent/") + "mt-${conn.proto.name.lowercase()}-${System.currentTimeMillis()}"
            fs.mkdir(dir)
            assertTrue("mappen syns", fs.list(parent).any { it.isDir && it.path == dir })

            val data = ByteArray(300_000) { (it % 251).toByte() }
            fs.upload(data.inputStream(), data.size.toLong(), "$dir/data.bin")
            val text = "Hej från servern ملفات åäö".toByteArray()
            fs.upload(text.inputStream(), -1, "$dir/text å.txt")
            fs.mkdir("$dir/sub")

            val list = fs.list(dir).associateBy { it.name }
            assertEquals(setOf("data.bin", "text å.txt", "sub"), list.keys)
            assertEquals(300_000L, list.getValue("data.bin").size)
            assertFalse(list.getValue("data.bin").isDir)
            assertTrue(list.getValue("sub").isDir)
            assertEquals("$dir/sub", list.getValue("sub").path)

            val out = ByteArrayOutputStream()
            fs.download("$dir/data.bin", out)
            assertArrayEquals(data, out.toByteArray())
            val out2 = ByteArrayOutputStream()
            fs.download("$dir/text å.txt", out2)
            assertArrayEquals(text, out2.toByteArray())

            fs.delete("$dir/data.bin", false)
            assertFalse(fs.list(dir).any { it.name == "data.bin" })

            // Ta bort mappen med innehåll
            fs.delete(dir, true)
            assertFalse(fs.list(parent).any { it.path == dir })
        }
    }

    @Test fun smb() = roundTrip(TestServers.smb)

    @Test fun sftp() = roundTrip(TestServers.sftp, writable = "upload")

    @Test fun ftp() = roundTrip(TestServers.ftp)

    @Test fun webdav() = roundTrip(TestServers.webdav)

    @Test fun sftpRemembersAndChecksHostKey() {
        var fp: String? = null
        RemoteFs.connect(TestServers.sftp) { fp = it }.close()
        assertNotNull(fp)
        // Rätt nyckel: går bra och frågar inte igen
        var asked = false
        RemoteFs.connect(TestServers.sftp.copy(hostKey = fp!!)) { asked = true }.close()
        assertFalse(asked)
        // Fel nyckel: stoppas
        try {
            RemoteFs.connect(TestServers.sftp.copy(hostKey = "00:11:22")).close()
            fail("ska inte ansluta med fel nyckel")
        } catch (_: Exception) {
        }
    }

    @Test fun wrongPasswordFails() {
        for (c in listOf(TestServers.smb, TestServers.sftp, TestServers.ftp, TestServers.webdav)) {
            try {
                RemoteFs.connect(c.copy(password = "fel")).close()
                fail("${c.proto} ska inte släppa in med fel lösenord")
            } catch (_: Exception) {
            }
        }
    }

    @Test fun passwordsAreStoredEncrypted() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        ConnStore.init(ctx)
        val c = TestServers.sftp.copy(id = "t-store", password = "HemligtLösen123")
        ConnStore.save(c)
        try {
            val raw = ctx.getSharedPreferences("network", 0).getString("conns", "")!!
            assertTrue(raw.contains("t-store"))
            assertFalse("lösenordet får inte sparas i klartext", raw.contains("HemligtLösen123"))
            ConnStore.reload()
            assertEquals("HemligtLösen123", ConnStore.get("t-store")!!.password)
        } finally {
            ConnStore.delete("t-store")
        }
    }
}
