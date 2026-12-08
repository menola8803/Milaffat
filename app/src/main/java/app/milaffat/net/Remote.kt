package app.milaffat.net

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Typ av fjärranslutning. */
enum class Proto(val label: String, val defaultPort: Int, val group: Group) {
    SMB("SMB", 445, Group.LAN),
    SFTP("SFTP", 22, Group.SERVER),
    FTP("FTP", 21, Group.SERVER),
    FTPS("FTPS", 21, Group.SERVER),
    WEBDAV("WebDAV", 80, Group.CLOUD),
    WEBDAVS("WebDAV (https)", 443, Group.CLOUD),
    GDRIVE("Google Drive", 443, Group.CLOUD);

    enum class Group { LAN, SERVER, CLOUD }
}

/** En sparad anslutning. Lösenordet sparas krypterat av [ConnStore]. */
data class RemoteConn(
    val id: String,
    val name: String,
    val proto: Proto,
    val host: String,
    val port: Int = proto.defaultPort,
    /** SMB: "utdelning/undermapp". Övriga: startmapp (tom = hemmapp). */
    val path: String = "",
    val user: String = "",
    val password: String = "",
    /** SFTP: fingeravtryck för serverns nyckel, sparas första gången. */
    val hostKey: String = "",
) {
    val subtitle: String get() = "${proto.label} · $host" + if (port != proto.defaultPort) ":$port" else ""
}

data class RemoteEntry(
    val name: String,
    /** Sökväg relativt anslutningens rot, med "/" mellan delarna. */
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
) {
    val extension: String get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
}

/** Gemensamt gränssnitt för SMB, SFTP, FTP och WebDAV. Alla anrop blockerar: kör på IO-tråd. */
interface RemoteFs : AutoCloseable {
    fun list(path: String): List<RemoteEntry>
    fun download(path: String, out: OutputStream)
    fun upload(input: InputStream, size: Long, path: String)
    fun mkdir(path: String)
    fun delete(path: String, isDir: Boolean)

    fun download(path: String, target: File) = target.outputStream().use { download(path, it) }

    companion object {
        /** Ansluter. [onHostKey] anropas med nytt fingeravtryck första gången (SFTP). */
        fun connect(conn: RemoteConn, onHostKey: (String) -> Unit = {}): RemoteFs = when (conn.proto) {
            Proto.SMB -> SmbFs(conn)
            Proto.SFTP -> SftpFs(conn, onHostKey)
            Proto.FTP, Proto.FTPS -> FtpFs(conn)
            Proto.WEBDAV, Proto.WEBDAVS -> WebDavFs(conn)
            Proto.GDRIVE -> DriveFs(conn)
        }
    }
}

object RemotePath {
    fun clean(p: String): String = p.split('/', '\\').filter { it.isNotEmpty() && it != "." }.joinToString("/")
    fun join(a: String, b: String): String = clean("$a/$b")
    fun parent(p: String): String = clean(p).substringBeforeLast('/', "")
    fun name(p: String): String = clean(p).substringAfterLast('/')

    /** Kontrollera att ett namn inte kan ta sig ut ur mappen. */
    fun isSafeName(n: String) = n.isNotBlank() && n != "." && n != ".." && '/' !in n && '\\' !in n
}

/** Fel som visas för användaren. */
class RemoteException(message: String, cause: Throwable? = null) : Exception(message, cause)
