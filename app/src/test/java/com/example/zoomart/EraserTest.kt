package com.example.zoomart

import com.example.zoomart.model.BrushSpec
import com.example.zoomart.model.DrawingViewModel
import com.example.zoomart.model.EraserMode
import com.example.zoomart.model.StrokeData
import com.example.zoomart.model.StrokeEraser
import com.example.zoomart.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EraserTest {

    private fun stroke5(): StrokeData {
        val s = StrokeData()
        s.addPoint(StrokePoint(0f, 0f, 1f))
        s.addPoint(StrokePoint(3f, 0f, 1f))
        s.addPoint(StrokePoint(5f, 0f, 1f))
        s.addPoint(StrokePoint(7f, 0f, 1f))
        s.addPoint(StrokePoint(10f, 0f, 1f))
        return s
    }

    @Test
    fun erasingTheMiddleSplitsIntoTwoFragments() {
        val frags = StrokeEraser.erase(stroke5(), listOf(StrokePoint(5f, 0f, 0f)), 1f)
        assertEquals(2, frags.size)
        assertEquals(2, frags[0].points.size)
        assertEquals(2, frags[1].points.size)
        assertEquals(0f, frags[0].points[0].x, 0.001f)
        assertEquals(10f, frags[1].points[1].x, 0.001f)
    }

    @Test
    fun missingTheStrokeChangesNothing() {
        val frags = StrokeEraser.erase(stroke5(), listOf(StrokePoint(0f, 500f, 0f)), 4f)
        assertEquals(1, frags.size)
        assertEquals(5, frags[0].points.size)
    }

    @Test
    fun erasingEverythingRemovesTheStroke() {
        val s = stroke5()
        val centers = s.points.map { StrokePoint(it.x, it.y, 0f) }
        assertTrue(StrokeEraser.erase(s, centers, 1f).isEmpty())
    }

    @Test
    fun viewModelEraseIsOneUndoStepAndRoundTripsThroughRedo() {
        val vm = DrawingViewModel()
        vm.eraserMode = EraserMode.SLICE
        vm.beginStroke(0f, 0f, 1f)
        vm.extendStroke(3f, 0f, 1f)
        vm.extendStroke(5f, 0f, 1f)
        vm.extendStroke(7f, 0f, 1f)
        vm.extendStroke(10f, 0f, 1f)
        vm.endStroke()
        assertEquals(1, vm.document.activeLayer.strokes.size)

        vm.eraserRadiusWorld = 1f
        vm.beginErase(5f, 0f)
        vm.eraseTo(5.5f, 0f)
        vm.endErase()
        assertEquals(2, vm.document.activeLayer.strokes.size)

        assertTrue(vm.undo())
        assertEquals(1, vm.document.activeLayer.strokes.size)
        assertEquals(5, vm.document.activeLayer.strokes[0].points.size)

        assertTrue(vm.redo())
        assertEquals(2, vm.document.activeLayer.strokes.size)
    }

    @Test
    fun defaultMaskModeAppendsOrderedMaskStrokeAndSupportsUndoRedoAndOverpaint() {
        val vm = DrawingViewModel()
        assertEquals(EraserMode.MASK, vm.eraserMode)
        vm.beginStroke(0f, 0f, 1f)
        vm.extendStroke(40f, 0f, 1f)
        vm.endStroke()
        val original = vm.document.activeLayer.strokes.single()

        vm.eraserRadiusWorld = 12f
        vm.beginErase(10f, 0f)
        assertTrue(vm.eraseTo(25f, 0f))
        vm.endErase()

        val strokesAfterMask = vm.document.activeLayer.strokes
        assertEquals(2, strokesAfterMask.size)
        assertSame(original, strokesAfterMask[0])
        assertTrue(strokesAfterMask[1].isMaskErase)

        // Painting back over an erased region places a fresh stroke AFTER the mask in paint order
        vm.beginStroke(10f, 0f, 1f)
        vm.extendStroke(25f, 0f, 1f)
        vm.endStroke()
        assertEquals(3, vm.document.activeLayer.strokes.size)
        assertFalse(vm.document.activeLayer.strokes[2].isMaskErase)

        assertTrue(vm.undo())
        assertEquals(2, vm.document.activeLayer.strokes.size)
        assertTrue(vm.undo())
        assertEquals(1, vm.document.activeLayer.strokes.size)
        assertTrue(vm.redo())
        assertEquals(2, vm.document.activeLayer.strokes.size)
    }

    @Test
    fun sliceErasePreservesDynamicsCutFlagsArcOffsetAndZOrder() {
        val vm = DrawingViewModel()
        vm.eraserMode = EraserMode.SLICE
        val s1 = StrokeData(BrushSpec(baseWidthWorld = 4f)).apply {
            taper = 0.1f
            renderSeed = 4242L
            addPoint(StrokePoint(0f, 0f, 0.2f, tiltRad = 0.1f, azimuthRad = 0.2f, velocityPxPerSec = 100f))
            addPoint(StrokePoint(100f, 0f, 1.0f, tiltRad = 0.5f, azimuthRad = 1.0f, velocityPxPerSec = 500f))
        }
        val sTop = StrokeData(BrushSpec(baseWidthWorld = 4f)).apply {
            addPoint(StrokePoint(0f, 50f, 1f))
            addPoint(StrokePoint(100f, 50f, 1f))
        }
        vm.document.commitStroke(s1)
        vm.document.commitStroke(sTop)

        vm.eraserRadiusWorld = 3f // effective radius = 3 + 2 = 5 -> cuts at 45 and 55
        vm.beginErase(50f, 0f)
        vm.eraseTo(50f, 0.5f)
        vm.endErase()

        val list = vm.document.activeLayer.strokes
        assertEquals(3, list.size)
        // Z-order preserved: fragments stay below sTop!
        assertSame(sTop, list[2])
        assertFalse(list[0].startCut)
        assertTrue(list[0].endCut)
        assertTrue(list[1].startCut)
        assertFalse(list[1].endCut)
        assertEquals(4242L, list[0].renderSeed)
        assertEquals(4242L, list[1].renderSeed)
        assertEquals(0f, list[0].arcOffset, 0.01f)
        assertEquals(55f, list[1].arcOffset, 0.05f)
        assertTrue(list[0].points.last().tiltRad > 0.1f)
    }
}
