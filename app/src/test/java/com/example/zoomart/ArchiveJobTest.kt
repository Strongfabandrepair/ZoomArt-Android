package com.example.zoomart

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.ArchiveJobManager
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.PlacedImage
import com.example.zoomart.model.ProjectLibrary
import com.example.zoomart.model.SessionJournal
import com.example.zoomart.model.SessionWriter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveJobTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ArchiveJobManager.resetForTest(context)
        File(context.filesDir, "project_library").deleteRecursively()
        File(context.filesDir, "imports").deleteRecursively()
        File(context.filesDir, "project_backups").deleteRecursively()
        File(context.filesDir, "zoomart_session.json").delete()
        SessionJournal.clear(File(context.filesDir, "zoomart_session.json"))
    }

    @After
    fun tearDown() {
        ArchiveJobManager.resetForTest(context)
    }

    private fun buildSampleArchiveFile(name: String): File {
        val scratchRoot = File(context.filesDir, "archive-src-${UUID.randomUUID()}").apply { mkdirs() }
        val srcLib = ProjectLibrary(scratchRoot)
        val asset = File(scratchRoot, "imports/sample.png").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(10, 20, 30, 40, 50))
        }
        val vm = DrawingViewModel()
        vm.document.activeLayer.images.add(PlacedImage("imports/sample.png", 0f, 0f, 100f, 80f))
        val entry = srcLib.save(name, SessionWriter.capture(vm.document, vm.camera))
        val out = File(context.cacheDir, "${UUID.randomUUID()}.zoomart")
        out.outputStream().use { srcLib.archive(entry, it) }
        scratchRoot.deleteRecursively()
        return out
    }

    private fun children(v: View): List<View> = listOf(v) +
        if (v is ViewGroup) (0 until v.childCount).flatMap { children(v.getChildAt(it)) } else emptyList()

    @Test
    fun stagedImportRunsInBackgroundSurvivesActivityRecreationAndUpdatesProgress() {
        val archiveFile = buildSampleArchiveFile("Background Import")
        val controller = Robolectric.buildActivity(ProjectLibraryActivity::class.java).setup()
        controller.get().recreate()

        val progressSnapshots = ArrayList<Int>()
        ArchiveJobManager.addListener(context) { jobs ->
            jobs.firstOrNull()?.let { progressSnapshots.add(it.progress) }
        }

        val rec = ArchiveJobManager.enqueueImport(context, Uri.fromFile(archiveFile), "Restored Art")
        ArchiveJobManager.awaitIdle()
        shadowOf(Looper.getMainLooper()).idle()

        val finalJob = ArchiveJobManager.jobs(context).first { it.id == rec.id }
        assertEquals(ArchiveJobManager.State.SUCCEEDED, finalJob.state)
        assertEquals(100, finalJob.progress)
        assertTrue(progressSnapshots.any { it == 100 })
        val entries = ProjectLibrary(context.filesDir).entries()
        assertEquals(1, entries.size)
        assertEquals("Restored Art", entries.single().name)

        controller.pause().stop().destroy()
        archiveFile.delete()
    }

    @Test
    fun interruptedRunningJobResumesAfterSimulatedProcessDeath() {
        val archiveFile = buildSampleArchiveFile("Resumable Art")
        val jobsDir = File(context.filesDir, "archive_jobs").apply { mkdirs() }
        val stage = File(jobsDir, "interrupted-1.stage.zip")
        archiveFile.copyTo(stage, overwrite = true)

        // Simulate process killed mid-job: persisted record is left in RUNNING state
        File(jobsDir, "jobs.json").writeText(
            """{"jobs":[{"id":"interrupted-1","type":"IMPORT","state":"RUNNING","progress":42,"projectName":"Resumed After Kill","stagedFilePath":"${stage.absolutePath.replace("\\", "\\\\")}","attemptCount":1,"createdAtMs":1000,"updatedAtMs":1000}]}"""
        )
        ArchiveJobManager.reloadFromDiskForProcessDeathTest()

        // Booting ProjectLibraryActivity triggers resumePendingJobs automatically
        val controller = Robolectric.buildActivity(ProjectLibraryActivity::class.java).setup()
        ArchiveJobManager.awaitIdle()
        shadowOf(Looper.getMainLooper()).idle()

        val resumed = ArchiveJobManager.jobs(context).first { it.id == "interrupted-1" }
        assertEquals(ArchiveJobManager.State.SUCCEEDED, resumed.state)
        assertEquals(2, resumed.attemptCount)
        assertEquals("Resumed After Kill", ProjectLibrary(context.filesDir).entries().single().name)
        assertFalse("Stage zip deleted after completion", stage.exists())

        controller.pause().stop().destroy()
        archiveFile.delete()
    }

    @Test
    fun failedExportCanBeRetriedFromUiAndSucceeds() {
        val lib = ProjectLibrary(context.filesDir)
        val vm = DrawingViewModel()
        vm.beginStroke(0f, 0f, 1f); vm.extendStroke(20f, 20f, 1f); vm.endStroke()
        val entry = lib.save("Retry Export", SessionWriter.capture(vm.document, vm.camera))

        val outFile = File(context.cacheDir, "export_retry_${UUID.randomUUID()}.zoomart")
        // Make parent path a regular file or directory collision so first attempt fails
        val blockedDir = File(context.cacheDir, "blocked_${UUID.randomUUID()}").apply { writeText("not a dir") }
        val badTarget = File(blockedDir, "out.zoomart")

        val job = ArchiveJobManager.enqueueExport(context, entry, Uri.fromFile(badTarget))
        ArchiveJobManager.awaitIdle()
        shadowOf(Looper.getMainLooper()).idle()

        val failed = ArchiveJobManager.jobs(context).first { it.id == job.id }
        assertEquals(ArchiveJobManager.State.FAILED, failed.state)

        // Show in ProjectLibraryActivity, verify Retry button exists, fix destination and click Retry
        val controller = Robolectric.buildActivity(ProjectLibraryActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()

        // Fix the target path so retry succeeds
        blockedDir.delete()
        blockedDir.mkdirs()

        val retryBtn = children(controller.get().window.decorView)
            .filterIsInstance<Button>()
            .first { it.text.toString() == context.getString(R.string.retry_action) }
        retryBtn.performClick()
        ArchiveJobManager.awaitIdle()
        shadowOf(Looper.getMainLooper()).idle()

        val retried = ArchiveJobManager.jobs(context).first { it.id == job.id }
        assertEquals(ArchiveJobManager.State.SUCCEEDED, retried.state)
        assertEquals(2, retried.attemptCount)
        assertTrue(badTarget.isFile && badTarget.length() > 50)

        controller.pause().stop().destroy()
        outFile.delete()
        blockedDir.deleteRecursively()
    }

    @Test
    fun orphanedAssetCleanupDeletesUnreferencedAssetsAndKeepsAllReferencedOnes() {
        val lib = ProjectLibrary(context.filesDir)

        fun createImg(rel: String, data: ByteArray = byteArrayOf(1, 2, 3)) {
            File(context.filesDir, rel).apply {
                parentFile!!.mkdirs()
                writeBytes(data)
            }
        }

        // Referenced by active library project
        createImg("imports/active/a.png")
        val vmActive = DrawingViewModel()
        vmActive.document.activeLayer.images.add(PlacedImage("imports/active/a.png", 0f, 0f, 10f, 10f))
        lib.save("Active", SessionWriter.capture(vmActive.document, vmActive.camera))

        // Referenced by trashed project
        createImg("imports/trashed/t.png")
        val vmTrash = DrawingViewModel()
        vmTrash.document.activeLayer.images.add(PlacedImage("imports/trashed/t.png", 0f, 0f, 10f, 10f))
        val trashedEntry = lib.save("Trashed", SessionWriter.capture(vmTrash.document, vmTrash.camera))
        lib.moveToTrash(trashedEntry)

        // Referenced by live session
        createImg("fill_live.png")
        val vmLive = DrawingViewModel()
        vmLive.document.activeLayer.images.add(PlacedImage("fill_live.png", 0f, 0f, 10f, 10f))
        val liveSession = File(context.filesDir, "zoomart_session.json")
        SessionWriter.write(liveSession, SessionWriter.capture(vmLive.document, vmLive.camera))

        // Orphaned files + stale staging directory
        createImg("imports/orphan_dir/orphan.png", ByteArray(256))
        createImg("imports/imp_orphan.png", ByteArray(128))
        createImg("fill_orphan.png", ByteArray(64))
        val staleStage = File(context.filesDir, "project_library/.import-stale").apply { mkdirs() }
        File(staleStage, "temp.png").writeBytes(ByteArray(32))

        val report = lib.cleanupOrphanedAssets(extraSessionFiles = listOf(liveSession))
        assertEquals(4, report.removedFiles)
        assertTrue(report.reclaimedBytes >= 256 + 128 + 64 + 32)
        assertFalse(File(context.filesDir, "imports/orphan_dir/orphan.png").exists())
        assertFalse(File(context.filesDir, "imports/imp_orphan.png").exists())
        assertFalse(File(context.filesDir, "fill_orphan.png").exists())
        assertFalse(staleStage.exists())

        // All referenced files must stay intact
        assertTrue(File(context.filesDir, "imports/active/a.png").exists())
        assertTrue(File(context.filesDir, "imports/trashed/t.png").exists())
        assertTrue(File(context.filesDir, "fill_live.png").exists())

        // Corrupt document check aborts cleanup conservatively
        File(context.filesDir, "project_library/corrupt.json").writeText("{bad json")
        createImg("imports/should_stay_when_corrupt.png", ByteArray(16))
        val aborted = lib.cleanupOrphanedAssets(extraSessionFiles = listOf(liveSession))
        assertEquals(0, aborted.removedFiles)
        assertTrue(File(context.filesDir, "imports/should_stay_when_corrupt.png").exists())
    }
}
