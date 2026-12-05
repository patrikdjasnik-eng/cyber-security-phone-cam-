package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class GroundReadinessTest {
    @Test fun neverProjectsWithoutScaleMappingOrVisibleArea() {
        assertFalse(GroundPhase.camera(true, true, true, true, true).canProject)
        assertEquals(GroundPhase.AUTO_SEARCH, GroundPhase.camera(false, true, false, true, true))
        assertEquals(GroundPhase.MANUAL_REQUIRED, GroundPhase.camera(false, false, false, true, true))
        assertEquals(GroundPhase.ALIGNING, GroundPhase.camera(false, true, true, false, true))
        assertEquals(GroundPhase.OUT_OF_FRAME, GroundPhase.camera(false, true, true, true, false))
        assertTrue(GroundPhase.camera(false, true, true, true, true).canProject)
    }

    @Test fun differentiatesWaitingOutsideCollectingAndUsableTrack() {
        assertEquals(GroundPhase.READY, GroundPhase.tracks(emptyList()))
        assertEquals(GroundPhase.OUTSIDE, GroundPhase.tracks(listOf(SpeedState.OUTSIDE_AREA)))
        assertEquals(GroundPhase.COLLECTING, GroundPhase.tracks(listOf(SpeedState.OUTSIDE_AREA, SpeedState.COLLECTING)))
        assertEquals(GroundPhase.AMBIGUOUS, GroundPhase.tracks(listOf(SpeedState.AMBIGUOUS)))
        assertEquals(GroundPhase.UNSTABLE, GroundPhase.tracks(listOf(SpeedState.UNSTABLE)))
        assertEquals(GroundPhase.MEASURED, GroundPhase.tracks(listOf(SpeedState.COLLECTING, SpeedState.MEASURED)))
    }
}
