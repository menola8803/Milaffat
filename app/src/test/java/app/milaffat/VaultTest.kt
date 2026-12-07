package app.milaffat

import app.milaffat.fs.Vault
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.random.Random

class VaultTest {
    @get:Rule val tmp = TemporaryFolder()
    private val pw = "Kanel-7429!"
    private fun vault() = Vault(File(tmp.root, "valv"), iterations = 1000)

    @Test fun createLockUnlock() {
        val v = vault()
        assertFalse(v.exists)
        v.create(pw.toCharArray())
        assertTrue(v.exists && v.unlocked)
        v.lock()
        assertFalse(v.unlocked)
        val v2 = vault()
        assertFalse(v2.unlock("fel".toCharArray()))
        assertFalse(v2.unlocked)
        assertTrue(v2.unlock(pw.toCharArray()))
        assertTrue(v2.items().isEmpty())
    }

    @Test fun addMoveRestoreSizes() = runBlocking {
        val v = vault().apply { create(pw.toCharArray()) }
        val src = File(tmp.root, "hem").apply { mkdirs() }
        // Storlekar runt bitgränsen 64 KB
        val sizes = listOf(0, 1, Vault.CHUNK - 1, Vault.CHUNK, Vault.CHUNK + 1, 3 * Vault.CHUNK + 77)
        val data = sizes.mapIndexed { i, n -> "f$i.bin" to Random(i).nextBytes(n) }
        for ((name, bytes) in data) File(src, name).writeBytes(bytes)
        for ((name, _) in data) v.add(File(src, name), move = true)
        for ((name, _) in data) assertFalse(File(src, name).exists())
        assertEquals(data.size, v.items().size)

        // Inget av innehållet syns i klartext på disken
        val big = data.last().second
        for (f in v.dir.listFiles()!!) {
            val raw = f.readBytes()
            assertFalse(String(raw, Charsets.ISO_8859_1).contains("f5.bin"))
            if (big.size > 100) assertFalse(raw.toList().windowed(32).any { it == big.take(32) })
        }

        // Ny instans (som efter omstart) läser listan
        val v2 = vault().apply { assertTrue(unlock(pw.toCharArray())) }
        for ((name, bytes) in data) {
            val item = v2.items().first { it.name == name }
            assertEquals(bytes.size.toLong(), item.size)
            val out = v2.restore(item, src)
            assertArrayEquals(bytes, out.readBytes())
        }
        assertTrue(v2.items().isEmpty())
        assertEquals(listOf("valv.index", "valv.meta"), v2.dir.listFiles()!!.map { it.name }.sorted())
    }

    @Test fun folderKeepsStructure() = runBlocking {
        val v = vault().apply { create(pw.toCharArray()) }
        val folder = File(tmp.root, "Semester/Bilder").apply { mkdirs() }
        File(folder, "a.jpg").writeText("A")
        File(folder.parentFile, "b.txt").writeText("B")
        v.add(folder.parentFile!!, move = true)
        assertFalse(folder.parentFile!!.exists())
        assertEquals(setOf("Semester/Bilder/a.jpg", "Semester/b.txt"), v.items().map { it.name }.toSet())
        val target = File(tmp.root, "tillbaka")
        v.items().forEach { v.restore(it, target) }
        assertEquals("A", File(target, "Semester/Bilder/a.jpg").readText())
        assertEquals("B", File(target, "Semester/b.txt").readText())
    }

    @Test fun tamperingIsDetected() = runBlocking {
        val v = vault().apply { create(pw.toCharArray()) }
        val f = File(tmp.root, "x.bin").apply { writeBytes(Random(1).nextBytes(3 * Vault.CHUNK)) }
        val item = v.add(f, move = false).single()
        val enc = File(v.dir, "${item.id}.mvf")
        // Ändra en byte
        RandomAccessFile(enc, "rw").use { it.seek(Vault.CHUNK + 40L); val b = it.read(); it.seek(Vault.CHUNK + 40L); it.write(b xor 1) }
        try { v.verify(item); fail("ändring syntes inte") } catch (e: IOException) {}
        // Korta av filen efter första biten
        v.delete(item)
        val item2 = v.add(f, move = false).single()
        val enc2 = File(v.dir, "${item2.id}.mvf")
        RandomAccessFile(enc2, "rw").use { it.setLength(13L + 5 + Vault.CHUNK + 16) }
        try { v.verify(item2); fail("avkortning syntes inte") } catch (e: IOException) {}
        assertTrue(f.exists())
    }

    @Test fun changePasswordAndKey() = runBlocking {
        val v = vault().apply { create(pw.toCharArray()) }
        val f = File(tmp.root, "y.txt").apply { writeText("hej") }
        v.add(f, move = true)
        val key = v.masterKey()
        assertFalse(v.changePassword("fel".toCharArray(), "nytt".toCharArray()))
        assertTrue(v.changePassword(pw.toCharArray(), "nytt".toCharArray()))
        val v2 = vault()
        assertFalse(v2.unlock(pw.toCharArray()))
        assertTrue(v2.unlock("nytt".toCharArray()))
        v2.lock()
        assertTrue(v2.unlockWithKey(key))
        assertEquals("hej", v2.open(v2.items().single()).readBytes().toString(Charsets.UTF_8))
        assertFalse(vault().unlockWithKey(ByteArray(32)))
    }
}
