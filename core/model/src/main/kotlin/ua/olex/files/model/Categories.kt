package ua.olex.files.model

enum class Category(val label: String) { Images("Images"), Video("Video"), Audio("Audio"), Documents("Documents"), Apks("APKs"), Archives("Archives"), Other("Other") }

object Categories {
    private val table: Map<String, Category> = buildMap {
        for (e in listOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "avif", "bmp", "svg", "raw", "dng", "tiff")) put(e, Category.Images)
        for (e in listOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts", "flv", "wmv")) put(e, Category.Video)
        for (e in listOf("mp3", "flac", "ogg", "opus", "m4a", "wav", "aac", "wma", "mid", "amr")) put(e, Category.Audio)
        for (e in listOf("pdf", "doc", "docx", "odt", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "txt", "md", "rtf", "epub", "fb2", "csv", "json", "xml", "html", "htm")) put(e, Category.Documents)
        for (e in listOf("apk", "apks", "xapk", "apkm")) put(e, Category.Apks)
        for (e in listOf("zip", "7z", "rar", "tar", "gz", "bz2", "xz", "tgz", "zst", "iso")) put(e, Category.Archives)
    }

    fun of(name: String): Category = table[Paths.extension(name)] ?: Category.Other
}
