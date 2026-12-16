package com.example.zoomart

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.SessionJournal
import com.example.zoomart.model.SessionWriter
import com.example.zoomart.ui.LayersPanel
import com.example.zoomart.ui.ZoomableCanvasView
import com.example.zoomart.ui.glass.BackdropSnapshotter
import com.example.zoomart.ui.glass.FloatingPanel
import com.example.zoomart.ui.glass.OverlayLayer
import java.io.File

/** Debug-only isolated hardware-rendering host. Never opens the user's session. */
class DrawingProfileActivity : Activity() {
    lateinit var canvas: ZoomableCanvasView

    class LatencyHarness(
        val overlay: OverlayLayer,
        val snapshotter: BackdropSnapshotter,
        val layersPanel: LayersPanel,
        val layersShell: FloatingPanel,
        val probeSessionFile: File,
    )

    override fun onCreate(state: Bundle?) {
        super.onCreate(state);canvas=ZoomableCanvasView(this);setContentView(canvas)
    }

    /** Attaches OverlayLayer + FloatingPanel(LayersPanel) + isolated cache-dir SessionJournal mirror for latency profiling. */
    fun attachPopoverAndLayersHarness(): LatencyHarness {
        (canvas.parent as? ViewGroup)?.removeView(canvas)
        val root = FrameLayout(this)
        root.addView(canvas, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val overlay = OverlayLayer(this)
        root.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)

        val snapshotter = BackdropSnapshotter(canvas)
        lateinit var layersShell: FloatingPanel
        lateinit var layersPanel: LayersPanel
        layersPanel = LayersPanel(this, canvas) {
            if (layersShell.isShowing) layersPanel.refresh()
        }
        layersShell = FloatingPanel(this, "LatencyLayersPanel", { p -> snapshotter.snapshot(p) }).apply {
            snapshotStatusProvider = { p -> snapshotter.snapshotWithStatus(p) }
        }
        layersShell.setContent(layersPanel)
        overlay.addShell(layersShell, Gravity.END or Gravity.CENTER_VERTICAL)

        val probeFile = File(cacheDir, "latency_probe_session.json")
        SessionJournal.clear(probeFile)
        canvas.viewModel.document.onMutationCommitted = { event ->
            val vm = canvas.viewModel
            when (event) {
                is DrawingDocument.MutationEvent.StrokeGroupAdded ->
                    SessionJournal.appendStrokeGroup(probeFile, event.layerIndex, event.strokes, vm.camera, vm.document.levelTree)
                is DrawingDocument.MutationEvent.ShapeAdded ->
                    SessionJournal.appendShape(probeFile, event.layerIndex, event.shape, vm.camera, vm.document.levelTree)
                is DrawingDocument.MutationEvent.SmudgeAdded ->
                    SessionJournal.appendSmudge(probeFile, event.layerIndex, event.smudge, vm.camera, vm.document.levelTree)
                DrawingDocument.MutationEvent.SnapshotNeeded ->
                    SessionJournal.enqueueSnapshot(probeFile, SessionWriter.capture(vm.document, vm.camera))
            }
        }
        return LatencyHarness(overlay, snapshotter, layersPanel, layersShell, probeFile)
    }
}
