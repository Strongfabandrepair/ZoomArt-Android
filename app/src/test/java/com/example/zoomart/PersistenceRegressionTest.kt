package com.example.zoomart

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.zoomart.model.DocumentCodec
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.PredictiveStrokeEngine
import com.example.zoomart.model.StrokePoint
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersistenceRegressionTest {
    @Test fun disabledAutosaveWaitsForPauseAndPauseStillSaves() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AppSettings.putAutosaveMs(context, 0L)
        val file = File(context.filesDir, "zoomart_session.json")
        file.delete()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(16))
        assertFalse(file.exists())
        controller.pause()
        com.example.zoomart.model.SessionWriter.awaitIdle()
        assertNotNull(DocumentCodec.fromJson(file.readText()))
        controller.stop().destroy()
    }

    @Test fun newProjectIntentDoesNotEraseArtworkOnActivityRecreation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(context, MainActivity::class.java).putExtra("zoomart.mode", "new")
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val vm = controller.get().canvasView.viewModel
        vm.beginStroke(10f, 10f, 1f); vm.extendStroke(30f, 30f, 1f); vm.endStroke()
        controller.recreate()
        assertEquals(1, controller.get().canvasView.viewModel.document.activeLayer.strokes.size)
        controller.pause().stop().destroy()
    }

    @Test fun recoveredCrashIsDurablySavedBeforeRecoveryFileIsRemoved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = DrawingViewModel()
        vm.beginStroke(1f, 2f, 1f); vm.extendStroke(3f, 4f, 1f); vm.endStroke()
        val crash = File(context.filesDir, "zoomart_crash_session.json")
        crash.writeText(vm.serialize())
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertFalse(crash.exists())
        val saved = DocumentCodec.fromJson(File(context.filesDir, "zoomart_session.json").readText())
        assertEquals(1, saved.document.activeLayer.strokes.size)
        controller.pause().stop().destroy()
    }

    @Test fun predictivePolygonAndStarStrokesRoundTripWithoutSchemaBreakage() {
        val vm = DrawingViewModel()
        vm.predictiveStrokeLevel = 5
        vm.beginStrokeAtScreen(100f, 100f, 0.8f)
        val starVerts = (0 until 10).map { k ->
            val r = if (k % 2 == 0) 90f else 40f
            val a = (-Math.PI / 2.0 + k * Math.PI / 5.0).toFloat()
            StrokePoint(200f + kotlin.math.cos(a) * r, 200f + kotlin.math.sin(a) * r, 0.8f)
        }
        val starPts = ArrayList<StrokePoint>()
        for (i in starVerts.indices) {
            val a = starVerts[i]
            val b = starVerts[(i + 1) % starVerts.size]
            for (s in 0 until 8) {
                val t = s / 8f
                starPts.add(StrokePoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, 0.8f))
            }
        }
        starPts.add(starPts.first().copy())
        val finalized = PredictiveStrokeEngine.finalizeStroke(starPts, 5)
        assertEquals(PredictiveStrokeEngine.RecognizedShape.STAR, finalized.recognized)

        vm.inProgress!!.setPoints(finalized.points)
        val committed = vm.endStroke()!!
        val json = vm.serialize()
        val restored = DocumentCodec.fromJson(json)
        assertEquals(1, restored.document.activeLayer.strokes.size)
        assertEquals(committed.points.size, restored.document.activeLayer.strokes[0].points.size)
        assertEquals(json, DocumentCodec.toJson(restored.document, restored.camera))
    }

    @Test fun openingAndSafeDismissingOverlaysLeavesSavedSessionByteIdentical() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val main = controller.get()
            val vm = main.canvasView.viewModel
            vm.beginStroke(12f, 14f, 0.8f)
            vm.extendStroke(44f, 52f, 0.8f)
            vm.endStroke()
            val baselineJson = vm.serialize()

            val toggleShapes = MainActivity::class.java.getDeclaredMethod("toggleShapesTool").apply { isAccessible = true }
            toggleShapes.invoke(main)
            vm.beginShapeGesture(5f, 5f)
            vm.extendShapeGesture(40f, 40f)
            assertTrue(main.dismissTopOverlayIfOpen())

            val toggleBlend = MainActivity::class.java.getDeclaredMethod("toggleBlendTool").apply { isAccessible = true }
            toggleBlend.invoke(main)
            assertTrue(main.dismissTopOverlayIfOpen())

            main.brushStudioModal.openFor(null, vm.currentBrush)
            main.brushStudioModal.cancelAndClose()

            main.openHudCustomize()
            main.hudCustomizeModal.cancelAndClose()

            assertEquals(baselineJson, vm.serialize())
        } finally {
            controller.pause().stop().destroy()
            com.example.zoomart.model.SessionWriter.awaitIdle()
        }
    }
}
