package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class FrameMappingTest {
    @Test fun wholeWideImageFitsNarrowViewWithoutCropping() {
        val t=FrameMapping.fit(1920,1080,1000,800)
        assertEquals(0.0,t.toView(V2(0.0,0.0)).x,1e-9)
        assertEquals(1.0,t.toView(V2(1.0,1.0)).x,1e-9)
        assertTrue(t.toView(V2(0.0,0.0)).y>0)
        assertNull(t.toImage(V2(.5,.01)))
    }
    @Test fun rotatedCoordinatesRemainAlignedForCalibrationAndBoxes() {
        val t=FrameMapping.fromPoints(V2(.8,.1),V2(.8,.9),V2(.2,.1))
        val point=V2(.3,.7);val roundTrip=t.toImage(t.toView(point))!!
        assertEquals(point.x,roundTrip.x,1e-9);assertEquals(point.y,roundTrip.y,1e-9)
        val b=t.box(Box(.1,.2,.4,.7));assertTrue(b.left<b.right);assertTrue(b.top<b.bottom)
    }
    @Test fun expandingPreviewDoesNotChangeImageCalibration() {
        val p=V2(.23,.66)
        for(width in listOf(600,900,1200)) {
            val t=FrameMapping.fit(1920,1080,width,500);val r=t.toImage(t.toView(p))!!
            assertEquals(p.x,r.x,1e-9);assertEquals(p.y,r.y,1e-9)
        }
    }
    @Test(expected=IllegalArgumentException::class) fun singularCameraTransformIsRejected() {FrameMapping(0.0,0.0,0.0,0.0,0.0,0.0)}
    @Test fun zoomHasAccurateRoundTripAcrossAllHardwareLimits() {
        for(i in 0..100) {
            val p=i/100.0;val ratio=ZoomScale.ratio(p,.6,8.0)
            assertEquals(p,ZoomScale.progress(ratio,.6,8.0),1e-9)
        }
    }
    @Test fun fixedZoomLensDoesNotDivideByZero() {assertEquals(0.0,ZoomScale.progress(1.0,1.0,1.0),0.0)}
}
