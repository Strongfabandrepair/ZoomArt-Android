package com.example.zoomart.model

import java.io.File
import java.util.concurrent.Executors

/** Process-scoped ordered writer; latest pending snapshot replaces older pending work. */
object SessionWriter {
    internal class FaultInjector(
        var beforeTempWrite: (() -> Unit)? = null,
        var beforeAtomicMove: (() -> Unit)? = null,
        var afterAtomicMoveBeforeCompact: (() -> Unit)? = null,
    )

    @Volatile
    internal var faultInjector: FaultInjector? = null

    private data class QueuedWork(
        val snapshot: DocumentCodec.SessionData,
        val checkpointSeq: Long,
        val useJournal: Boolean,
        val complete: (Throwable?) -> Unit,
    )

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "document-writer").apply { isDaemon = true } }
    private val pending = linkedMapOf<String, QueuedWork>()
    private val latest = mutableMapOf<String, DocumentCodec.SessionData>()
    private var running = false

    fun capture(document: DrawingDocument, camera: Camera): DocumentCodec.SessionData {
        val copy = DrawingDocument(); copy.layers.clear(); copy.levelTree.clear()
        for (l in document.levelTree.allLevels()) copy.levelTree.attach(l.id, l.parent?.id ?: -1, l.originX, l.originY, l.scaleToParent)
        document.layers.forEach { copy.layers.add(it.deepCopy()) }
        copy.bookmarks.addAll(document.bookmarks); copy.activeLayerIndex = document.activeLayerIndex
        return DocumentCodec.SessionData(copy, Camera(camera.scale, camera.transX, camera.transY, copy.levelTree.byId(camera.level.id)!!))
    }

    @Synchronized fun latest(file: File): DocumentCodec.SessionData? = latest[file.absolutePath]?.let { capture(it.document, it.camera) }

    @Synchronized fun clearLatest(file: File) {
        latest.remove(file.absolutePath)
        pending.remove(file.absolutePath)
    }

    @Synchronized internal fun resetInMemoryForProcessDeathTest() {
        latest.clear()
        pending.clear()
    }

    @Synchronized fun enqueue(
        file: File,
        snapshot: DocumentCodec.SessionData,
        checkpointSeq: Long = SessionJournal.currentSeq(file),
        useJournal: Boolean = true,
        complete: (Throwable?) -> Unit = {},
    ) {
        latest[file.absolutePath] = snapshot
        pending[file.absolutePath] = QueuedWork(snapshot, checkpointSeq, useJournal, complete)
        if (running) return
        running = true
        executor.execute {
            while (true) {
                val work = synchronized(this) {
                    val entry = pending.entries.firstOrNull()
                    if (entry == null) { running = false; null }
                    else (entry.key to entry.value).also { pending.remove(entry.key) }
                } ?: break
                val failure = runCatching {
                    write(File(work.first), work.second.snapshot, work.second.checkpointSeq, work.second.useJournal)
                }.exceptionOrNull()
                synchronized(this) { if (failure == null && latest[work.first] === work.second.snapshot) latest.remove(work.first) }
                runCatching { work.second.complete(failure) }
            }
        }
    }

    fun write(
        file: File,
        snapshot: DocumentCodec.SessionData,
        checkpointSeq: Long = SessionJournal.currentSeq(file),
        useJournal: Boolean = true,
    ) {
        val bytes = DocumentCodec.toJson(snapshot.document, snapshot.camera).toByteArray(Charsets.UTF_8)
        if (useJournal) {
            SessionJournal.prepareCheckpoint(file, checkpointSeq, bytes)
            writeBytes(file, bytes)
            faultInjector?.afterAtomicMoveBeforeCompact?.invoke()
            SessionJournal.compactUpTo(file, checkpointSeq, bytes)
        } else {
            writeBytes(file, bytes)
        }
    }

    fun writeBytes(file: File, bytes: ByteArray) {
        faultInjector?.beforeTempWrite?.invoke()
        file.parentFile?.mkdirs()
        val temporary = File(file.path + ".new")
        try {
            java.io.FileOutputStream(temporary).use { stream -> stream.write(bytes); stream.fd.sync() }
            faultInjector?.beforeAtomicMove?.invoke()
            java.nio.file.Files.move(temporary.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) { if (temporary.isFile) temporary.delete(); throw e }
    }

    /** Only use off the UI thread, or at explicit startup/recovery barriers. */
    fun awaitIdle() { executor.submit {}.get() }
}
