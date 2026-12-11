package com.example.zoomart

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.Camera
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.SessionJournal
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.model.ShapeData
import com.example.zoomart.model.ShapeType
import com.example.zoomart.model.SmudgeData
import com.example.zoomart.model.StampData
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokePoint
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DurabilityFaultInjectionTest {

    private fun tempSessionFile(): File {
        val dir = File(
            ApplicationProvider.getApplicationContext<Context>().filesDir,
            "durability-${UUID.randomUUID()}",
        ).apply { mkdirs() }
        return File(dir, "zoomart_session.json")
    }

    @After
    fun tearDown() {
        SessionWriter.faultInjector = null
        SessionJournal.faultInjector = null
        SessionWriter.resetInMemoryForProcessDeathTest()
        SessionJournal.resetInMemoryForTest()
    }

    @Test
    fun cowSnapshotSharesImmutablePointBufferAndIsolatesMutations() {
        val vm = DrawingViewModel()
        repeat(5000) { n ->
            val s = StrokeData(BrushSpec(baseWidthWorld = 4f))
            repeat(40) { p ->
                s.addPoint(StrokePoint(n * 2f + p * 0.25f, p.toFloat(), 0.7f))
            }
            vm.document.commitStroke(s)
        }

        val snap = SessionWriter.capture(vm.document, vm.camera)
        val orig0 = vm.document.activeLayer.strokes[0]
        val snap0 = snap.document.activeLayer.strokes[0]
        assertTrue("CoW snapshot must share point buffer without UI-thread copy", orig0.sharesPointBufferWith(snap0))
        assertEquals(40, snap0.points.size)

        // Mutating original via addPoint detaches cleanly
        orig0.addPoint(StrokePoint(999f, 888f, 1f))
        assertFalse("Mutation must detach original from snapshot buffer", orig0.sharesPointBufferWith(snap0))
        assertEquals(41, orig0.points.size)
        assertEquals(40, snap0.points.size)

        // Mutating original via setPoints also isolates snapshot
        val orig1 = vm.document.activeLayer.strokes[1]
        val snap1 = snap.document.activeLayer.strokes[1]
        assertTrue(orig1.sharesPointBufferWith(snap1))
        orig1.setPoints(listOf(StrokePoint(-5f, -5f, 0.5f), StrokePoint(5f, 5f, 0.5f)))
        assertFalse(orig1.sharesPointBufferWith(snap1))
        assertEquals(2, orig1.points.size)
        assertEquals(40, snap1.points.size)
    }

    @Test
    fun processDeathBeforeCheckpointRecoversCommittedStrokesShapesSmudgesAndZoomLevels() {
        val sessionFile = tempSessionFile()
        val vm = DrawingViewModel()
        vm.beginStroke(0f, 0f, 0.9f)
        vm.extendStroke(25f, 25f, 0.9f)
        vm.endStroke()
        // Base checkpoint written with 1 stroke
        SessionWriter.write(sessionFile, SessionWriter.capture(vm.document, vm.camera))

        // Simulate continued work WITHOUT another checkpoint write:
        // Promote into child zoom level and draw symmetry strokes + shape + smudge
        vm.camera.zoomAt(100f, 100f, 150f)
        assertTrue(vm.camera.applyLevelTransitions(100f, 100f))
        val childLevelId = vm.camera.level.id
        assertTrue(childLevelId != 0L)

        val s1 = StrokeData(BrushSpec(color = 0xFFE5484D.toInt())).apply {
            levelId = childLevelId
            addPoint(StrokePoint(1f, 2f, 0.8f))
            addPoint(StrokePoint(10f, 12f, 0.8f))
        }
        val s2 = StrokeData(BrushSpec(color = 0xFFE5484D.toInt())).apply {
            levelId = childLevelId
            addPoint(StrokePoint(-1f, -2f, 0.8f))
            addPoint(StrokePoint(-10f, -12f, 0.8f))
        }
        SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s1, s2), vm.camera, vm.document.levelTree, async = false)

        val shape = ShapeData(ShapeType.STAR, childLevelId).apply {
            setAnchors(0f, 0f, 50f, 50f)
            fillColor = 0xFF30A46C.toInt()
        }
        SessionJournal.appendShape(sessionFile, 1, shape, vm.camera, vm.document.levelTree, async = false)

        val smudge = SmudgeData(childLevelId).apply {
            stamps.add(StampData(4f, 5f, 8f, 0xFF2E66F6.toInt(), 0.7f))
        }
        SessionJournal.appendSmudge(sessionFile, 1, smudge, vm.camera, vm.document.levelTree, async = false)

        // Simulate abrupt process death
        SessionWriter.resetInMemoryForProcessDeathTest()
        SessionJournal.resetInMemoryForTest()

        val result = SessionJournal.recover(sessionFile)
        assertNotNull(result.session)
        assertFalse(result.recoveredFromCrash)
        assertFalse(result.ignoredCorruptTail)
        assertEquals(3, result.replayedJournalEntries)

        val recoveredDoc = result.session!!.document
        assertEquals(3, recoveredDoc.layers[1].strokes.size)
        assertEquals(1, recoveredDoc.layers[1].shapes.size)
        assertEquals(1, recoveredDoc.layers[1].smudges.size)
        assertEquals(childLevelId, result.session!!.camera.level.id)
        assertEquals(3, recoveredDoc.strokeIndex.queryVisibleLevel(childLevelId, -50f, -50f, 50f, 50f).size +
            recoveredDoc.strokeIndex.queryVisible(0f, 0f, 30f, 30f).size)
    }

    @Test
    fun tornTailAndCorruptCrcRecordsAreSafelyIgnoredWhilePreservingValidEntries() {
        val sessionFile = tempSessionFile()
        val vm = DrawingViewModel()

        val s1 = StrokeData().apply {
            addPoint(StrokePoint(0f, 0f, 1f)); addPoint(StrokePoint(10f, 0f, 1f))
        }
        val s2 = StrokeData().apply {
            addPoint(StrokePoint(0f, 20f, 1f)); addPoint(StrokePoint(10f, 20f, 1f))
        }
        SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s1), vm.camera, vm.document.levelTree, async = false)
        SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s2), vm.camera, vm.document.levelTree, async = false)

        // Append a corrupt-CRC line and a torn line simulating mid-write crash
        SessionJournal.journalFile(sessionFile).appendText("ZJR1|3|deadbeef|STROKE_GROUP|{\"layerIndex\":1}\n")
        SessionJournal.journalFile(sessionFile).appendText("ZJR1|4|00000000|SHAPE|{\"incomplete")
        SessionJournal.resetInMemoryForTest()

        val recovered = SessionJournal.recover(sessionFile)
        assertTrue(recovered.ignoredCorruptTail)
        assertEquals(2, recovered.replayedJournalEntries)
        assertEquals(2, recovered.session!!.document.layers[1].strokes.size)
    }

    @Test
    fun faultBeforeAtomicMovePreservesPreviousCheckpointAndJournalRecoversLatest() {
        val sessionFile = tempSessionFile()
        val vm = DrawingViewModel()
        vm.beginStroke(0f, 0f, 1f); vm.extendStroke(10f, 0f, 1f); vm.endStroke()
        SessionWriter.write(sessionFile, SessionWriter.capture(vm.document, vm.camera))

        // Second stroke logged to journal
        vm.beginStroke(0f, 30f, 1f); vm.extendStroke(15f, 30f, 1f); vm.endStroke()
        val s2 = vm.document.activeLayer.strokes.last().cowCopy()
        SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s2), vm.camera, vm.document.levelTree, async = false)

        // Inject failure right before Files.move
        SessionWriter.faultInjector = SessionWriter.FaultInjector(
            beforeAtomicMove = { throw IOException("Simulated power loss before atomic move") },
        )
        assertThrows(IOException::class.java) {
            SessionWriter.write(sessionFile, SessionWriter.capture(vm.document, vm.camera))
        }
        SessionWriter.faultInjector = null

        // Base sessionFile must still hold v1 (1 stroke), intact
        assertEquals(1, DocumentCodec.fromJson(sessionFile.readText()).document.layers[1].strokes.size)

        // Journal recovery yields BOTH strokes
        SessionJournal.resetInMemoryForTest()
        val recovered = SessionJournal.recover(sessionFile)
        assertEquals(2, recovered.session!!.document.layers[1].strokes.size)
        assertEquals(1, recovered.replayedJournalEntries)
    }

    @Test
    fun faultAfterAtomicMoveBeforeCompactionDoesNotDoubleReplayStrokes() {
        val sessionFile = tempSessionFile()
        val vm = DrawingViewModel()
        SessionWriter.write(sessionFile, SessionWriter.capture(vm.document, vm.camera), checkpointSeq = 0L)

        vm.beginStroke(5f, 5f, 1f); vm.extendStroke(25f, 5f, 1f); vm.endStroke()
        val s1 = vm.document.activeLayer.strokes.last().cowCopy()
        val seq1 = SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s1), vm.camera, vm.document.levelTree, async = false)

        // Crash right after ATOMIC_MOVE succeeds, before compactUpTo runs!
        SessionWriter.faultInjector = SessionWriter.FaultInjector(
            afterAtomicMoveBeforeCompact = { throw IOException("Crash after move before compact") },
        )
        assertThrows(IOException::class.java) {
            SessionWriter.write(sessionFile, SessionWriter.capture(vm.document, vm.camera), checkpointSeq = seq1)
        }
        SessionWriter.faultInjector = null

        // Later a second stroke is logged at seq2
        val s2 = StrokeData().apply {
            addPoint(StrokePoint(0f, 50f, 1f)); addPoint(StrokePoint(20f, 50f, 1f))
        }
        SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s2), vm.camera, vm.document.levelTree, async = false)

        SessionWriter.resetInMemoryForProcessDeathTest()
        SessionJournal.resetInMemoryForTest()

        // Must NOT replay seq1 on top of sessionFile (which already contains s1)!
        val recovered = SessionJournal.recover(sessionFile)
        assertEquals(1, recovered.replayedJournalEntries)
        assertEquals(2, recovered.session!!.document.layers[1].strokes.size)
    }

    @Test
    fun checkpointCompactionPrunesCommittedEntriesAndKeepsNewerOnes() {
        val sessionFile = tempSessionFile()
        val vm = DrawingViewModel()
        val s1 = StrokeData().apply { addPoint(StrokePoint(0f, 0f, 1f)); addPoint(StrokePoint(5f, 0f, 1f)) }
        val s2 = StrokeData().apply { addPoint(StrokePoint(0f, 10f, 1f)); addPoint(StrokePoint(5f, 10f, 1f)) }
        val seq1 = SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s1), vm.camera, vm.document.levelTree, async = false)
        vm.document.commitStroke(s1)
        val snap1 = SessionWriter.capture(vm.document, vm.camera)

        val seq2 = SessionJournal.appendStrokeGroup(sessionFile, 1, listOf(s2), vm.camera, vm.document.levelTree, async = false)
        vm.document.commitStroke(s2)

        // Compact at seq1 -> seq2 remains in journal
        SessionWriter.write(sessionFile, snap1, checkpointSeq = seq1)
        val jf = SessionJournal.journalFile(sessionFile)
        assertTrue(jf.exists())
        val linesAfter1 = jf.readLines().filter { it.isNotBlank() }
        assertEquals(1, linesAfter1.size)
        assertTrue(linesAfter1[0].startsWith("ZJR1|$seq2|"))

        // Compact at seq2 -> journal file removed
        SessionWriter.write(sessionFile, SessionWriter.capture(vm.document, vm.camera), checkpointSeq = seq2)
        assertFalse(jf.exists())
    }

    @Test
    fun mainActivityRecoversCommittedStrokesAfterAbruptProcessKillBeforeSave() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val mainSession = File(ctx.filesDir, "zoomart_session.json")
        SessionJournal.clear(mainSession)
        mainSession.delete()
        File(ctx.filesDir, "zoomart_crash_session.json").delete()
        AppSettings.putAutosaveMs(ctx, 0L)

        // Launch, draw strokes WITHOUT calling pause/save, flush journal, simulate process death
        val c1 = Robolectric.buildActivity(MainActivity::class.java).setup()
        val vm1 = c1.get().canvasView.viewModel
        vm1.beginStroke(10f, 10f, 1f); vm1.extendStroke(40f, 20f, 1f); vm1.endStroke()
        vm1.beginStroke(50f, 10f, 1f); vm1.extendStroke(80f, 20f, 1f); vm1.endStroke()
        SessionJournal.flush(2000L)
        assertFalse("sessionFile must not exist before checkpoint save", mainSession.exists())
        assertTrue("TitleActivity must detect resumable journal", AppSettings.hasResumeableSession(ctx))

        // Simulate abrupt SIGKILL (no onPause)
        SessionWriter.resetInMemoryForProcessDeathTest()
        SessionJournal.resetInMemoryForTest()

        // Relaunch fresh MainActivity
        val c2 = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val recoveredStrokes = c2.get().canvasView.viewModel.document.activeLayer.strokes.size
            assertEquals(2, recoveredStrokes)
        } finally {
            c2.pause().stop().destroy()
            SessionWriter.awaitIdle()
            SessionJournal.flush(2000L)
        }
    }
}
