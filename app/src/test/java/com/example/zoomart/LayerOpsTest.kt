package com.example.zoomart

import com.example.zoomart.model.DrawingDocument
import com.example.zoomart.model.LayerBlend
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerOpsTest {

    @Test
    fun addAndRemoveLayersKeepActiveIndexValid() {
        val doc = DrawingDocument()
        doc.addLayerAboveActive()
        assertEquals(3, doc.layers.size)
        assertEquals(2, doc.activeLayerIndex)
        doc.removeLayer(2)
        assertEquals(2, doc.layers.size)
        assertEquals(1, doc.activeLayerIndex)
        doc.removeLayer(0) // removing below active shifts the active index down
        assertEquals(1, doc.layers.size)
        assertEquals(0, doc.activeLayerIndex) // same layer stays active, now at index 0
        doc.removeLayer(0) // last layer is protected
        doc.removeLayer(0)
        assertEquals(1, doc.layers.size)
        doc.setActiveLayer(0)
        assertEquals(0, doc.activeLayerIndex)
    }

    @Test
    fun metadataAndActiveLayerSwitchesPreserveContentRevisionWhileEditsBumpIt() {
        val doc = DrawingDocument()
        val l0 = doc.layers[0]
        val l1 = doc.layers[1]
        val rev0 = l0.contentRevision
        val rev1 = l1.contentRevision

        // Active index, visibility, opacity, lock, blend, alphaLock, clipping, rename do NOT invalidate tile content
        doc.setActiveLayer(0)
        doc.setActiveLayer(1)
        l1.isVisible = false
        doc.setLayerOpacity(1, 0.5f, 1f)
        doc.setLayerLocked(1, true)
        doc.setLayerLocked(1, false)
        doc.setLayerBlend(1, LayerBlend.MULTIPLY)
        doc.setLayerAlphaLock(1, true)
        doc.setLayerClippingMask(1, true)
        doc.renameLayer(1, "Renamed")
        assertEquals(rev0, l0.contentRevision)
        assertEquals(rev1, l1.contentRevision)

        // Content edits bump only the targeted layer revision
        val stroke = StrokeData().apply {
            addPoint(StrokePoint(0f, 0f, 1f))
            addPoint(StrokePoint(20f, 20f, 1f))
        }
        assertTrue(doc.commitStroke(stroke))
        assertEquals(rev0, l0.contentRevision)
        assertTrue(l1.contentRevision > rev1)
        val afterCommitRev1 = l1.contentRevision

        // Undo bumps only the modified layer revision again
        assertTrue(doc.undo())
        assertEquals(rev0, l0.contentRevision)
        assertTrue(l1.contentRevision > afterCommitRev1)
    }
}
