package com.example.zoomart.model

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.zoomart.ArchiveJobService
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Process-scoped persistent queue for portable `.zoomart` archive import and export jobs.
 *
 * Jobs persist atomically to `files/archive_jobs/jobs.json` and execute on a daemon worker
 * using `applicationContext`, surviving Activity recreation/destruction and resuming across
 * process restarts via [resumePendingJobs] and [ArchiveJobService].
 */
object ArchiveJobManager {

    enum class Type { IMPORT, EXPORT }
    enum class State { QUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED }

    data class JobRecord(
        val id: String,
        val type: Type,
        val state: State,
        val progress: Int,
        val projectName: String,
        val sourceUri: String? = null,
        val targetUri: String? = null,
        val entryPath: String? = null,
        val stagedFilePath: String? = null,
        val attemptCount: Int = 1,
        val errorMessage: String? = null,
        val createdAtMs: Long = System.currentTimeMillis(),
        val updatedAtMs: Long = createdAtMs,
    )

    private const val JOB_ID = 4107

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "archive-jobs").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(List<JobRecord>) -> Unit>()
    private val queueDrainedCallbacks = CopyOnWriteArrayList<() -> Unit>()
    private val cancelledIds = Collections.synchronizedSet(HashSet<String>())
    private val inFlightIds = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var loadedFromDisk = false
    private val records = LinkedHashMap<String, JobRecord>()

    private fun jobsDir(context: Context): File = File(context.filesDir, "archive_jobs").apply { mkdirs() }
    private fun jobsFile(context: Context): File = File(jobsDir(context), "jobs.json")

    @Synchronized
    private fun ensureLoadedLocked(context: Context) {
        if (loadedFromDisk) return
        val file = jobsFile(context)
        if (file.isFile && file.length() > 0L) {
            runCatching {
                val root = DocumentCodec.parseJsonObject(file.readText(Charsets.UTF_8))
                val arr = root["jobs"] as? List<*> ?: emptyList<Any?>()
                for (item in arr) {
                    val m = item as? Map<*, *> ?: continue
                    val id = m["id"] as? String ?: continue
                    val type = runCatching { Type.valueOf(m["type"] as? String ?: "") }.getOrNull() ?: continue
                    val state = runCatching { State.valueOf(m["state"] as? String ?: "") }.getOrNull() ?: continue
                    records[id] = JobRecord(
                        id = id,
                        type = type,
                        state = state,
                        progress = (m["progress"] as? Double)?.toInt()?.coerceIn(0, 100) ?: 0,
                        projectName = m["projectName"] as? String ?: "Drawing",
                        sourceUri = m["sourceUri"] as? String,
                        targetUri = m["targetUri"] as? String,
                        entryPath = m["entryPath"] as? String,
                        stagedFilePath = m["stagedFilePath"] as? String,
                        attemptCount = (m["attemptCount"] as? Double)?.toInt()?.coerceAtLeast(1) ?: 1,
                        errorMessage = m["errorMessage"] as? String,
                        createdAtMs = (m["createdAtMs"] as? Double)?.toLong() ?: 0L,
                        updatedAtMs = (m["updatedAtMs"] as? Double)?.toLong() ?: 0L,
                    )
                }
            }
        }
        loadedFromDisk = true
    }

    @Synchronized
    private fun persistLocked(context: Context) {
        val json = buildString {
            append("{\"jobs\":[")
            records.values.forEachIndexed { idx, r ->
                if (idx > 0) append(',')
                append("{\"id\":\"").append(esc(r.id)).append('"')
                append(",\"type\":\"").append(r.type.name).append('"')
                append(",\"state\":\"").append(r.state.name).append('"')
                append(",\"progress\":").append(r.progress)
                append(",\"projectName\":\"").append(esc(r.projectName)).append('"')
                r.sourceUri?.let { append(",\"sourceUri\":\"").append(esc(it)).append('"') }
                r.targetUri?.let { append(",\"targetUri\":\"").append(esc(it)).append('"') }
                r.entryPath?.let { append(",\"entryPath\":\"").append(esc(it)).append('"') }
                r.stagedFilePath?.let { append(",\"stagedFilePath\":\"").append(esc(it)).append('"') }
                append(",\"attemptCount\":").append(r.attemptCount)
                r.errorMessage?.let { append(",\"errorMessage\":\"").append(esc(it)).append('"') }
                append(",\"createdAtMs\":").append(r.createdAtMs)
                append(",\"updatedAtMs\":").append(r.updatedAtMs)
                append('}')
            }
            append("]}")
        }
        SessionWriter.writeBytes(jobsFile(context), json.toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun jobs(context: Context): List<JobRecord> {
        val app = context.applicationContext ?: context
        ensureLoadedLocked(app)
        return records.values.sortedByDescending { it.createdAtMs }
    }

    fun addListener(context: Context, listener: (List<JobRecord>) -> Unit) {
        listeners.addIfAbsent(listener)
        val snap = jobs(context)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener(snap)
        } else {
            mainHandler.post { listener(snap) }
        }
    }

    fun removeListener(listener: (List<JobRecord>) -> Unit) {
        listeners.remove(listener)
    }

    fun enqueueImport(context: Context, uri: Uri, projectName: String): JobRecord {
        val app = context.applicationContext ?: context
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val record = JobRecord(
            id = id,
            type = Type.IMPORT,
            state = State.QUEUED,
            progress = 0,
            projectName = projectName.trim().ifEmpty { "Imported drawing" },
            sourceUri = uri.toString(),
            stagedFilePath = File(jobsDir(app), "$id.stage.zip").absolutePath,
            attemptCount = 1,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(this) {
            ensureLoadedLocked(app)
            records[id] = record
            persistLocked(app)
        }
        notifyListeners(app)
        scheduleAndSubmit(app, id)
        return record
    }

    internal fun enqueueStagedImportForTest(context: Context, stagedFile: File, projectName: String): JobRecord {
        val app = context.applicationContext ?: context
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val targetStage = File(jobsDir(app), "$id.stage.zip")
        stagedFile.copyTo(targetStage, overwrite = true)
        val record = JobRecord(
            id = id,
            type = Type.IMPORT,
            state = State.QUEUED,
            progress = 0,
            projectName = projectName,
            stagedFilePath = targetStage.absolutePath,
            attemptCount = 1,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(this) {
            ensureLoadedLocked(app)
            records[id] = record
            persistLocked(app)
        }
        notifyListeners(app)
        scheduleAndSubmit(app, id)
        return record
    }

    fun enqueueExport(context: Context, entry: ProjectLibrary.Entry, targetUri: Uri): JobRecord {
        val app = context.applicationContext ?: context
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val record = JobRecord(
            id = id,
            type = Type.EXPORT,
            state = State.QUEUED,
            progress = 0,
            projectName = entry.name,
            targetUri = targetUri.toString(),
            entryPath = entry.file.absolutePath,
            attemptCount = 1,
            createdAtMs = now,
            updatedAtMs = now,
        )
        synchronized(this) {
            ensureLoadedLocked(app)
            records[id] = record
            persistLocked(app)
        }
        notifyListeners(app)
        scheduleAndSubmit(app, id)
        return record
    }

    fun retryJob(context: Context, jobId: String): Boolean {
        val app = context.applicationContext ?: context
        synchronized(this) {
            ensureLoadedLocked(app)
            val current = records[jobId] ?: return false
            if (current.state != State.FAILED && current.state != State.CANCELLED) return false
            cancelledIds.remove(jobId)
            records[jobId] = current.copy(
                state = State.QUEUED,
                progress = 0,
                errorMessage = null,
                attemptCount = current.attemptCount + 1,
                updatedAtMs = System.currentTimeMillis(),
            )
            persistLocked(app)
        }
        notifyListeners(app)
        scheduleAndSubmit(app, jobId)
        return true
    }

    fun cancelJob(context: Context, jobId: String): Boolean {
        val app = context.applicationContext ?: context
        var changed = false
        synchronized(this) {
            ensureLoadedLocked(app)
            val current = records[jobId] ?: return false
            cancelledIds.add(jobId)
            if (current.state == State.QUEUED) {
                records[jobId] = current.copy(
                    state = State.CANCELLED,
                    updatedAtMs = System.currentTimeMillis(),
                )
                current.stagedFilePath?.let { File(it).delete() }
                persistLocked(app)
                changed = true
            } else if (current.state == State.RUNNING) {
                changed = true
            }
        }
        if (changed) notifyListeners(app)
        return changed
    }

    fun dismissJob(context: Context, jobId: String) {
        val app = context.applicationContext ?: context
        val removed = synchronized(this) {
            ensureLoadedLocked(app)
            val cur = records[jobId]
            if (cur != null && cur.state != State.RUNNING && cur.state != State.QUEUED) {
                records.remove(jobId)
                cur.stagedFilePath?.let { File(it).delete() }
                persistLocked(app)
                true
            } else false
        }
        if (removed) notifyListeners(app)
    }

    fun resumePendingJobs(context: Context) {
        val app = context.applicationContext ?: context
        val toRun = ArrayList<String>()
        var changed = false
        synchronized(this) {
            ensureLoadedLocked(app)
            for ((id, rec) in records.toMap()) {
                if (rec.state == State.RUNNING && id !in inFlightIds) {
                    records[id] = rec.copy(
                        state = State.QUEUED,
                        progress = 0,
                        attemptCount = rec.attemptCount + 1,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    changed = true
                }
            }
            if (changed) persistLocked(app)
            for ((id, rec) in records) {
                if (rec.state == State.QUEUED && id !in inFlightIds) {
                    toRun.add(id)
                }
            }
        }
        if (changed) notifyListeners(app)
        toRun.forEach { scheduleAndSubmit(app, it) }
    }

    fun onQueueDrained(callback: () -> Unit) {
        synchronized(this) {
            val active = records.values.any { it.state == State.QUEUED || it.state == State.RUNNING }
            if (!active && inFlightIds.isEmpty()) {
                callback()
                return
            }
        }
        queueDrainedCallbacks.add(callback)
    }

    private fun scheduleAndSubmit(app: Context, jobId: String) {
        if (!inFlightIds.add(jobId)) return
        syncOsJobSchedule(app)
        executor.execute {
            try {
                executeJob(app, jobId)
            } finally {
                inFlightIds.remove(jobId)
                syncOsJobSchedule(app)
                val empty = synchronized(this) {
                    records.values.none { it.state == State.QUEUED || it.state == State.RUNNING } && inFlightIds.isEmpty()
                }
                if (empty) {
                    val callbacks = queueDrainedCallbacks.toList()
                    queueDrainedCallbacks.clear()
                    callbacks.forEach { runCatching { it() } }
                }
            }
        }
    }

    private fun executeJob(app: Context, jobId: String) {
        val initial = synchronized(this) {
            ensureLoadedLocked(app)
            val rec = records[jobId] ?: return
            if (rec.state == State.CANCELLED || rec.id in cancelledIds) {
                records[jobId] = rec.copy(state = State.CANCELLED, updatedAtMs = System.currentTimeMillis())
                persistLocked(app)
                return
            }
            records[jobId] = rec.copy(
                state = State.RUNNING,
                progress = 0,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis(),
            )
            persistLocked(app)
            records[jobId]!!
        }
        notifyListeners(app)

        val library = ProjectLibrary(app.filesDir)
        val isCancelled = { jobId in cancelledIds }
        val onProgress: (Int) -> Unit = { pct ->
            updateProgress(app, jobId, pct)
        }

        try {
            when (initial.type) {
                Type.IMPORT -> {
                    val stageFile = initial.stagedFilePath?.let { File(it) }
                        ?: File(jobsDir(app), "${initial.id}.stage.zip")
                    if (!stageFile.isFile || stageFile.length() == 0L) {
                        val srcStr = initial.sourceUri ?: error("Missing archive source")
                        val uri = Uri.parse(srcStr)
                        stageFile.parentFile?.mkdirs()
                        val tmp = File(stageFile.path + ".part")
                        try {
                            val stream = app.contentResolver.openInputStream(uri)
                                ?: error("Cannot open selected archive")
                            stream.use { input ->
                                FileOutputStream(tmp).use { out ->
                                    val buf = ByteArray(32768)
                                    while (true) {
                                        if (isCancelled()) throw CancellationException("Import cancelled")
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        out.write(buf, 0, n)
                                    }
                                    out.flush()
                                }
                            }
                            if (!tmp.renameTo(stageFile)) {
                                tmp.copyTo(stageFile, overwrite = true)
                                tmp.delete()
                            }
                        } catch (t: Throwable) {
                            tmp.delete()
                            throw t
                        }
                    }
                    onProgress(15)
                    val imported = FileInputStream(stageFile).use { input ->
                        library.importArchive(
                            input = input,
                            name = initial.projectName,
                            onProgress = { inner -> onProgress(15 + (inner * 85) / 100) },
                            isCancelled = isCancelled,
                        )
                    }
                    stageFile.delete()
                    runCatching {
                        library.cleanupOrphanedAssets(
                            extraSessionFiles = liveSessionFiles(app),
                        )
                    }
                    finishJob(app, jobId, State.SUCCEEDED, 100, entryPath = imported.file.absolutePath)
                }
                Type.EXPORT -> {
                    val entryPath = initial.entryPath ?: error("Missing project file")
                    val targetStr = initial.targetUri ?: error("Missing export destination")
                    val entry = ProjectLibrary.Entry(File(entryPath), initial.projectName)
                    val uri = Uri.parse(targetStr)
                    val out = app.contentResolver.openOutputStream(uri, "wt")
                        ?: error("Cannot open export destination")
                    out.use { stream ->
                        library.archive(
                            entry = entry,
                            output = stream,
                            onProgress = onProgress,
                            isCancelled = isCancelled,
                        )
                    }
                    finishJob(app, jobId, State.SUCCEEDED, 100)
                }
            }
        } catch (_: CancellationException) {
            initial.stagedFilePath?.let { File(it).delete() }
            finishJob(app, jobId, State.CANCELLED, initial.progress, error = "Cancelled")
        } catch (t: Throwable) {
            finishJob(app, jobId, State.FAILED, initial.progress, error = t.message ?: t.javaClass.simpleName)
        }
    }

    private fun liveSessionFiles(app: Context): List<File> = listOf(
        File(app.filesDir, "zoomart_session.json"),
        File(app.filesDir, "zoomart_session.json.bak"),
        File(app.filesDir, "zoomart_crash_session.json"),
    )

    private fun updateProgress(app: Context, jobId: String, pct: Int) {
        val clamped = pct.coerceIn(0, 100)
        var changed = false
        synchronized(this) {
            val cur = records[jobId] ?: return
            if (cur.state == State.RUNNING && cur.progress != clamped) {
                records[jobId] = cur.copy(progress = clamped, updatedAtMs = System.currentTimeMillis())
                changed = true
            }
        }
        if (changed) notifyListeners(app)
    }

    private fun finishJob(
        app: Context,
        jobId: String,
        finalState: State,
        progress: Int,
        error: String? = null,
        entryPath: String? = null,
    ) {
        synchronized(this) {
            val cur = records[jobId] ?: return
            records[jobId] = cur.copy(
                state = finalState,
                progress = progress.coerceIn(0, 100),
                errorMessage = error,
                entryPath = entryPath ?: cur.entryPath,
                updatedAtMs = System.currentTimeMillis(),
            )
            persistLocked(app)
        }
        notifyListeners(app)
    }

    private fun notifyListeners(app: Context) {
        val snapshot = jobs(app)
        mainHandler.post {
            for (l in listeners) l(snapshot)
        }
    }

    private fun syncOsJobSchedule(app: Context) {
        runCatching {
            val scheduler = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val hasPending = synchronized(this) {
                records.values.any { it.state == State.QUEUED || it.state == State.RUNNING }
            }
            if (hasPending) {
                val info = JobInfo.Builder(JOB_ID, ComponentName(app, ArchiveJobService::class.java))
                    .setPersisted(false)
                    .setOverrideDeadline(15_000L)
                    .build()
                scheduler.schedule(info)
            } else {
                scheduler.cancel(JOB_ID)
            }
        }
    }

    fun awaitIdle() {
        runCatching { executor.submit {}.get() }
    }

    internal fun resetForTest(context: Context? = null) {
        awaitIdle()
        synchronized(this) {
            records.clear()
            cancelledIds.clear()
            inFlightIds.clear()
            loadedFromDisk = false
            context?.let {
                val app = it.applicationContext ?: it
                jobsDir(app).deleteRecursively()
            }
        }
    }

    internal fun reloadFromDiskForProcessDeathTest() {
        synchronized(this) {
            records.clear()
            inFlightIds.clear()
            cancelledIds.clear()
            loadedFromDisk = false
        }
    }

    private fun esc(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 32) append(' ') else append(c)
        }
    }
}
