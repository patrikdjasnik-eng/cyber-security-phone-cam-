package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class AutoCalibrationTest {
    private fun ground(id: Int=1)=PlaneCandidate(id,6.0,1.6,3.0,0.0)
    @Test fun acquiresMetricPlaneOnlyAfterSustainedTracking() {
        val selector=AutoCalibration()
        for(i in 0..7)assertNull(selector.observe(listOf(ground()),i*.1))
        assertEquals(1,selector.observe(listOf(ground()),.9));assertEquals(1.0,selector.progress,1e-9)
    }
    @Test fun candidateChangeAndLongGapsRestartCalibration() {
        val selector=AutoCalibration()
        for(i in 0..7)selector.observe(listOf(ground()),i*.1)
        assertNull(selector.observe(listOf(ground(2)),.8));assertEquals(0.0,selector.progress,1e-8)
        assertNull(selector.observe(listOf(ground(2)),1.4));assertEquals(0.0,selector.progress,1e-8)
    }
    @Test fun rejectsTinyFarOrInvalidSurfaces() {
        val selector=AutoCalibration()
        val bad=listOf(ground().copy(area=.2),ground().copy(distance=40.0),ground().copy(heightBelowCamera=.1),ground().copy(worldHeight=Double.NaN))
        for(i in 0..20)assertNull(selector.observe(bad,i*.1))
        assertEquals(0.0,selector.progress,1e-8)
    }
    @Test fun lowerVisiblePlaneWinsOverATableLikeCandidate() {
        val selector=AutoCalibration();val table=ground(2).copy(heightBelowCamera=.6,worldHeight=1.0)
        var selected: Int?=null
        for(i in 0..10)selected=selector.observe(listOf(table,ground()),i*.1)
        assertEquals(1,selected)
    }
    @Test fun heightDriftAndTrackingLossResetTheEstimate() {
        val selector=AutoCalibration()
        for(i in 0..7)selector.observe(listOf(ground()),i*.1)
        assertNull(selector.observe(listOf(ground().copy(worldHeight=.2)),.8));assertEquals(0.0,selector.progress,1e-8)
        selector.observe(emptyList(),.9);assertEquals(0.0,selector.progress,1e-8)
    }
    @Test fun boundedGroundPatchNeverMeasuresOutsideMappedSurface() {
        val patch=GroundPatch(RoadPlane(V3(0.0,0.0,0.0),V3(0.0,1.0,0.0)),listOf(V2(-2.0,-6.0),V2(2.0,-6.0),V2(2.0,-1.0),V2(-2.0,-1.0)))
        val camera=V3(0.0,1.6,0.0)
        val p=patch.project(camera,V3(0.0,-1.6,-4.0))!!;assertEquals(-4.0,p.y,1e-8)
        assertNull(patch.project(camera,V3(0.0,-1.6,-20.0)));assertTrue(patch.contains(V2(2.0,-3.0)))
        assertFalse(patch.contains(V2(Double.NaN,0.0)))
    }
    @Test fun sameWorldPointRemainsStableWhileCameraMoves() {
        val patch=GroundPatch(RoadPlane(V3(0.0,0.0,0.0),V3(0.0,1.0,0.0)),listOf(V2(-5.0,-8.0),V2(5.0,-8.0),V2(5.0,0.0),V2(-5.0,0.0)))
        val target=V3(1.0,0.0,-4.0)
        for(camera in listOf(V3(0.0,1.6,0.0),V3(2.0,1.6,-1.0))) {
            val p=patch.project(camera,target-camera)!!;assertEquals(target.x,p.x,1e-8);assertEquals(target.z,p.y,1e-8)
        }
    }
    @Test fun planeOverlayStaysWithinFullCameraImage() {
        val outline=GroundPatch.clipImagePolygon(listOf(V2(-10.0,-10.0),V2(10.0,-10.0),V2(10.0,10.0),V2(-10.0,10.0)))
        assertEquals(4,outline.size);assertTrue(outline.all {it.x in 0.0..1.0 && it.y in 0.0..1.0})
        assertEquals(4,outline.distinct().size)
    }
}
