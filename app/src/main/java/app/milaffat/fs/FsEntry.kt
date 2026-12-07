package app.milaffat.fs

import java.io.File

data class FsEntry(
    val path: String,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
    val folderCount: Int = 0,
    val fileCount: Int = 0,
) {
    val file: File get() = File(path)
    val hidden: Boolean get() = name.startsWith(".")
    val extension: String
        get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
}

enum class RootKind { INTERNAL, SD, USB }

data class StorageRoot(
    val path: String,
    val label: String,
    val kind: RootKind,
    val total: Long,
    val free: Long,
)
