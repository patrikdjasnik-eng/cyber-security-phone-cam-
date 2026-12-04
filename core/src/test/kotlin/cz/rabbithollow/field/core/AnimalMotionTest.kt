package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class AnimalMotionTest {
    private fun bird(id: Int=1,box: Box=Box(.3,.3,.4,.4),state: SpeedState=SpeedState.NEEDS_SCALE)=
        TrackedVehicle(id,Vehicle(box,"bird",.9,null),null,0,state)
    private fun ray(t: Double,offset: Double=0.0): (V2)->V3? = {V3(sin(offset+t*.05),0.0,cos(offset+t*.05))}
    private fun stable(estimator: AirMotion=AirMotion(),ranges: Map<Int,Double> = emptyMap(),offset: Double=0.0): AirResult {
        var result: AirResult?=null
        for(i in 0..10)result=estimator.update(listOf(bird()),i*.1,ray(i*.1,offset),ranges,true)[1]
        return result!!
    }
    @Test fun offlineCatalogCoversExactlyTheTenModelGroups() {
        assertEquals(10,Animals.entries.size);assertEquals(MotionClasses.animals,Animals.entries.map {it.label}.toSet())
        Animals.entries.forEach {assertTrue(MotionClasses.accepts(it.label));assertTrue(it.source.startsWith("https://"));assertFalse(it.identification.isBlank())}
        assertEquals("pták",Animals.find(" BIRD ")!!.name);assertNull(Animals.find("sparrow"));assertFalse(MotionClasses.accepts("fox"))
        assertEquals("skot",MotionClasses.name("cow"))
    }
    @Test fun groundTrackerMeasuresTwoAnimalCategoriesIndependently() {
        val tracker=VehicleTracker();var result=emptyList<TrackedVehicle>()
        for(i in 0..12) {
            val t=i*.1
            result=tracker.update(listOf(Vehicle(Box(.1+t*.01,.2,.3+t*.01,.5),"dog",.9,V2(t*2,0.0)),
                Vehicle(Box(.6,.4+t*.01,.8,.6+t*.01),"cat",.8,V2(t*4,1.0))),t,true)
        }
        assertEquals(2,result.map {it.id}.distinct().size)
        assertEquals(7.2,result.single {it.vehicle.label=="dog"}.speedKmh!!,1e-8)
        assertEquals(14.4,result.single {it.vehicle.label=="cat"}.speedKmh!!,1e-8)
    }
    @Test fun catCannotInheritADogsSpeedAtTheSameImagePosition() {
        val tracker=VehicleTracker();var previous=0
        for(i in 0..8)previous=tracker.update(listOf(Vehicle(Box(.2,.2,.4,.5),"dog",.9,V2(i*.1,0.0))),i*.1,true).single().id
        val result=tracker.update(listOf(Vehicle(Box(.2,.2,.4,.5),"cat",.9,V2(1.0,0.0))),1.0,true).single()
        assertNotEquals(previous,result.id);assertNull(result.speedKmh)
    }
    @Test fun birdsNeedExplicitGroundAssumptionBeforeGroundProjection() {
        val tracker=VehicleTracker();var result: TrackedVehicle?=null
        for(i in 0..12){val ground=if(MotionClasses.groundEligible("bird"))V2(i*.1,0.0)else null
            result=tracker.update(listOf(Vehicle(Box(.3,.3,.4,.4),"bird",.9,ground)),i*.1,true).single()}
        assertNull(result!!.speedKmh);assertEquals(0,result.samples)
        assertTrue(MotionClasses.groundEligible("bird",true));assertTrue(MotionClasses.groundEligible("dog"))
    }
    @Test fun missingDistanceAllowsAngularMotionButNeverKmh() {
        val result=stable();assertEquals(AirState.ANGULAR,result.state)
        assertEquals(Math.toDegrees(.05),result.angularDegrees!!,1e-7);assertNull(result.transverseKmh);assertNull(result.rangeMetres)
    }
    @Test fun knownRangeConvertsOnlyTheTransverseComponent() {
        val result=stable(ranges=mapOf(1 to 20.0))
        assertEquals(AirState.ESTIMATE,result.state);assertEquals(3.6,result.transverseKmh!!,1e-7);assertEquals(20.0,result.rangeMetres!!,0.0)
    }
    @Test fun eachBirdUsesItsOwnRangeAndAnUnsetThirdBirdHasNoKmh() {
        val estimator=AirMotion();var result=emptyMap<Int,AirResult>()
        val birds=listOf(bird(1,Box(.1,.2,.2,.3)),bird(2,Box(.4,.4,.5,.5)),bird(3,Box(.7,.5,.8,.6)))
        for(i in 0..10)result=estimator.update(birds,i*.1,ray(i*.1),mapOf(1 to 20.0,2 to 40.0),true)
        assertEquals(3.6,result[1]!!.transverseKmh!!,1e-7);assertEquals(7.2,result[2]!!.transverseKmh!!,1e-7)
        assertNull(result[3]!!.transverseKmh);assertNotNull(result[3]!!.angularDegrees)
    }
    @Test fun changingOneRangeRestartsOnlyThatBirdsHistory() {
        val estimator=AirMotion();val birds=listOf(bird(1),bird(2));var result=emptyMap<Int,AirResult>()
        for(i in 0..10)result=estimator.update(birds,i*.1,ray(i*.1),mapOf(1 to 20.0,2 to 40.0),true)
        assertNotNull(result[1]!!.transverseKmh)
        result=estimator.update(birds,1.1,ray(1.1),mapOf(1 to 30.0,2 to 40.0),true)
        assertEquals(AirState.COLLECTING,result[1]!!.state);assertNull(result[1]!!.transverseKmh)
        assertEquals(7.2,result[2]!!.transverseKmh!!,1e-7)
    }
    @Test fun phoneMovementImmediatelyDropsSpeedAndRequiresANewTrackWindow() {
        val estimator=AirMotion();assertNotNull(stable(estimator,mapOf(1 to 20.0)).transverseKmh)
        val moved=estimator.update(listOf(bird()),1.1,ray(1.1),mapOf(1 to 20.0),false)[1]!!
        assertEquals(AirState.FIX_PHONE,moved.state);assertNull(moved.transverseKmh)
        val back=estimator.update(listOf(bird()),1.2,ray(1.2),mapOf(1 to 20.0),true)[1]!!
        assertEquals(1,back.samples);assertNull(back.transverseKmh)
    }
    @Test fun absentOpticsNeverGetsAnAssumedFieldOfView() {
        val estimator=AirMotion();stable(estimator,mapOf(1 to 20.0))
        val result=estimator.update(listOf(bird()),1.1,null,mapOf(1 to 20.0),true)[1]!!
        assertEquals(AirState.NEEDS_OPTICS,result.state);assertNull(result.angularDegrees);assertNull(result.transverseKmh)
    }
    @Test fun invalidDistancesAreNotConvertedToKmh() {
        for(distance in listOf(Double.NaN,Double.POSITIVE_INFINITY,-1.0,0.0,.5,2001.0)) {
            val result=stable(ranges=mapOf(1 to distance));assertNull(result.transverseKmh);assertEquals(AirState.ANGULAR,result.state)
        }
    }
    @Test fun overlappingBirdsLoseTheirSpeed() {
        val estimator=AirMotion();stable(estimator,mapOf(1 to 20.0))
        val result=estimator.update(listOf(bird(state=SpeedState.AMBIGUOUS)),1.1,ray(1.1),mapOf(1 to 20.0),true)[1]!!
        assertEquals(AirState.AMBIGUOUS,result.state);assertNull(result.transverseKmh)
    }
    @Test fun jitterDoesNotBecomeAFlightSpeed() {
        val estimator=AirMotion();var result: AirResult?=null
        for(i in 0..10)result=estimator.update(listOf(bird()),i*.1,ray(if(i%2==0)0.0 else 4.0),mapOf(1 to 20.0),true)[1]
        assertEquals(AirState.UNSTABLE,result!!.state);assertNull(result.transverseKmh)
    }
    @Test fun longGapAndDuplicateTimestampsCannotReuseAReportedSpeed() {
        val estimator=AirMotion();stable(estimator,mapOf(1 to 20.0))
        assertTrue(estimator.update(listOf(bird()),1.0,ray(1.0),mapOf(1 to 20.0),true).isEmpty())
        val result=estimator.update(listOf(bird()),3.0,ray(3.0),mapOf(1 to 20.0),true)[1]!!
        assertNull(result.transverseKmh);assertEquals(1,result.samples)
    }
    @Test fun sparseFramesCanProduceAnAngularEstimateWithThreeSamples() {
        val estimator=AirMotion();var result: AirResult?=null
        for(i in 0..2)result=estimator.update(listOf(bird()),i*.5,ray(i*.5),mapOf(1 to 20.0),true)[1]
        assertEquals(3.6,result!!.transverseKmh!!,1e-7)
    }
    @Test fun radialMotionCannotBeRecoveredFromAnUnchangedBearing() {
        val e=AirMotion();var result: AirResult?=null
        for(i in 0..10)result=e.update(listOf(bird()),i*.1,ray(0.0),mapOf(1 to 20.0),true)[1]
        result=result!!
        assertEquals(0.0,result.transverseKmh!!,0.0)
        // Nula je výhradně příčná složka. Zvíře se může současně přibližovat.
        assertTrue(result.state.detail.contains("3D"))
    }
    @Test fun estimatorDoesNotTurnDogsIntoFlyingBirds() {
        val dog=bird().let {it.copy(vehicle=it.vehicle.copy(label="dog",ground=V2(10.0,10.0)))}
        assertTrue(AirMotion().update(listOf(dog),0.0,ray(0.0),mapOf(1 to 20.0),true).isEmpty())
    }
    @Test fun nearVerticalBearingDoesNotHaveAYawSingularity() {
        val estimator=AirMotion();var result: AirResult?=null
        for(i in 0..10){val t=i*.1;result=estimator.update(listOf(bird()),t,{V3(sin(.05*t),cos(.05*t),0.0)},mapOf(1 to 20.0),true)[1]}
        assertEquals(3.6,result!!.transverseKmh!!,1e-7)
    }
    @Test fun fastBirdKeepsItsIdAndMeasuresAcrossMoreThanHalfARadian() {
        val tracker=VehicleTracker();val estimator=AirMotion();var result: AirResult?=null;val ids=mutableSetOf<Int>()
        for(i in 0..10) {
            val t=i*.1;val x=.5+tan(-.4+.8*t)/1.4
            val tracked=tracker.update(listOf(Vehicle(Box(x-.02,.3,x+.02,.36),"bird",.9,null)),t,false)
            val id=tracked.single().id;ids.add(id)
            result=estimator.update(tracked,t,{p->V3((p.x-.5)*1.4,0.0,1.0)},mapOf(id to 20.0),true)[id]
        }
        assertEquals(1,ids.size);assertEquals(57.6,result!!.transverseKmh!!,1e-7)
    }
    @Test fun stationaryGateRequiresFreshSensorsAndPausesAfterMovement() {
        val gate=StationaryGate();assertFalse(gate.ready(0.0))
        for(i in 0..12){gate.observe(true,0.0,i*.1);gate.observe(false,0.0,i*.1)}
        assertTrue(gate.ready(1.2));assertFalse(gate.ready(3.0))
        gate.observe(true,.2,3.0);gate.observe(false,0.0,3.0);assertFalse(gate.ready(3.0))
        for(i in 31..42){gate.observe(true,0.0,i*.1);gate.observe(false,0.0,i*.1)}
        assertTrue(gate.ready(4.2));gate.reset();assertFalse(gate.ready(4.3))
    }
    @Test fun aKnownLensHasCenteredAndOffAxisRaysWithoutInventedDefaults() {
        val lens=LensEstimate(1000.0,1000.0,1000.0,500.0)
        assertEquals(V3(0.0,0.0,1.0),lens.ray(V2(1000.0,500.0)))
        assertEquals(PI/4,acos(lens.ray(V2(2000.0,500.0)).z),1e-9)
        assertThrows(IllegalArgumentException::class.java){LensEstimate(0.0,1000.0,0.0,0.0)}
    }
}
