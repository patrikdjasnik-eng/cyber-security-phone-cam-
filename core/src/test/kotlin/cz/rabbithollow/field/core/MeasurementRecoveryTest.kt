package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class MeasurementRecoveryTest {
    private fun person(t: Double,point: V2?=V2(t*1.5,0.0))=Vehicle(Box(.1+t*.02,.2,.3+t*.02,.7),"person",.9,point)
    @Test fun intermittentGroundProjectionStillProducesWalkingSpeed() {
        val tracker=VehicleTracker();var measured=0
        for(i in 0..15) {
            val t=i*.1;val point=if(i%3==1)null else V2(t*1.5,0.0)
            val result=tracker.update(listOf(person(t,point)),t,scaleReady=true).single()
            if(point==null){assertNull(result.speedKmh);assertEquals(SpeedState.OUTSIDE_AREA,result.state)}
            else if(result.speedKmh!=null){assertEquals(5.4,result.speedKmh!!,1e-8);measured++}
        }
        assertTrue("Krátké výpadky projekce nesmějí stále mazat stopu",measured>0)
    }
    @Test fun longProjectionLossRequiresNewSamples() {
        val tracker=VehicleTracker()
        for(i in 0..8)tracker.update(listOf(person(i*.1)),i*.1)
        for(i in 9..20)assertNull(tracker.update(listOf(person(i*.1,null)),i*.1,true).single().speedKmh)
        val result=tracker.update(listOf(person(2.1)),2.1,true).single()
        assertNull(result.speedKmh);assertEquals(1,result.samples)
    }
    @Test fun missingMetricScaleAlwaysClearsHistory() {
        val tracker=VehicleTracker()
        for(i in 0..8)tracker.update(listOf(person(i*.1)),i*.1)
        tracker.update(listOf(person(.9,null)),.9,false)
        val result=tracker.update(listOf(person(1.0)),1.0,true).single()
        assertNull(result.speedKmh);assertEquals(1,result.samples)
    }
    @Test fun oneFpsInputCanMeasureWithoutReassigningTheIdEveryFrame() {
        val tracker=VehicleTracker();var id: Int?=null;var last: TrackedVehicle?=null
        for(i in 0..4) {
            last=tracker.update(listOf(person(i.toDouble())),i.toDouble(),true).single()
            if(id==null)id=last.id else assertEquals(id,last.id)
        }
        assertEquals(5.4,last!!.speedKmh!!,1e-8);assertTrue(last!!.lowFps);assertEquals(3,last!!.requiredSamples)
    }
    @Test fun sparseInputDoesNotTransferHistoryAcrossAnInconsistentWorldJump() {
        val tracker=VehicleTracker();var last: TrackedVehicle?=null
        for(i in 0..2)last=tracker.update(listOf(person(i.toDouble())),i.toDouble(),true).single()
        val replacement=tracker.update(listOf(person(3.0,V2(100.0,0.0))),3.0,true).single()
        assertNotEquals(last!!.id,replacement.id);assertNull(replacement.speedKmh)
    }
    @Test fun globalArOriginCorrectionDoesNotInterruptWalkingMeasurement() {
        val tracker=VehicleTracker();var last: TrackedVehicle?=null
        for(i in 0..12) {
            val t=i*.1;val shift=if(i<5)0.0 else 5.0
            val origin=V3(shift,0.0,0.0);val camera=V3(shift,1.6,0.0);val target=V3(shift+t*1.5,0.0,-4.0)
            val patch=GroundPatch(RoadPlane(origin,V3(0.0,1.0,0.0)),listOf(V2(shift-5,-8.0),V2(shift+5,-8.0),V2(shift+5,-1.0),V2(shift-5,-1.0)),PlaneReference(origin,V3(1.0,0.0,0.0),V3(0.0,0.0,1.0)))
            last=tracker.update(listOf(person(t,patch.project(camera,target-camera))),t,true).single()
        }
        assertEquals(5.4,last!!.speedKmh!!,1e-7)
    }
    @Test fun rotatedArWorldStillUsesTheSameAnchorCoordinates() {
        fun transform(p: V3)=V3(-p.z+100.0,p.y+5.0,p.x+50.0)
        val origin=transform(V3(0.0,0.0,0.0));val camera=transform(V3(0.0,1.6,0.0));val target=transform(V3(1.0,0.0,-4.0))
        val polygon=listOf(V3(-5.0,0.0,-8.0),V3(5.0,0.0,-8.0),V3(5.0,0.0,-1.0),V3(-5.0,0.0,-1.0)).map {transform(it)}.map {V2(it.x,it.z)}
        val patch=GroundPatch(RoadPlane(origin,V3(0.0,1.0,0.0)),polygon,PlaneReference(origin,V3(0.0,0.0,1.0),V3(-1.0,0.0,0.0)))
        val result=patch.project(camera,target-camera)!!;assertEquals(1.0,result.x,1e-7);assertEquals(-4.0,result.y,1e-7)
    }
    @Test fun slowRendererCanFinishAutomaticPlaneAcquisition() {
        val selector=AutoCalibration();val candidate=PlaneCandidate(1,5.0,1.6,3.0,0.0)
        var result: Int?=null
        for(i in 0..5)result=selector.observe(listOf(candidate),i*.4)
        assertEquals(1,result)
    }
    @Test fun competingGroundPatchesDoNotRestartAcquisitionOnEveryFrame() {
        val selector=AutoCalibration();var result: Int?=null
        for(i in 0..15) {
            val a=PlaneCandidate(1,2.0,1.6+if(i%2==0).01 else 0.0,3.0,0.0)
            val b=PlaneCandidate(2,2.0,1.6+if(i%2==1).01 else 0.0,3.0,0.0)
            result=selector.observe(listOf(a,b),i*.1)
        }
        assertNotNull("Stejná zem nesmí při kolísání výšky zůstat pořád v kalibraci",result)
    }
    @Test fun commonWorldHeightCorrectionsDoNotRestartAcquisition() {
        val selector=AutoCalibration();var result: Int?=null
        for(i in 0..15)result=selector.observe(listOf(PlaneCandidate(1,2.0,1.6,3.0,i*.03)),i*.1)
        assertEquals(1,result)
    }
    @Test fun initialSmallButTrackedSurfaceCanBeUsedWithoutExtrapolatingIt() {
        val selector=AutoCalibration();var result: Int?=null
        for(i in 0..12)result=selector.observe(listOf(PlaneCandidate(1,.3,1.6,3.0,0.0)),i*.1)
        assertEquals(1,result)
        val patch=GroundPatch(RoadPlane(V3(0.0,0.0,0.0),V3(0.0,1.0,0.0)),listOf(V2(0.0,0.0),V2(.5,0.0),V2(.5,.6),V2(0.0,.6)))
        assertFalse(patch.contains(V2(2.0,2.0)))
    }
    @Test fun diagnosticsExplainMissingPositionsAndAnalysisCadence() {
        val diagnostics=PipelineDiagnostics();val item=TrackedVehicle(1,person(0.0,null),null,0,SpeedState.OUTSIDE_AREA)
        diagnostics.measurements(listOf(item),0.0,true);diagnostics.measurements(listOf(item),.2,true)
        val report=diagnostics.snapshot().text()
        assertTrue(report.contains("Platné polohy: 0/1"));assertTrue(report.contains("5.0 FPS"));assertTrue(report.contains("MIMO PLOCHU"))
    }
}
