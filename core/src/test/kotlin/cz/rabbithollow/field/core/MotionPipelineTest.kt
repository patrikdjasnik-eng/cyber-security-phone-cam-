package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class MotionPipelineTest {
    private fun observation(time: Double,label: String="person",speed: Double=1.5)=
        Vehicle(Box(.1+time*.02,.2,.3+time*.02,.7),label,.8,V2(time*speed,0.0))

    @Test fun recognizesPeopleAndBicyclesAlongsideVehicles() {
        listOf("person","bicycle","car","motorcycle","bus","truck").forEach {assertTrue(it,MotionClasses.accepts(it))}
        assertTrue(MotionClasses.accepts(" Person "));assertEquals("osoba",MotionClasses.name("person"))
        assertFalse(MotionClasses.accepts("chair"));assertFalse(MotionClasses.accepts("airplane"))
    }
    @Test fun measuresWalkingSpeedWithIrregularFrameTimes() {
        val tracker=VehicleTracker();var result: TrackedVehicle?=null
        listOf(0.0,.13,.27,.39,.56,.73,.89).forEach {time->result=tracker.update(listOf(observation(time)),time).single()}
        assertEquals(SpeedState.MEASURED,result!!.state);assertEquals(5.4,result!!.speedKmh!!,1e-8)
    }
    @Test fun slowTwoFpsInputCanAccumulateEnoughSamples() {
        val tracker=VehicleTracker();var result: TrackedVehicle?=null
        listOf(0.0,.5,1.0,1.5,2.0).forEach {time->result=tracker.update(listOf(observation(time)),time).single()}
        assertEquals(5,result!!.samples);assertEquals(5.4,result!!.speedKmh!!,1e-8)
    }
    @Test fun measuresAPersonFromImageFootpointsThroughMetricCalibration() {
        val calibration=RoadCalibration(listOf(V2(.1,.1),V2(.9,.1),V2(.9,.9),V2(.1,.9)),8.0,20.0)
        val tracker=VehicleTracker();var result: TrackedVehicle?=null
        for(i in 0..15) {
            val time=i*.1;val bottom=.2+time*.12
            val box=Box(.4,bottom-.15,.6,bottom)
            result=tracker.update(listOf(Vehicle(box,"person",.9,calibration.project(box.foot))),time,scaleReady=true).single()
        }
        // 0,12 normalizované výšky / s × (20 m / 0,8 výšky) = 3 m/s.
        assertEquals(SpeedState.MEASURED,result!!.state);assertEquals(10.8,result!!.speedKmh!!,1e-7)
    }
    @Test fun distinguishesMissingScaleFromAnObjectOutsideTheCalibratedArea() {
        val tracker=VehicleTracker();val item=observation(0.0).copy(ground=null)
        assertEquals(SpeedState.NEEDS_SCALE,tracker.update(listOf(item),0.0,scaleReady=false).single().state)
        assertEquals(SpeedState.OUTSIDE_AREA,tracker.update(listOf(item),.1,scaleReady=true).single().state)
    }
    @Test fun shortTrackExplainsWhyNoSpeedIsAvailable() {
        val result=VehicleTracker().update(listOf(observation(0.0)),0.0).single()
        assertNull(result.speedKmh);assertEquals(SpeedState.COLLECTING,result.state);assertEquals(1,result.samples)
    }
    @Test fun vehicleCannotInheritAPersonsSpeedAtTheSameImagePosition() {
        val tracker=VehicleTracker();var old=0
        for(i in 0..8)old=tracker.update(listOf(observation(i*.1)),i*.1).single().id
        val result=tracker.update(listOf(observation(.9,"car",10.0)),.9).single()
        assertNotEquals(old,result.id);assertNull(result.speedKmh);assertEquals(1,result.samples)
    }
    @Test fun bestAssociationWinsEvenWhenALessSuitableDetectionIsFirst() {
        for(reverse in listOf(false,true)) {
            val tracker=VehicleTracker();var old=0
            for(i in 0..8) {
                val t=i*.1
                old=tracker.update(listOf(observation(t,"car",10.0)),t).single().id
            }
            val correct=observation(.9,"car",10.0)
            val rival=correct.copy(box=Box(.21,.2,.41,.7),ground=V2(100.0,0.0))
            val input=if(reverse)listOf(rival,correct)else listOf(correct,rival)
            val result=tracker.update(input,.9)
            val kept=result.single {it.vehicle.ground==correct.ground};val fresh=result.single {it.vehicle.ground==rival.ground}
            assertEquals(old,kept.id);assertEquals(36.0,kept.speedKmh!!,1e-8)
            assertNotEquals(old,fresh.id);assertNull(fresh.speedKmh)
        }
    }
    @Test fun coincidentObjectsLoseSpeedInsteadOfExchangingHistory() {
        val tracker=VehicleTracker()
        for(i in 0..8)tracker.update(listOf(observation(i*.1,"car",10.0)),i*.1)
        val a=observation(.9,"car",10.0);val b=a.copy(ground=V2(12.0,0.0))
        val result=tracker.update(listOf(a,b),.9)
        assertEquals(2,result.map {it.id}.distinct().size)
        result.forEach {assertNull(it.speedKmh);assertEquals(SpeedState.AMBIGUOUS,it.state)}
    }
    @Test fun largeGroundJumpDropsAnExistingSpeed() {
        val tracker=VehicleTracker()
        for(i in 0..8)tracker.update(listOf(observation(i*.1)),i*.1)
        val result=tracker.update(listOf(observation(.9).copy(ground=V2(100.0,0.0))),.9).single()
        assertNull(result.speedKmh);assertEquals(SpeedState.UNSTABLE,result.state)
    }
    @Test fun briefOutsidePausePreservesHistoryButNeverReportsOutsideSpeed() {
        val tracker=VehicleTracker()
        for(i in 0..8)tracker.update(listOf(observation(i*.1)),i*.1)
        val outside=tracker.update(listOf(observation(.9).copy(ground=null)),.9,scaleReady=true).single()
        assertNull(outside.speedKmh);assertEquals(SpeedState.OUTSIDE_AREA,outside.state)
        val result=tracker.update(listOf(observation(1.0)),1.0).single()
        assertEquals(5.4,result.speedKmh!!,1e-8);assertEquals(10,result.samples)
    }
    @Test fun diagnosticsDistinguishEmptyDetectionsFromFailuresAndMissingAlignment() {
        val diagnostics=PipelineDiagnostics()
        diagnostics.capture();diagnostics.deliver(false);diagnostics.failure("model\nfailed")
        assertEquals("model failed",diagnostics.snapshot().error)
        diagnostics.result(0,120)
        val result=diagnostics.snapshot()
        assertEquals(1L,result.delivered);assertEquals(0L,result.mapped);assertEquals(1L,result.analyzed)
        assertEquals(0,result.detections);assertEquals("",result.error)
        diagnostics.clear();assertEquals(0L,diagnostics.snapshot().captured)
    }
}
