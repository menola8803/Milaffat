package app.milaffat.ui.viewer

enum class ViewerKind { IMAGE, PDF, TEXT, VIDEO, DOCX }

object Viewers {
    val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif")
    val textExt = setOf(
        "txt", "md", "json", "xml", "yaml", "yml", "ini", "conf", "cfg", "log", "csv", "properties",
        "toml", "sh", "kt", "kts", "java", "js", "ts", "html", "htm", "css", "py", "gradle", "srt", "vtt", "nfo",
    )

    fun kindFor(extension: String): ViewerKind? = when (extension.lowercase()) {
        in imageExt -> ViewerKind.IMAGE
        "pdf" -> ViewerKind.PDF
        "docx" -> ViewerKind.DOCX
        in textExt -> ViewerKind.TEXT
        in app.milaffat.media.MediaFormats.video -> ViewerKind.VIDEO
        else -> null
    }

    fun isImageOrVideo(extension: String) =
        extension in imageExt || extension in setOf("mp4", "mkv", "webm", "mov", "3gp", "avi")
}
