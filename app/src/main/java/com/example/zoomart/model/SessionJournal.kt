package com.example.zoomart.model

import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32

/**
 * Incremental CRC32-framed write-ahead journal for process-death durability.
 *
 * Additive drawing operations (strokes, shapes, smudges) append O(operation)
 * framed records on a dedicated writer thread with fd.sync(), without blocking
 * the UI thread or copying the entire document. Non-additive operations (undo,
 * redo, erase, transform, layer changes) coalesce an async SNAPSHOT record.
 *
 * Checkpoint commits record `<prevSeq>|<prevHash>|<nextSeq>|<nextHash>` in a
 * companion `.seq` file BEFORE atomically replacing the main checkpoint so
 * crash recovery knows via SHA-256 which checkpoint is on disk and never
 * drops or double-replays journal entries.
 */
object SessionJournal {

    private const val MAGIC = "ZJR1"
    private const val MAX_JOURNAL_BYTES = 64L * 1024 * 1024

    enum class EntryType { STROKE_GROUP, SHAPE, SMUDGE, SNAPSHOT }

    data class RecoveryResult(
        val session: DocumentCodec.SessionData?,
        val recoveredFromCrash: Boolean,
        val replayedJournalEntries: Int,
        val ignoredCorruptTail: Boolean,
        val checkpointSeqUsed: Long,
        val unreadableBaseError: Throwable? = null,
    )

    internal class FaultInjector {
        var failBeforeSync: Boolean = false
        var truncateTailBytes: Int = 0
    }

    @Volatile
    internal var faultInjector: FaultInjector? = null

    private data class LevelSnap(
        val id: Long,
        val parentId: Long,
        val originX: Float,
        val originY: Float,
        val scaleToParent: Float,
    )

    private class FileState {
        val seqLock = Any()
        val ioLock = Any()
        @Volatile var seqInitialized = false
        var lastSeq = 0L
        var pendingSnapshotSeq: Long = -1L
        var pendingSnapshot: DocumentCodec.SessionData? = null
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "journal-writer").apply { isDaemon = true }
    }
    private val states = HashMap<String, FileState>()

    fun journalFile(sessionFile: File): File = File(sessionFile.path + ".journal")

    fun seqFile(sessionFile: File): File = File(sessionFile.path + ".seq")

    private fun canonicalKey(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    @Synchronized
    private fun stateFor(sessionFile: File): FileState =
        states.getOrPut(canonicalKey(sessionFile)) { FileState() }

    private fun ensureSeqInitialized(sessionFile: File, state: FileState) {
        if (state.seqInitialized) return
        synchronized(state.ioLock) {
            synchronized(state.seqLock) {
                initSeqUnderBothLocks(sessionFile, state)
            }
        }
    }

    private fun initSeqUnderBothLocks(sessionFile: File, state: FileState) {
        if (state.seqInitialized) return
        var maxSeq = 0L
        readSeqMarker(seqFile(sessionFile))?.let { m ->
            maxSeq = maxOf(maxSeq, m.prevSeq, m.nextSeq)
        }
        val jf = journalFile(sessionFile)
        if (jf.isFile && jf.length() in 1L..MAX_JOURNAL_BYTES) {
            runCatching {
                jf.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    var prev = 0L
                    for (line in lines) {
                        val parsed = parseFrame(line, prev) ?: break
                        prev = parsed.seq
                        maxSeq = maxOf(maxSeq, prev)
                    }
                }
            }
        }
        state.lastSeq = maxSeq
        state.seqInitialized = true
    }

    fun currentSeq(sessionFile: File): Long {
        val state = stateFor(sessionFile)
        ensureSeqInitialized(sessionFile, state)
        synchronized(state.seqLock) {
            return state.lastSeq
        }
    }

    fun hasJournalOrSeq(sessionFile: File): Boolean =
        journalFile(sessionFile).exists() || seqFile(sessionFile).exists()

    fun appendStrokeGroup(
        sessionFile: File,
        layerIndex: Int,
        strokes: List<StrokeData>,
        camera: Camera,
        levelTree: LevelTree,
        async: Boolean = true,
    ): Long {
        if (strokes.isEmpty()) return currentSeq(sessionFile)
        val camSnap = Camera(camera.scale, camera.transX, camera.transY, camera.level)
        val levelIds = buildSet {
            add(camera.level.id)
            strokes.forEach { add(it.levelId) }
        }
        val levelsSnap = snapshotLevelChains(levelTree, levelIds)
        val state = stateFor(sessionFile)
        ensureSeqInitialized(sessionFile, state)
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val tLock0 = if (probeOn) System.nanoTime() else 0L
        val seq = synchronized(state.seqLock) {
            ++state.lastSeq
        }
        if (probeOn) {
            com.example.zoomart.util.LatencyProbes.record(
                com.example.zoomart.util.LatencyProbes.journalLockWaitNs,
                System.nanoTime() - tLock0,
            )
        }
        val writerTask = Runnable {
            val payload = buildString {
                append("{\"layerIndex\":").append(layerIndex)
                append(",\"camera\":")
                DocumentCodec.appendCameraJson(this, camSnap)
                append(",\"levels\":[")
                levelsSnap.forEachIndexed { idx, l ->
                    if (idx > 0) append(',')
                    appendLevelSnapJson(this, l)
                }
                append("],\"strokes\":[")
                strokes.forEachIndexed { idx, s ->
                    if (idx > 0) append(',')
                    DocumentCodec.appendStrokeJson(this, s)
                }
                append("]}")
            }
            writeRecord(sessionFile, state, seq, EntryType.STROKE_GROUP, payload)
        }
        if (async) executor.execute(writerTask) else writerTask.run()
        return seq
    }

    fun appendShape(
        sessionFile: File,
        layerIndex: Int,
        shape: ShapeData,
        camera: Camera,
        levelTree: LevelTree,
        async: Boolean = true,
    ): Long {
        val camSnap = Camera(camera.scale, camera.transX, camera.transY, camera.level)
        val levelsSnap = snapshotLevelChains(levelTree, setOf(camera.level.id, shape.levelId))
        val state = stateFor(sessionFile)
        ensureSeqInitialized(sessionFile, state)
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val tLock0 = if (probeOn) System.nanoTime() else 0L
        val seq = synchronized(state.seqLock) {
            ++state.lastSeq
        }
        if (probeOn) {
            com.example.zoomart.util.LatencyProbes.record(
                com.example.zoomart.util.LatencyProbes.journalLockWaitNs,
                System.nanoTime() - tLock0,
            )
        }
        val writerTask = Runnable {
            val payload = buildString {
                append("{\"layerIndex\":").append(layerIndex)
                append(",\"camera\":")
                DocumentCodec.appendCameraJson(this, camSnap)
                append(",\"levels\":[")
                levelsSnap.forEachIndexed { idx, l ->
                    if (idx > 0) append(',')
                    appendLevelSnapJson(this, l)
                }
                append("],\"shape\":")
                DocumentCodec.appendShapeJson(this, shape)
                append("}")
            }
            writeRecord(sessionFile, state, seq, EntryType.SHAPE, payload)
        }
        if (async) executor.execute(writerTask) else writerTask.run()
        return seq
    }

    fun appendSmudge(
        sessionFile: File,
        layerIndex: Int,
        smudge: SmudgeData,
        camera: Camera,
        levelTree: LevelTree,
        async: Boolean = true,
    ): Long {
        val camSnap = Camera(camera.scale, camera.transX, camera.transY, camera.level)
        val levelsSnap = snapshotLevelChains(levelTree, setOf(camera.level.id, smudge.levelId))
        val state = stateFor(sessionFile)
        ensureSeqInitialized(sessionFile, state)
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val tLock0 = if (probeOn) System.nanoTime() else 0L
        val seq = synchronized(state.seqLock) {
            ++state.lastSeq
        }
        if (probeOn) {
            com.example.zoomart.util.LatencyProbes.record(
                com.example.zoomart.util.LatencyProbes.journalLockWaitNs,
                System.nanoTime() - tLock0,
            )
        }
        val writerTask = Runnable {
            val payload = buildString {
                append("{\"layerIndex\":").append(layerIndex)
                append(",\"camera\":")
                DocumentCodec.appendCameraJson(this, camSnap)
                append(",\"levels\":[")
                levelsSnap.forEachIndexed { idx, l ->
                    if (idx > 0) append(',')
                    appendLevelSnapJson(this, l)
                }
                append("],\"smudge\":")
                DocumentCodec.appendSmudgeJson(this, smudge)
                append("}")
            }
            writeRecord(sessionFile, state, seq, EntryType.SMUDGE, payload)
        }
        if (async) executor.execute(writerTask) else writerTask.run()
        return seq
    }

    fun enqueueSnapshot(
        sessionFile: File,
        snapshot: DocumentCodec.SessionData,
        async: Boolean = true,
    ): Long {
        val state = stateFor(sessionFile)
        ensureSeqInitialized(sessionFile, state)
        val probeOn = com.example.zoomart.util.LatencyProbes.enabled
        val tLock0 = if (probeOn) System.nanoTime() else 0L
        val seq = synchronized(state.seqLock) {
            val next = ++state.lastSeq
            state.pendingSnapshot = snapshot
            state.pendingSnapshotSeq = next
            next
        }
        if (probeOn) {
            com.example.zoomart.util.LatencyProbes.record(
                com.example.zoomart.util.LatencyProbes.journalLockWaitNs,
                System.nanoTime() - tLock0,
            )
        }
        val writerTask = Runnable {
            val work = synchronized(state.seqLock) {
                val snap = state.pendingSnapshot
                val snapSeq = state.pendingSnapshotSeq
                if (snap == null || snapSeq < 0L) null
                else {
                    state.pendingSnapshot = null
                    state.pendingSnapshotSeq = -1L
                    snapSeq to snap
                }
            } ?: return@Runnable
            val payload = DocumentCodec.toJson(work.second.document, work.second.camera)
            writeRecord(sessionFile, state, work.first, EntryType.SNAPSHOT, payload)
        }
        if (async) executor.execute(writerTask) else writerTask.run()
        return seq
    }

    private fun writeRecord(
        sessionFile: File,
        state: FileState,
        seq: Long,
        type: EntryType,
        payload: String,
    ) {
        val sanitized = if (payload.indexOf('\n') >= 0 || payload.indexOf('\r') >= 0) {
            payload.replace("\r", "").replace("\n", "")
        } else payload
        val frame = formatFrame(seq, type, sanitized)
        val bytes = frame.toByteArray(Charsets.UTF_8)
        val jf = journalFile(sessionFile)
        synchronized(state.ioLock) {
            jf.parentFile?.mkdirs()
            val inj = faultInjector
            FileOutputStream(jf, true).use { fos ->
                fos.write(bytes)
                fos.flush()
                if (inj?.failBeforeSync == true) {
                    throw IOException("Injected failure before fsync")
                }
                fos.fd.sync()
            }
            val truncate = inj?.truncateTailBytes ?: 0
            if (truncate > 0 && jf.length() > truncate) {
                RandomAccessFile(jf, "rw").use { raf ->
                    raf.setLength((raf.length() - truncate).coerceAtLeast(0L))
                }
            }
        }
    }

    internal fun prepareCheckpoint(sessionFile: File, checkpointSeq: Long, checkpointBytes: ByteArray) {
        val state = stateFor(sessionFile)
        val sf = seqFile(sessionFile)
        val jf = journalFile(sessionFile)
        synchronized(state.ioLock) {
            if (checkpointSeq <= 0L && !sf.exists() && !jf.exists()) return
            synchronized(state.seqLock) {
                initSeqUnderBothLocks(sessionFile, state)
            }
            val existing = readSeqMarker(sf)
            val prevSeq = existing?.nextSeq ?: 0L
            val prevHash = existing?.nextHash ?: ""
            val nextHash = sha256Hex(checkpointBytes)
            writeAtomicText(sf, "$prevSeq|$prevHash|$checkpointSeq|$nextHash")
        }
    }

    internal fun compactUpTo(sessionFile: File, checkpointSeq: Long, checkpointBytes: ByteArray) {
        val state = stateFor(sessionFile)
        val sf = seqFile(sessionFile)
        val jf = journalFile(sessionFile)
        synchronized(state.ioLock) {
            if (checkpointSeq <= 0L && !sf.exists() && !jf.exists()) return
            synchronized(state.seqLock) {
                initSeqUnderBothLocks(sessionFile, state)
            }
            val hash = sha256Hex(checkpointBytes)
            writeAtomicText(sf, "$checkpointSeq|$hash|$checkpointSeq|$hash")
            if (!jf.isFile) return
            val kept = ArrayList<String>()
            runCatching {
                jf.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    var prev = 0L
                    for (line in lines) {
                        val frame = parseFrame(line, prev) ?: break
                        prev = frame.seq
                        if (frame.seq > checkpointSeq) kept.add(line)
                    }
                }
            }
            if (kept.isEmpty()) {
                jf.delete()
            } else {
                val tmp = File(jf.path + ".new")
                try {
                    FileOutputStream(tmp).use { fos ->
                        val bw = fos.bufferedWriter(Charsets.UTF_8)
                        for (line in kept) {
                            bw.write(line)
                            bw.newLine()
                        }
                        bw.flush()
                        fos.fd.sync()
                    }
                    Files.move(
                        tmp.toPath(), jf.toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (e: Exception) {
                    if (tmp.isFile) tmp.delete()
                    throw e
                }
            }
        }
    }

    fun flush(timeoutMs: Long = 300L) {
        runCatching {
            val future = executor.submit {}
            if (timeoutMs > 0L) future.get(timeoutMs, TimeUnit.MILLISECONDS) else future.get()
        }
    }

    fun clear(sessionFile: File) {
        val state = stateFor(sessionFile)
        synchronized(state.ioLock) {
            synchronized(state.seqLock) {
                state.pendingSnapshot = null
                state.pendingSnapshotSeq = -1L
                state.lastSeq = 0L
                state.seqInitialized = true
            }
            journalFile(sessionFile).delete()
            File(journalFile(sessionFile).path + ".new").delete()
            seqFile(sessionFile).delete()
            File(seqFile(sessionFile).path + ".new").delete()
        }
    }

    internal fun resetInMemoryForTest() {
        flush(2000L)
        synchronized(this) {
            states.clear()
        }
    }

    fun recover(sessionFile: File, crashFile: File? = null): RecoveryResult {
        if (crashFile != null && crashFile.isFile) {
            val crashParsed = runCatching { DocumentCodec.fromJson(crashFile.readText(Charsets.UTF_8)) }.getOrNull()
            if (crashParsed != null) {
                return RecoveryResult(
                    session = crashParsed,
                    recoveredFromCrash = true,
                    replayedJournalEntries = 0,
                    ignoredCorruptTail = false,
                    checkpointSeqUsed = 0L,
                )
            }
        }

        val state = stateFor(sessionFile)
        synchronized(state.ioLock) {
            val hasBaseFile = sessionFile.exists() || File(sessionFile.path + ".bak").exists()
            var baseBytes: ByteArray? = null
            var baseError: Throwable? = null
            var baseSession: DocumentCodec.SessionData? = null
            if (hasBaseFile) {
                try {
                    baseBytes = AtomicFile(sessionFile).readFully()
                    baseSession = DocumentCodec.fromJson(baseBytes.toString(Charsets.UTF_8))
                } catch (t: Throwable) {
                    baseError = t
                }
            }

            val checkpointSeq = if (baseSession != null && baseBytes != null) {
                resolveCheckpointSeq(sessionFile, baseBytes)
            } else 0L

            val jf = journalFile(sessionFile)
            if (!jf.isFile || jf.length() == 0L) {
                return RecoveryResult(
                    session = baseSession,
                    recoveredFromCrash = false,
                    replayedJournalEntries = 0,
                    ignoredCorruptTail = false,
                    checkpointSeqUsed = checkpointSeq,
                    unreadableBaseError = if (baseSession == null) baseError else null,
                )
            }

            var replayed = 0
            var corruptTail = false
            var prevSeq = 0L
            val lines = if (jf.length() <= MAX_JOURNAL_BYTES) {
                runCatching { jf.readLines(Charsets.UTF_8) }.getOrElse { emptyList() }
            } else {
                corruptTail = true
                emptyList()
            }

            for (line in lines) {
                if (line.isEmpty()) continue
                val frame = parseFrame(line, prevSeq)
                if (frame == null) {
                    corruptTail = true
                    break
                }
                prevSeq = frame.seq
                if (frame.seq <= checkpointSeq) continue

                val applied = runCatching {
                    when (frame.type) {
                        EntryType.SNAPSHOT -> {
                            baseSession = DocumentCodec.fromJson(frame.payload)
                        }
                        EntryType.STROKE_GROUP, EntryType.SHAPE, EntryType.SMUDGE -> {
                            val session = baseSession ?: DocumentCodec.SessionData(DrawingDocument(), Camera()).also {
                                baseSession = it
                            }
                            applyIncrementalRecord(session, frame.type, frame.payload)
                        }
                    }
                }
                if (applied.isFailure) {
                    corruptTail = true
                    break
                }
                replayed++
            }

            baseSession?.document?.reindex()
            state.lastSeq = maxOf(state.lastSeq, checkpointSeq, prevSeq)
            state.seqInitialized = true

            return RecoveryResult(
                session = baseSession,
                recoveredFromCrash = false,
                replayedJournalEntries = replayed,
                ignoredCorruptTail = corruptTail,
                checkpointSeqUsed = checkpointSeq,
                unreadableBaseError = if (baseSession == null) baseError else null,
            )
        }
    }

    /** Extracts any image asset paths referenced by uncompacted SNAPSHOT entries in the journal. */
    fun referencedImagePaths(sessionFile: File): Set<String> {
        val jf = journalFile(sessionFile)
        if (!jf.isFile || jf.length() == 0L || jf.length() > MAX_JOURNAL_BYTES) return emptySet()
        val state = stateFor(sessionFile)
        val out = HashSet<String>()
        synchronized(state.ioLock) {
            runCatching {
                var prev = 0L
                jf.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isEmpty()) continue
                        val frame = parseFrame(line, prev) ?: break
                        prev = frame.seq
                        if (frame.type == EntryType.SNAPSHOT) {
                            val session = DocumentCodec.fromJson(frame.payload)
                            for (layer in session.document.layers) {
                                for (img in layer.images) out.add(img.path)
                            }
                        }
                    }
                }
            }
        }
        return out
    }

    private fun applyIncrementalRecord(
        session: DocumentCodec.SessionData,
        type: EntryType,
        payload: String,
    ) {
        val doc = session.document
        val root = DocumentCodec.parseJsonObject(payload)
        DocumentCodec.parseLevelsList(root["levels"] as? List<*>, doc.levelTree)
        (root["camera"] as? Map<*, *>)?.let { camMap ->
            val cam = DocumentCodec.parseCameraMap(camMap, doc.levelTree)
            session.camera.setTo(cam)
        }
        val layerIdx = ((root["layerIndex"] as? Double)?.toInt() ?: doc.activeLayerIndex)
        if (layerIdx !in doc.layers.indices) throw DocumentCodec.JsonError("invalid journal layerIndex")
        val targetLayer = doc.layers[layerIdx]
        when (type) {
            EntryType.STROKE_GROUP -> {
                val arr = root["strokes"] as? List<*> ?: throw DocumentCodec.JsonError("missing strokes")
                for (item in arr) {
                    val sm = item as? Map<*, *> ?: throw DocumentCodec.JsonError("invalid stroke entry")
                    val stroke = DocumentCodec.parseStrokeMap(sm) ?: continue
                    if (doc.levelTree.byId(stroke.levelId) == null) {
                        throw DocumentCodec.JsonError("unknown stroke level")
                    }
                    targetLayer.strokes.add(stroke)
                }
            }
            EntryType.SHAPE -> {
                val shm = root["shape"] as? Map<*, *> ?: throw DocumentCodec.JsonError("missing shape")
                val shape = DocumentCodec.parseShapeMap(shm) ?: return
                if (doc.levelTree.byId(shape.levelId) == null) {
                    throw DocumentCodec.JsonError("unknown shape level")
                }
                targetLayer.shapes.add(shape)
            }
            EntryType.SMUDGE -> {
                val smm = root["smudge"] as? Map<*, *> ?: throw DocumentCodec.JsonError("missing smudge")
                val smudge = DocumentCodec.parseSmudgeMap(smm) ?: return
                if (doc.levelTree.byId(smudge.levelId) == null) {
                    throw DocumentCodec.JsonError("unknown smudge level")
                }
                targetLayer.smudges.add(smudge)
            }
            EntryType.SNAPSHOT -> Unit
        }
    }

    private fun snapshotLevelChains(tree: LevelTree, ids: Set<Long>): List<LevelSnap> {
        val needed = HashSet<Long>()
        for (id in ids) {
            var cur = tree.byId(id)
            while (cur != null) {
                if (!needed.add(cur.id)) break
                cur = cur.parent
            }
        }
        return tree.allLevels()
            .filter { it.id in needed }
            .map { LevelSnap(it.id, it.parent?.id ?: -1L, it.originX, it.originY, it.scaleToParent) }
    }

    private fun appendLevelSnapJson(sb: StringBuilder, l: LevelSnap) {
        sb.append("{\"id\":").append(l.id)
        sb.append(",\"parentId\":").append(l.parentId)
        sb.append(",\"originX\":").append(l.originX)
        sb.append(",\"originY\":").append(l.originY)
        sb.append(",\"scaleToParent\":").append(l.scaleToParent).append('}')
    }

    private data class ParsedFrame(val seq: Long, val type: EntryType, val payload: String)

    private fun formatFrame(seq: Long, type: EntryType, payload: String): String {
        val body = "$seq|${type.name}|$payload"
        val crc = crc32Hex(body)
        return "$MAGIC|$seq|$crc|${type.name}|$payload\n"
    }

    private fun parseFrame(line: String, minPrevSeq: Long): ParsedFrame? {
        if (!line.startsWith("$MAGIC|")) return null
        val p1 = line.indexOf('|', 5)
        if (p1 < 0) return null
        val seq = line.substring(5, p1).toLongOrNull() ?: return null
        if (seq <= minPrevSeq) return null
        val p2 = line.indexOf('|', p1 + 1)
        if (p2 < 0) return null
        val crcHex = line.substring(p1 + 1, p2)
        val p3 = line.indexOf('|', p2 + 1)
        if (p3 < 0) return null
        val typeName = line.substring(p2 + 1, p3)
        val type = runCatching { EntryType.valueOf(typeName) }.getOrNull() ?: return null
        val payload = line.substring(p3 + 1)
        val expected = crc32Hex("$seq|$typeName|$payload")
        if (!crcHex.equals(expected, ignoreCase = true)) return null
        return ParsedFrame(seq, type, payload)
    }

    private fun crc32Hex(input: String): String {
        val crc = CRC32()
        crc.update(input.toByteArray(Charsets.UTF_8))
        return crc.value.toString(16).padStart(8, '0')
    }

    private data class SeqMarker(val prevSeq: Long, val prevHash: String, val nextSeq: Long, val nextHash: String)

    private fun readSeqMarker(file: File): SeqMarker? {
        if (!file.isFile) return null
        return runCatching {
            val parts = file.readText(Charsets.UTF_8).trim().split('|')
            if (parts.size != 4) return null
            SeqMarker(
                parts[0].toLong(),
                parts[1],
                parts[2].toLong(),
                parts[3],
            )
        }.getOrNull()
    }

    private fun resolveCheckpointSeq(sessionFile: File, sessionBytes: ByteArray): Long {
        val marker = readSeqMarker(seqFile(sessionFile)) ?: return 0L
        val hash = sha256Hex(sessionBytes)
        return when (hash) {
            marker.nextHash -> marker.nextSeq
            marker.prevHash -> marker.prevSeq
            else -> 0L
        }
    }

    private fun writeAtomicText(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".new")
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(text.toByteArray(Charsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            Files.move(
                tmp.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (e: Exception) {
            if (tmp.isFile) tmp.delete()
            throw e
        }
    }

    internal fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = CharArray(digest.size * 2)
        val digits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = digits[v ushr 4]
            hex[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hex)
    }
}
