package app.milaffat

import app.milaffat.net.Proto
import app.milaffat.net.RemoteConn
import app.milaffat.net.RemotePath
import app.milaffat.net.WebDavFs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteTest {
    @Test fun pathHelpers() {
        assertEquals("a/b", RemotePath.clean("/a//b/"))
        assertEquals("a/b", RemotePath.clean("a\\b"))
        assertEquals("a/b/c", RemotePath.join("a/b", "c"))
        assertEquals("c", RemotePath.join("", "c"))
        assertEquals("a", RemotePath.parent("a/b"))
        assertEquals("", RemotePath.parent("a"))
        assertEquals("b", RemotePath.name("a/b"))
        assertTrue(RemotePath.isSafeName("Ny mapp"))
        assertFalse(RemotePath.isSafeName(".."))
        assertFalse(RemotePath.isSafeName("a/b"))
        assertFalse(RemotePath.isSafeName(" "))
    }

    @Test fun subtitleShowsPortOnlyWhenNotDefault() {
        assertEquals("SMB · 192.168.1.10", RemoteConn("1", "NAS", Proto.SMB, "192.168.1.10").subtitle)
        assertEquals("SFTP · dev.local:2222", RemoteConn("2", "Dev", Proto.SFTP, "dev.local", 2222).subtitle)
    }

    @Test fun parsesNextcloudStylePropfind() {
        val xml = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns" xmlns:oc="http://owncloud.org/ns">
 <d:response>
  <d:href>/remote.php/dav/files/anna/Foton/</d:href>
  <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype><d:getlastmodified>Mon, 07 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
 <d:response>
  <d:href>/remote.php/dav/files/anna/Foton/Semester%202026/</d:href>
  <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
  <d:propstat><d:prop><d:getcontentlength/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
 </d:response>
 <d:response>
  <d:href>http://moln.hem.se/remote.php/dav/files/anna/Foton/bild%20%C3%A5.jpg</d:href>
  <d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12345</d:getcontentlength><d:getlastmodified>Mon, 07 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
 <d:response>
  <d:href>/remote.php/dav/files/anna/Foton/c++.txt</d:href>
  <d:propstat><d:prop><d:resourcetype/><d:getcontentlength>3</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
 </d:response>
</d:multistatus>"""
        val list = WebDavFs.parseMultistatus(xml, "/remote.php/dav/files/anna/Foton/")
        assertEquals(listOf("Semester 2026", "bild å.jpg", "c++.txt"), list.map { it.name })
        assertTrue(list[0].isDir)
        assertEquals(0L, list[0].size)
        assertFalse(list[1].isDir)
        assertEquals(12345L, list[1].size)
        assertEquals(1796637600000L, list[1].modified)
        assertEquals(3L, list[2].size)
    }

    @Test(expected = Exception::class)
    fun rejectsDoctype() {
        WebDavFs.parseMultistatus("""<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><d:multistatus xmlns:d="DAV:"/>""", "/")
    }
}
