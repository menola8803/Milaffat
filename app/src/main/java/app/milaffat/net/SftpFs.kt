package app.milaffat.net

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.SecurityUtils
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.InputStream
import java.io.OutputStream
import java.security.PublicKey
import java.security.Security
import java.util.EnumSet

/** SSH/SFTP. Serverns nyckel sparas första gången och kontrolleras sedan varje gång. */
class SftpFs(conn: RemoteConn, onHostKey: (String) -> Unit) : RemoteFs {
    private val ssh: SSHClient
    private val sftp: SFTPClient
    private val base: String

    init {
        ensureBouncyCastle()
        ssh = SSHClient()
        ssh.connectTimeout = 15_000
        ssh.timeout = 30_000
        ssh.addHostKeyVerifier(object : HostKeyVerifier {
            override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                val fp = SecurityUtils.getFingerprint(key)
                if (conn.hostKey.isEmpty()) {
                    onHostKey(fp)
                    return true
                }
                return fp == conn.hostKey
            }

            override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
        })
        try {
            ssh.connect(conn.host, conn.port)
        } catch (e: net.schmizz.sshj.transport.TransportException) {
            runCatching { ssh.close() }
            if (e.message?.contains("verify", true) == true) {
                throw RemoteException("Serverns nyckel har ändrats. Ta bort och lägg till anslutningen igen om du litar på servern.", e)
            }
            throw e
        }
        try {
            ssh.authPassword(conn.user, conn.password)
            sftp = ssh.newSFTPClient()
            base = RemotePath.clean(conn.path).let { p ->
                if (p.isEmpty() && !conn.path.startsWith("/")) sftp.canonicalize(".") else "/$p"
            }
        } catch (e: Exception) {
            runCatching { ssh.close() }
            throw e
        }
    }

    private fun full(path: String): String {
        val p = RemotePath.clean(path)
        return if (p.isEmpty()) base else base.trimEnd('/') + "/" + p
    }

    override fun list(path: String): List<RemoteEntry> =
        sftp.ls(full(path)).filter { it.name != "." && it.name != ".." }.map {
            val a = it.attributes
            val dir = a.type == FileMode.Type.DIRECTORY
            RemoteEntry(it.name, RemotePath.join(path, it.name), dir, if (dir) 0 else a.size, a.mtime * 1000)
        }

    override fun download(path: String, out: OutputStream) {
        sftp.open(full(path)).use { rf ->
            rf.RemoteFileInputStream().use { it.copyTo(out, 32 * 1024) }
        }
    }

    override fun upload(input: InputStream, size: Long, path: String) {
        sftp.open(full(path), EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)).use { rf ->
            // Högst 32 KB per skrivning: OpenSSH stänger anslutningen om ett paket är större än 256 KB
            rf.RemoteFileOutputStream().use { input.copyTo(it, 32 * 1024) }
        }
    }

    override fun mkdir(path: String) = sftp.mkdir(full(path))

    override fun delete(path: String, isDir: Boolean) {
        if (isDir) {
            list(path).forEach { delete(it.path, it.isDir) }
            sftp.rmdir(full(path))
        } else {
            sftp.rm(full(path))
        }
    }

    override fun close() {
        runCatching { sftp.close() }
        runCatching { ssh.disconnect() }
        runCatching { ssh.close() }
    }

    companion object {
        @Volatile private var bcReady = false

        /** Android har en avskalad BouncyCastle. Byt till den fulla som SSH behöver. */
        fun ensureBouncyCastle() {
            if (bcReady) return
            synchronized(this) {
                if (bcReady) return
                Security.removeProvider("BC")
                Security.addProvider(BouncyCastleProvider())
                bcReady = true
            }
        }
    }
}
