package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class CalibrationDraftTest {
    private val points=listOf(V2(.1,.8),V2(.9,.8),V2(.75,.2),V2(.25,.2))
    private fun draft()=CalibrationDraft(3.0,10.0).apply {this@CalibrationDraftTest.points.forEach {add(it)}}
    @Test fun completeDraftCanBeReviewedBeforeItBecomesAMetricModel() {
        val draft=draft();val result=draft.assess(540,960)
        assertTrue(result.toString(),result.usable);assertEquals(6,result.grid().size);assertNotNull(result.metresPerPixel)
    }
    @Test fun crossedCornersCanBeRepairedWithoutReenteringEverything() {
        val draft=draft();draft.move(0,points[2]);assertFalse(draft.assess(540,960).usable)
        assertEquals(4,draft.points.size)
        draft.move(0,points[0]);assertTrue(draft.assess(540,960).usable)
    }
    @Test fun undoAndResetKeepTheMeasuredDimensions() {
        val draft=draft();draft.undo();assertEquals(3,draft.points.size);assertFalse(draft.assess(540,960).usable)
        draft.add(points[3]);assertTrue(draft.assess(540,960).usable)
        draft.clear();assertEquals(3.0,draft.width,1e-8);assertEquals(10.0,draft.length,1e-8)
    }
    @Test fun rejectsOffImageAndNonFinitePoints() {
        val draft=CalibrationDraft(3.0,10.0)
        assertFalse(draft.add(V2(-.1,.5)));assertFalse(draft.add(V2(.2,Double.NaN)));assertTrue(draft.points.isEmpty())
    }
    @Test fun commaAndDotDimensionsAreAcceptedWithoutGuessingMissingInput() {
        assertEquals(2.5,CalibrationDraft.parseDimension("2,5")!!,1e-8)
        assertEquals(2.5,CalibrationDraft.parseDimension("2.5")!!,1e-8)
        assertNull(CalibrationDraft.parseDimension(""));assertNull(CalibrationDraft.parseDimension("NaN"))
    }
    @Test fun missingResolutionAndTinyFarEdgesPreventApplyingCalibration() {
        assertFalse(draft().assess(0,0).usable)
        val narrow=CalibrationDraft(3.0,10.0)
        listOf(V2(.1,.9),V2(.9,.9),V2(.51,.2),V2(.49,.2)).forEach {narrow.add(it)}
        assertFalse(narrow.assess(540,960).usable)
    }
    @Test fun perspectiveGridProjectsBackToItsActualMetres() {
        val calibration=draft().assess(540,960).model!!
        for(p in listOf(V2(0.0,0.0),V2(1.5,5.0),V2(3.0,10.0))) {
            val actual=calibration.project(calibration.imagePoint(p)!!)!!
            assertEquals(p.x,actual.x,1e-7);assertEquals(p.y,actual.y,1e-7)
        }
    }
}
