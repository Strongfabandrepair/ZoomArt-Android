package com.example.zoomart.model

import java.io.*
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.*

/** Local checkpoints, recoverable trash and bounded portable archives. All methods run on a worker. */
class ProjectLibrary(private val files: File) {
    private val home = File(files, "project_library").apply { mkdirs() }
    private val trash = File(home, "trash").apply { mkdirs() }

    data class Entry(val file: File, val name: String, val recovery: Boolean = false)

    data class CleanupReport(
        val removedFiles: Int,
        val removedDirs: Int,
        val reclaimedBytes: Long,
    )

    fun entries(deleted: Boolean = false): List<Entry> {
        val owned = (if (deleted) trash else home).listFiles().orEmpty().filter { it.extension == "json" }
            .map { Entry(it, File(it.path + ".name").takeIf { n -> n.isFile }?.readText()?.take(80) ?: "Untitled drawing") }
        val backups = if (deleted) emptyList() else File(files, "project_backups").listFiles().orEmpty()
            .filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".bak")) }
            .map { Entry(it, "Recovered · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.lastModified())), true) }
        return (owned + backups).sortedByDescending { it.file.lastModified() }
    }

    fun read(entry: Entry): DocumentCodec.SessionData {
        val parent: File? = entry.file.canonicalFile.parentFile
        require(parent in listOf<File?>(home.canonicalFile, trash.canonicalFile, File(files, "project_backups").canonicalFile))
        require(entry.file.length() <= 64L * 1024 * 1024) { "Project exceeds size limit" }
        return DocumentCodec.fromJson(android.util.AtomicFile(entry.file).openRead().bufferedReader().use { it.readText() })
    }

    fun isOwnedProjectFile(file: File): Boolean = runCatching {
        val c = file.canonicalFile
        c.parentFile == home.canonicalFile && c.extension == "json" && c.isFile
    }.getOrDefault(false)

    fun save(name: String, snapshot: DocumentCodec.SessionData): Entry {
        val file = File(home, UUID.randomUUID().toString() + ".json")
        SessionWriter.write(file, snapshot, 0L, useJournal = false)
        val entry = Entry(file, name.trim().take(80).ifEmpty { "Untitled drawing" })
        try { rename(entry, entry.name); return entry }
        catch (e: Exception) { android.util.AtomicFile(file).delete(); throw e }
    }

    fun rename(entry: Entry, name: String) {
        read(entry)
        SessionWriter.writeBytes(File(entry.file.path + ".name"), name.trim().take(80).ifEmpty { "Untitled drawing" }.toByteArray())
    }

    fun moveToTrash(entry: Entry, restore: Boolean = false) {
        read(entry)
        val destination = File(if (restore) home else trash, entry.file.name)
        check(!destination.exists() && entry.file.renameTo(destination)) { "Could not move project" }
        val name = File(entry.file.path + ".name")
        if (name.exists()) check(name.renameTo(File(destination.path + ".name"))) { "Project moved but name could not be moved" }
    }

    fun deletePermanently(entry: Entry) {
        val parent: File? = entry.file.canonicalFile.parentFile
        require(parent in listOf<File?>(home.canonicalFile, trash.canonicalFile)) { "Cannot permanently delete outside library" }
        android.util.AtomicFile(entry.file).delete()
        File(entry.file.path + ".name").delete()
    }

    fun archive(
        entry: Entry,
        output: OutputStream,
        onProgress: ((Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
    ) {
        if (isCancelled?.invoke() == true) throw CancellationException("Export cancelled")
        val session = read(entry)
        onProgress?.invoke(10)
        val distinctAssets = session.document.layers.flatMap { it.images }.map { it.path }.distinct()
        ZipOutputStream(output).use { zip ->
            if (isCancelled?.invoke() == true) throw CancellationException("Export cancelled")
            zip.putNextEntry(ZipEntry("document.json"))
            zip.write(DocumentCodec.toJson(session.document, session.camera).toByteArray()); zip.closeEntry()
            onProgress?.invoke(if (distinctAssets.isEmpty()) 95 else 20)
            val total = distinctAssets.size.coerceAtLeast(1)
            distinctAssets.forEachIndexed { idx, path ->
                if (isCancelled?.invoke() == true) throw CancellationException("Export cancelled")
                val asset = File(files, path).canonicalFile
                require(asset.toPath().startsWith(files.canonicalFile.toPath()) && asset.isFile) { "Missing project image: $path" }
                zip.putNextEntry(ZipEntry("assets/$path"))
                asset.inputStream().use { input ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        if (isCancelled?.invoke() == true) throw CancellationException("Export cancelled")
                        val n = input.read(buffer)
                        if (n < 0) break
                        zip.write(buffer, 0, n)
                    }
                }
                zip.closeEntry()
                onProgress?.invoke(20 + ((idx + 1) * 75) / total)
            }
        }
        onProgress?.invoke(100)
    }

    fun importArchive(
        input: InputStream,
        name: String,
        onProgress: ((Int) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
    ): Entry {
        val id = UUID.randomUUID().toString()
        val staging = File(home, ".import-$id").apply { mkdirs() }
        val installed = File(files, "imports/$id")
        var committed = false
        try {
            onProgress?.invoke(5)
            var total = 0L; var count = 0
            val names = hashSetOf<String>()
            ZipInputStream(input).use { zip ->
                while (true) {
                    if (isCancelled?.invoke() == true) throw CancellationException("Import cancelled")
                    val entry = zip.nextEntry ?: break
                    require(++count <= 10000 && names.add(entry.name)) { "Too many or duplicate archive entries" }
                    val path = entry.name
                    require(!entry.isDirectory && (path == "document.json" || path.startsWith("assets/")) &&
                        !path.contains('\\') && !path.contains(':') && path.split('/').none { it == ".." || it.isEmpty() }) { "Unsafe archive path" }
                    val destination = File(staging, path).canonicalFile
                    require(destination.toPath().startsWith(staging.canonicalFile.toPath()))
                    destination.parentFile!!.mkdirs()
                    destination.outputStream().use { out ->
                        val buffer = ByteArray(32768); var size = 0L
                        while (true) {
                            if (isCancelled?.invoke() == true) throw CancellationException("Import cancelled")
                            val n = zip.read(buffer); if (n < 0) break
                            size += n; total += n
                            require(size <= 64L * 1024 * 1024 && total <= 256L * 1024 * 1024) { "Archive exceeds size limit" }
                            out.write(buffer, 0, n)
                        }
                    }
                    onProgress?.invoke((10 + (count * 60 / (count + 4))).coerceAtMost(75))
                }
            }
            if (isCancelled?.invoke() == true) throw CancellationException("Import cancelled")
            onProgress?.invoke(80)
            val session = DocumentCodec.fromJson(File(staging, "document.json").readText())
            val assets = File(staging, "assets").apply { mkdirs() }
            for (layer in session.document.layers) for (i in layer.images.indices) {
                val old = layer.images[i]
                require(File(assets, old.path).isFile) { "Missing archived image" }
                layer.images[i] = PlacedImage("imports/$id/" + old.path, old.x, old.y, old.w, old.h, old.levelId, old.alpha, old.locked, old.rotation).also { it.flipH = old.flipH }
            }
            if (isCancelled?.invoke() == true) throw CancellationException("Import cancelled")
            onProgress?.invoke(90)
            installed.parentFile!!.mkdirs()
            check(assets.renameTo(installed)) { "Could not install image assets" }
            val entry = save(name, session); committed = true
            onProgress?.invoke(100)
            return entry
        } finally {
            // Both roots are generated children of app-private storage; never user-supplied paths.
            check(staging.canonicalFile.parentFile == home.canonicalFile)
            check(installed.canonicalFile.parentFile == File(files, "imports").canonicalFile)
            staging.deleteRecursively()
            if (!committed) installed.deleteRecursively()
        }
    }

    /**
     * Scans all saved library entries, trash entries, backups, and supplied live session/crash files.
     * Removes unreferenced asset files under `imports/`, root `fill_*.png`, and stale `.import-*` staging dirs.
     * If any document fails to parse, aborts conservatively with zero deletions to protect recovery data.
     */
    fun cleanupOrphanedAssets(
        extraSessionFiles: List<File> = emptyList(),
        protectedImportIds: Set<String> = emptySet(),
    ): CleanupReport {
        val docFiles = LinkedHashSet<File>()
        home.listFiles().orEmpty().filter { it.isFile && it.extension == "json" }.forEach { docFiles.add(it) }
        trash.listFiles().orEmpty().filter { it.isFile && it.extension == "json" }.forEach { docFiles.add(it) }
        File(files, "project_backups").listFiles().orEmpty()
            .filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".bak")) }
            .forEach { docFiles.add(it) }
        extraSessionFiles.filter { it.isFile && it.length() > 0L }.forEach { docFiles.add(it) }

        val referencedCanonical = HashSet<String>()
        val rootCanonical = files.canonicalFile.toPath()
        for (docFile in docFiles) {
            val session = runCatching {
                DocumentCodec.fromJson(android.util.AtomicFile(docFile).openRead().bufferedReader().use { it.readText() })
            }.getOrNull() ?: return CleanupReport(0, 0, 0L)
            for (layer in session.document.layers) {
                for (img in layer.images) {
                    val target = File(files, img.path).canonicalFile
                    if (target.toPath().startsWith(rootCanonical)) {
                        referencedCanonical.add(target.path)
                    }
                }
            }
        }
        for (extra in extraSessionFiles) {
            for (rel in SessionJournal.referencedImagePaths(extra)) {
                val target = File(files, rel).canonicalFile
                if (target.toPath().startsWith(rootCanonical)) {
                    referencedCanonical.add(target.path)
                }
            }
        }

        var removedFiles = 0
        var removedDirs = 0
        var reclaimedBytes = 0L

        val importsDir = File(files, "imports")
        if (importsDir.isDirectory) {
            fun sweepImports(dir: File, underProtectedId: Boolean) {
                for (child in dir.listFiles().orEmpty()) {
                    val isProtectedRoot = dir == importsDir && child.isDirectory && child.name in protectedImportIds
                    if (underProtectedId || isProtectedRoot) continue
                    if (child.isDirectory) {
                        sweepImports(child, false)
                        if (child.listFiles().isNullOrEmpty() && child.delete()) removedDirs++
                    } else if (child.isFile) {
                        val cp = child.canonicalPath
                        if (cp !in referencedCanonical) {
                            val len = child.length()
                            if (child.delete()) {
                                removedFiles++
                                reclaimedBytes += len
                            }
                        }
                    }
                }
            }
            sweepImports(importsDir, false)
        }

        for (rootFile in files.listFiles().orEmpty()) {
            if (rootFile.isFile && rootFile.name.startsWith("fill_") && rootFile.name.endsWith(".png")) {
                if (rootFile.canonicalPath !in referencedCanonical) {
                    val len = rootFile.length()
                    if (rootFile.delete()) {
                        removedFiles++
                        reclaimedBytes += len
                    }
                }
            }
        }

        for (staging in home.listFiles().orEmpty()) {
            if (staging.isDirectory && staging.name.startsWith(".import-")) {
                val id = staging.name.removePrefix(".import-")
                if (id !in protectedImportIds) {
                    var dirBytes = 0L
                    var dirFiles = 0
                    var dirSubDirs = 0
                    staging.walkBottomUp().forEach { node ->
                        if (node.isFile) { dirFiles++; dirBytes += node.length() }
                        else if (node.isDirectory) { dirSubDirs++ }
                    }
                    if (staging.deleteRecursively()) {
                        removedFiles += dirFiles
                        removedDirs += dirSubDirs
                        reclaimedBytes += dirBytes
                    }
                }
            }
        }

        return CleanupReport(removedFiles, removedDirs, reclaimedBytes)
    }
}
