package app.milaffat.net

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration

/** FTP och FTPS (explicit TLS). */
class FtpFs(conn: RemoteConn) : RemoteFs {
    private val ftp: FTPClient = if (conn.proto == Proto.FTPS) FTPSClient(false) else FTPClient()
    private val base: String

    init {
        ftp.connectTimeout = 15_000
        ftp.setDataTimeout(Duration.ofSeconds(60))
        ftp.controlEncoding = "UTF-8"
        ftp.autodetectUTF8 = true
        try {
            ftp.connect(conn.host, conn.port)
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw RemoteException("Servern svarade: ${ftp.replyString.trim()}")
            val user = conn.user.ifEmpty { "anonymous" }
            val pass = if (conn.user.isEmpty()) "milaffat@" else conn.password
            if (!ftp.login(user, pass)) throw RemoteException("Fel användarnamn eller lösenord")
            (ftp as? FTPSClient)?.let { it.execPBSZ(0); it.execPROT("P") }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            base = RemotePath.clean(conn.path).let { p -> if (p.isEmpty()) ftp.printWorkingDirectory() ?: "/" else "/$p" }
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw e
        }
    }

    private fun full(path: String): String {
        val p = RemotePath.clean(path)
        return if (p.isEmpty()) base else base.trimEnd('/') + "/" + p
    }

    private fun check(ok: Boolean) {
        if (!ok) throw IOException(ftp.replyString?.trim() ?: "FTP-fel")
    }

    override fun list(path: String): List<RemoteEntry> {
        val files = ftp.listFiles(full(path)) ?: emptyArray()
        if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException(ftp.replyString.trim())
        return files.filterNotNull().filter { it.name != "." && it.name != ".." }.map {
            RemoteEntry(
                it.name, RemotePath.join(path, it.name), it.isDirectory,
                if (it.isDirectory) 0 else it.size, it.timestamp?.timeInMillis ?: 0L,
            )
        }
    }

    override fun download(path: String, out: OutputStream) = check(ftp.retrieveFile(full(path), out))

    override fun upload(input: InputStream, size: Long, path: String) = check(ftp.storeFile(full(path), input))

    override fun mkdir(path: String) = check(ftp.makeDirectory(full(path)))

    override fun delete(path: String, isDir: Boolean) {
        if (isDir) {
            list(path).forEach { delete(it.path, it.isDir) }
            check(ftp.removeDirectory(full(path)))
        } else {
            check(ftp.deleteFile(full(path)))
        }
    }

    override fun close() {
        runCatching { ftp.logout() }
        runCatching { ftp.disconnect() }
    }
}
