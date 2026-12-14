package com.example.zoomart

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import com.example.zoomart.model.*
import com.example.zoomart.ui.glass.AtelierChromeDrawable
import com.example.zoomart.ui.glass.Brand
import com.example.zoomart.ui.glass.GlassStyle
import com.example.zoomart.ui.glass.Springs
import com.example.zoomart.ui.glass.StudioOverlayTokens
import java.io.File
import java.util.concurrent.Executors

class ProjectLibraryActivity : AppCompatActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var library: ProjectLibrary
    private lateinit var list: LinearLayout
    private lateinit var jobsContainer: LinearLayout
    private lateinit var trashBtn: Button
    private var deleted = false
    private var page = 0
    private var query = ""
    @Volatile private var generation = 0
    private lateinit var thumbnails: com.example.zoomart.ui.ProjectThumbnails
    private var exporting: ProjectLibrary.Entry? = null
    private val seenSucceededJobs = HashSet<String>()

    private val jobListener: (List<ArchiveJobManager.JobRecord>) -> Unit = { records ->
        if (!isDestroyed && !isFinishing) {
            renderJobs(records)
            var newlySucceeded = false
            for (r in records) {
                if (r.state == ArchiveJobManager.State.SUCCEEDED && seenSucceededJobs.add(r.id)) {
                    newlySucceeded = true
                }
            }
            if (newlySucceeded && ::list.isInitialized) refresh()
        }
    }

    private val importFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ArchiveJobManager.enqueueImport(applicationContext, uri, getString(R.string.imported_project))
            Toast.makeText(this, R.string.archive_jobs_started, Toast.LENGTH_SHORT).show()
        }
    }

    private val exportFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val entry = exporting
        if (uri != null && entry != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            ArchiveJobManager.enqueueExport(applicationContext, entry, uri)
            Toast.makeText(this, R.string.archive_jobs_started, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putBoolean("trash", deleted)
        out.putString("exportPath", exporting?.file?.path)
        out.putInt("page", page)
        out.putString("query", query)
        super.onSaveInstanceState(out)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        library = ProjectLibrary(filesDir)
        thumbnails = com.example.zoomart.ui.ProjectThumbnails(this)
        deleted = state?.getBoolean("trash") ?: false
        page = state?.getInt("page") ?: 0
        query = state?.getString("query") ?: ""
        exporting = state?.getString("exportPath")?.let { ProjectLibrary.Entry(File(it), "") }

        for (r in ArchiveJobManager.jobs(applicationContext)) {
            if (r.state == ArchiveJobManager.State.SUCCEEDED) seenSucceededJobs.add(r.id)
        }
        ArchiveJobManager.resumePendingJobs(applicationContext)

        val density = resources.displayMetrics.density
        val minTap = (48 * density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (20 * density).toInt(), (20 * density).toInt(), 0)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.project_library)
            textSize = 28f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
            setTextColor(StudioOverlayTokens.ACCENT_GOLD)
            setPadding(0, 0, 0, (10 * density).toInt())
            ViewCompat.setAccessibilityHeading(this, true)
        })

        val actions = LinearLayout(this)
        fun action(label: Int, run: () -> Unit): Button {
            val btn = Button(this).apply {
                setText(label)
                isAllCaps = false
                textSize = 13f
                minHeight = minTap
                GlassStyle.button(this)
                Springs.attachPressFeedback(this)
                setOnClickListener {
                    Springs.pulse(this)
                    run()
                }
            }
            actions.addView(btn, LinearLayout.LayoutParams(0, -2, 1f).apply {
                marginEnd = (4 * density).toInt()
            })
            return btn
        }
        action(R.string.save_checkpoint) {
            nameDialog(getString(R.string.untitled_project)) { name ->
                work {
                    SessionWriter.awaitIdle()
                    val file = File(filesDir, "zoomart_session.json")
                    val session = SessionWriter.latest(file)
                        ?: SessionJournal.recover(file, File(filesDir, "zoomart_crash_session.json")).session
                        ?: DocumentCodec.fromJson(android.util.AtomicFile(file).openRead().bufferedReader().use { it.readText() })
                    val entry = library.save(name, session)
                    AppSettings.putActiveProjectPath(applicationContext, entry.file.absolutePath)
                }
            }
        }
        action(R.string.import_project) {
            importFile.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        }
        trashBtn = action(if (deleted) R.string.back_to_projects else R.string.trash_projects) {
            deleted = !deleted
            trashBtn.setText(if (deleted) R.string.back_to_projects else R.string.trash_projects)
            refresh()
        }
        action(R.string.cleanup_unused_assets) {
            runOrphanCleanup()
        }
        root.addView(actions)

        jobsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        root.addView(jobsContainer, LinearLayout.LayoutParams(-1, -2))

        root.addView(EditText(this).apply {
            hint = getString(R.string.search_projects)
            contentDescription = getString(R.string.search_projects)
            setTextColor(GlassStyle.TEXT_PRIMARY)
            setHintTextColor(GlassStyle.TEXT_SECONDARY)
            background = AtelierChromeDrawable(
                AtelierChromeDrawable.Style.FROSTED_PILL,
                density,
                isOrnate = false,
                cornerDp = 12f,
            )
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
            isSingleLine = true
            minHeight = minTap
            setText(query)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    query = s.toString(); page = 0; if (::list.isInitialized) refresh()
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = (10 * density).toInt()
            bottomMargin = (10 * density).toInt()
        })

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val scene = FrameLayout(this).apply {
            setBackgroundColor(Brand.BACKGROUND)
            addView(com.example.zoomart.ui.StudioBackdrop(this@ProjectLibraryActivity, impasto = true), FrameLayout.LayoutParams(-1, -1))
            addView(root, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(scene)
        WindowInsetsSupport.apply(root)
        renderJobs(ArchiveJobManager.jobs(applicationContext))
        refresh()
    }

    override fun onStart() {
        super.onStart()
        ArchiveJobManager.addListener(applicationContext, jobListener)
    }

    override fun onStop() {
        ArchiveJobManager.removeListener(jobListener)
        super.onStop()
    }

    private fun runOrphanCleanup() {
        worker.execute {
            val report = runCatching {
                SessionWriter.awaitIdle()
                SessionJournal.flush(300L)
                library.cleanupOrphanedAssets(
                    extraSessionFiles = listOf(
                        File(filesDir, "zoomart_session.json"),
                        File(filesDir, "zoomart_session.json.bak"),
                        File(filesDir, "zoomart_crash_session.json"),
                    )
                )
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val msg = if (report == null) {
                    getString(R.string.project_failed)
                } else if (report.removedFiles == 0 && report.removedDirs == 0) {
                    getString(R.string.cleanup_nothing)
                } else {
                    getString(R.string.cleanup_result, report.removedFiles, (report.reclaimedBytes + 1023L) / 1024L)
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun renderJobs(records: List<ArchiveJobManager.JobRecord>) {
        if (!::jobsContainer.isInitialized) return
        jobsContainer.removeAllViews()
        if (records.isEmpty()) {
            jobsContainer.visibility = View.GONE
            return
        }
        jobsContainer.visibility = View.VISIBLE
        val density = resources.displayMetrics.density
        val minTap = (48 * density).toInt()
        for (job in records.take(4)) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
                background = AtelierChromeDrawable(
                    AtelierChromeDrawable.Style.INACTIVE_CHIP,
                    density,
                    isOrnate = false,
                    cornerDp = 12f,
                )
            }
            val statusText = when (job.state) {
                ArchiveJobManager.State.QUEUED -> getString(R.string.archive_job_queued, job.projectName)
                ArchiveJobManager.State.RUNNING -> if (job.type == ArchiveJobManager.Type.IMPORT) {
                    getString(R.string.archive_job_importing, job.projectName, job.progress)
                } else {
                    getString(R.string.archive_job_exporting, job.projectName, job.progress)
                }
                ArchiveJobManager.State.SUCCEEDED -> if (job.type == ArchiveJobManager.Type.IMPORT) {
                    getString(R.string.archive_job_succeeded_import, job.projectName)
                } else {
                    getString(R.string.archive_job_succeeded_export, job.projectName)
                }
                ArchiveJobManager.State.FAILED -> getString(
                    R.string.archive_job_failed,
                    job.projectName,
                    job.errorMessage ?: getString(R.string.project_failed),
                )
                ArchiveJobManager.State.CANCELLED -> getString(R.string.archive_job_cancelled, job.projectName)
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(TextView(this).apply {
                text = statusText
                textSize = 13f
                setTextColor(GlassStyle.TEXT_PRIMARY)
            }, LinearLayout.LayoutParams(0, -2, 1f))

            when (job.state) {
                ArchiveJobManager.State.QUEUED, ArchiveJobManager.State.RUNNING -> {
                    topRow.addView(Button(this).apply {
                        setText(R.string.cancel_action)
                        contentDescription = getString(R.string.cancel_action)
                        isAllCaps = false
                        minHeight = minTap
                        setOnClickListener { ArchiveJobManager.cancelJob(applicationContext, job.id) }
                    })
                }
                ArchiveJobManager.State.FAILED, ArchiveJobManager.State.CANCELLED -> {
                    topRow.addView(Button(this).apply {
                        setText(R.string.retry_action)
                        contentDescription = getString(R.string.retry_action)
                        isAllCaps = false
                        minHeight = minTap
                        setOnClickListener { ArchiveJobManager.retryJob(applicationContext, job.id) }
                    })
                    topRow.addView(Button(this).apply {
                        setText(R.string.dismiss_action)
                        contentDescription = getString(R.string.dismiss_action)
                        isAllCaps = false
                        minHeight = minTap
                        setOnClickListener { ArchiveJobManager.dismissJob(applicationContext, job.id) }
                    })
                }
                ArchiveJobManager.State.SUCCEEDED -> {
                    topRow.addView(Button(this).apply {
                        setText(R.string.dismiss_action)
                        contentDescription = getString(R.string.dismiss_action)
                        isAllCaps = false
                        minHeight = minTap
                        setOnClickListener { ArchiveJobManager.dismissJob(applicationContext, job.id) }
                    })
                }
            }
            card.addView(topRow)

            if (job.state == ArchiveJobManager.State.QUEUED || job.state == ArchiveJobManager.State.RUNNING) {
                card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = job.progress
                    isIndeterminate = job.state == ArchiveJobManager.State.QUEUED
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (4 * density).toInt() })
            }
            jobsContainer.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (6 * density).toInt() })
        }
    }

    private fun nameDialog(name: String, save: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(name); isSingleLine = true; selectAll()
            filters = arrayOf(android.text.InputFilter.LengthFilter(80))
        }
        AlertDialog.Builder(this).setTitle(R.string.project_name).setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.save_checkpoint) { _, _ -> save(input.text.toString()) }.show()
    }

    private fun work(action: () -> Unit) {
        worker.execute {
            val error = runCatching(action).exceptionOrNull()
            runOnUiThread {
                if (!isDestroyed) {
                    if (error != null) Toast.makeText(this, error.message ?: getString(R.string.project_failed), Toast.LENGTH_LONG).show()
                    refresh()
                }
            }
        }
    }

    private fun refresh() {
        val ticket = ++generation
        val showDeleted = deleted; val filter = query; val requestedPage = page
        list.removeAllViews()
        list.addView(TextView(this).apply { setText(R.string.loading_previews); setTextColor(-1) })
        worker.execute {
            if (ticket != generation || isDestroyed) return@execute
            val result = runCatching { library.entries(showDeleted).filter { it.name.contains(filter, ignoreCase = true) } }
            val entries = result.getOrDefault(emptyList())
            val currentPage = requestedPage.coerceIn(0, ((entries.size - 1) / 24).coerceAtLeast(0))
            val previews = entries.drop(currentPage * 24).take(24).map { entry ->
                entry to if (Thread.currentThread().isInterrupted || ticket != generation) null else thumbnails.load(library, entry)
            }
            runOnUiThread {
                if (isDestroyed || ticket != generation) return@runOnUiThread
                page = currentPage; list.removeAllViews()
                val density = resources.displayMetrics.density
                val cards = ArrayList<View>(previews.size)
                previews.forEach { (entry, preview) ->
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                        setPadding((10 * density).toInt(), (10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
                        isClickable = true; isFocusable = true; contentDescription = entry.name
                        Springs.attachPressFeedback(this)
                        setOnClickListener {
                            Springs.pulse(this)
                            options(entry)
                        }
                        background = AtelierChromeDrawable(
                            AtelierChromeDrawable.Style.FROSTED_CARD,
                            density,
                            isOrnate = false,
                            cornerDp = 14f,
                        )
                    }
                    card.addView(ImageView(this).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setBackgroundColor(StudioOverlayTokens.ORBIT_TEAL)
                        if (preview != null) {
                            clearColorFilter()
                            setImageBitmap(preview)
                        } else {
                            setImageResource(R.drawable.ic_image)
                            setColorFilter(StudioOverlayTokens.ICON_CYAN)
                        }
                        contentDescription = getString(R.string.project_preview, entry.name)
                    }, LinearLayout.LayoutParams((112 * density).toInt(), (84 * density).toInt()))
                    card.addView(TextView(this).apply {
                        text = entry.name + "\n" + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(entry.file.lastModified()))
                        textSize = 15.5f; setTextColor(GlassStyle.TEXT_PRIMARY); setPadding((12 * density).toInt(), 0, 0, 0)
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    cards.add(card)
                    list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * density).toInt() })
                }
                if (cards.isNotEmpty()) {
                    Springs.staggeredEntrance(cards.take(8), stepMs = 30L, offsetDp = 10f)
                }
                if (previews.isEmpty()) list.addView(TextView(this).apply {
                    text = if (result.isFailure) getString(R.string.project_failed) else getString(R.string.no_projects)
                    setTextColor(GlassStyle.TEXT_SECONDARY); textSize = 16f
                    setPadding(0, (12 * density).toInt(), 0, 0)
                })
                if (entries.size > 24) {
                    val paging = LinearLayout(this)
                    paging.addView(Button(this).apply {
                        setText(R.string.previous_page); isEnabled = page > 0
                        minHeight = (48 * density).toInt()
                        setOnClickListener { page--; refresh() }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    paging.addView(Button(this).apply {
                        setText(R.string.next_page); isEnabled = (page + 1) * 24 < entries.size
                        minHeight = (48 * density).toInt()
                        setOnClickListener { page++; refresh() }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    list.addView(paging)
                }
            }
        }
    }

    private fun options(entry: ProjectLibrary.Entry) {
        if (deleted) {
            val labels = arrayOf(getString(R.string.restore_project), getString(R.string.delete_permanently))
            AlertDialog.Builder(this).setTitle(entry.name)
                .setItems(labels) { _, which ->
                    if (which == 0) {
                        work { library.moveToTrash(entry, true) }
                    } else {
                        AlertDialog.Builder(this).setMessage(R.string.delete_permanently_confirm)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.delete_permanently) { _, _ ->
                                work {
                                    clearActiveLinkIfMatches(entry.file)
                                    library.deletePermanently(entry)
                                    library.cleanupOrphanedAssets(
                                        extraSessionFiles = listOf(
                                            File(filesDir, "zoomart_session.json"),
                                            File(filesDir, "zoomart_session.json.bak"),
                                            File(filesDir, "zoomart_crash_session.json"),
                                        )
                                    )
                                }
                            }.show()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null).show()
            return
        }
        val labels = intArrayOf(R.string.open_project, R.string.rename_project, R.string.duplicate_project, R.string.export_project, R.string.trash_projects)
        AlertDialog.Builder(this).setTitle(entry.name).setItems(labels.map { getString(it) }.toTypedArray()) { _, which ->
            when (which) {
                0 -> {
                    startActivity(Intent(this, MainActivity::class.java).putExtra("zoomart.project", entry.file.absolutePath).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    overridePendingTransition(
                        if (Springs.enabled()) android.R.anim.fade_in else 0,
                        if (Springs.enabled()) android.R.anim.fade_out else 0,
                    )
                    finish()
                }
                1 -> nameDialog(entry.name) { work { library.rename(entry, it) } }
                2 -> work { library.save("${entry.name} · ${getString(R.string.copy_suffix)}", library.read(entry)) }
                3 -> {
                    exporting = entry
                    exportFile.launch(entry.name.replace(Regex("[^a-zA-Z0-9 _-]"), "_") + ".zoomart")
                }
                4 -> AlertDialog.Builder(this).setMessage(R.string.trash_confirmation).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.trash_projects) { _, _ ->
                        work {
                            clearActiveLinkIfMatches(entry.file)
                            library.moveToTrash(entry)
                        }
                    }.show()
            }
        }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun clearActiveLinkIfMatches(file: File) {
        val activePath = AppSettings.getActiveProjectPath(applicationContext) ?: return
        val matches = runCatching {
            File(activePath).canonicalFile == file.canonicalFile
        }.getOrDefault(false)
        if (matches) {
            AppSettings.putActiveProjectPath(applicationContext, null)
        }
    }

    override fun onDestroy() {
        generation++
        worker.shutdownNow()
        super.onDestroy()
    }
}
