package app.milaffat.backup

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import java.io.File
import java.util.UUID

/** En disk som är inkopplad: telefonens minne, SD-kort, USB-minne eller SSD (via OTG). */
data class Disk(
    val path: String,
    /** Volymens id (serienummer för filsystemet), t.ex. "1A2B-3C4D". Null för telefonens minne. */
    val uuid: String?,
    val label: String,
    val total: Long,
    val free: Long,
    val removable: Boolean,
)

/** Vilken disk ett backupjobb hör till. */
data class DiskRef(val uuid: String, val size: Long, val marker: String, val label: String) {
    val isSet: Boolean get() = uuid.isNotEmpty() || marker.isNotEmpty()
}

sealed interface DiskMatch {
    data class Found(val disk: Disk) : DiskMatch
    /** En annan disk sitter i: kör inte backupen dit. */
    data class Other(val disk: Disk) : DiskMatch
    data object Missing : DiskMatch
}

object DiskMatcher {
    /** Samma storlek om skillnaden är högst 3 % (filsystemet kan räkna lite olika). */
    fun sameSize(a: Long, b: Long): Boolean = a <= 0 || b <= 0 || kotlin.math.abs(a - b) <= maxOf(a, b) * 3 / 100

    /**
     * Hitta jobbets disk bland de inkopplade: på märkfilen, eller (utan märkfil) på id och storlek.
     * Sitter en annan löstagbar disk i blir svaret [DiskMatch.Other].
     */
    fun match(ref: DiskRef, disks: List<Disk>, markerOf: (Disk) -> String?): DiskMatch {
        val removable = disks.filter { it.removable }
        if (ref.marker.isNotEmpty()) removable.firstOrNull { markerOf(it) == ref.marker }?.let { return DiskMatch.Found(it) }
        // Har jobbet en märkfil måste den finnas: saknas den är kortet formaterat eller ett annat kort.
        // Id och storlek används bara för diskar där märkfilen inte gick att skriva.
        if (ref.marker.isEmpty()) removable.firstOrNull { d ->
            d.uuid != null && d.uuid.equals(ref.uuid, ignoreCase = true) && sameSize(d.total, ref.size)
        }?.let { return DiskMatch.Found(it) }
        return removable.firstOrNull()?.let { DiskMatch.Other(it) } ?: DiskMatch.Missing
    }
}

/** Läser vilka diskar som sitter i, och märkfilen som känner igen en disk. */
object Disks {
    const val MARKER = ".milaffat-disk"

    /** För tester: ersätt listan med diskar. */
    @Volatile var override: (() -> List<Disk>)? = null

    fun list(ctx: Context): List<Disk> {
        override?.let { return it() }
        val sm = ctx.getSystemService(StorageManager::class.java) ?: return emptyList()
        return sm.storageVolumes.mapNotNull { v ->
            if (v.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
            val dir = when {
                Build.VERSION.SDK_INT >= 30 -> v.directory
                v.isPrimary -> Environment.getExternalStorageDirectory()
                v.uuid != null -> File("/storage/${v.uuid}")
                else -> null
            } ?: return@mapNotNull null
            val (total, free) = runCatching { StatFs(dir.path).let { it.totalBytes to it.availableBytes } }.getOrDefault(0L to 0L)
            Disk(dir.path, v.uuid, v.getDescription(ctx) ?: dir.name, total, free, v.isRemovable && !v.isPrimary)
        }
    }

    fun primary(ctx: Context): Disk? = list(ctx).firstOrNull { !it.removable }

    /** Disken som sökvägen ligger på (den längsta som passar). */
    fun diskFor(disks: List<Disk>, path: String): Disk? =
        disks.filter { path == it.path || path.startsWith(it.path.trimEnd('/') + "/") }.maxByOrNull { it.path.length }

    fun readMarker(d: Disk): String? = runCatching { File(d.path, MARKER).takeIf { it.isFile }?.readText()?.trim()?.ifEmpty { null } }.getOrNull()

    /** Läser märkfilen, eller skapar en om den saknas. Returnerar "" om disken inte går att skriva till. */
    fun ensureMarker(d: Disk): String = readMarker(d) ?: runCatching {
        val id = UUID.randomUUID().toString()
        File(d.path, MARKER).writeText(id)
        id
    }.getOrDefault("")

    fun refFor(d: Disk): DiskRef = DiskRef(d.uuid ?: "", d.total, ensureMarker(d), d.label)

    fun match(ctx: Context, ref: DiskRef): DiskMatch = DiskMatcher.match(ref, list(ctx), ::readMarker)
}
