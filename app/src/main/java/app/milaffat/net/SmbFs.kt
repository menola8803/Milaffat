package app.milaffat.net

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Windows-delning / NAS via SMB 2/3. Sökvägen börjar med utdelningens namn. */
class SmbFs(conn: RemoteConn) : RemoteFs {
    private val client = SMBClient(
        SmbConfig.builder()
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build(),
    )
    private val connection: Connection
    private val session: Session
    private val share: DiskShare
    private val base: String

    init {
        val parts = RemotePath.clean(conn.path)
        val shareName = parts.substringBefore('/')
        if (shareName.isEmpty()) throw RemoteException("Ange utdelningens namn, t.ex. \"share\"")
        base = parts.substringAfter('/', "")
        connection = client.connect(conn.host, conn.port)
        try {
            val user = conn.user.substringAfter('\\')
            val domain = if ('\\' in conn.user) conn.user.substringBefore('\\') else ""
            val auth = if (conn.user.isEmpty()) AuthenticationContext.guest()
            else AuthenticationContext(user, conn.password.toCharArray(), domain)
            session = connection.authenticate(auth)
            share = session.connectShare(shareName) as? DiskShare
                ?: throw RemoteException("\"$shareName\" är ingen filutdelning")
        } catch (e: Exception) {
            runCatching { connection.close() }
            runCatching { client.close() }
            throw e
        }
    }

    private fun full(path: String) = RemotePath.join(base, path).replace('/', '\\')

    override fun list(path: String): List<RemoteEntry> =
        share.list(full(path)).filter { it.fileName != "." && it.fileName != ".." }.map {
            val dir = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
            RemoteEntry(
                name = it.fileName,
                path = RemotePath.join(path, it.fileName),
                isDir = dir,
                size = if (dir) 0 else it.endOfFile,
                modified = it.lastWriteTime.toEpochMillis(),
            )
        }

    override fun download(path: String, out: OutputStream) {
        share.openFile(
            full(path), EnumSet.of(AccessMask.GENERIC_READ), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null,
        ).use { f -> f.inputStream.use { it.copyTo(out, 256 * 1024) } }
    }

    override fun upload(input: InputStream, size: Long, path: String) {
        share.openFile(
            full(path), EnumSet.of(AccessMask.GENERIC_WRITE), null,
            SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OVERWRITE_IF, null,
        ).use { f -> f.outputStream.use { input.copyTo(it, 256 * 1024) } }
    }

    override fun mkdir(path: String) = share.mkdir(full(path))

    override fun delete(path: String, isDir: Boolean) {
        if (isDir) share.rmdir(full(path), true) else share.rm(full(path))
    }

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }
}
