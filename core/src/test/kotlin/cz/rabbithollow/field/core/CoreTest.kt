package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    private val quad=listOf(V2(.1,.2),V2(.9,.2),V2(.8,.9),V2(.2,.9))
    @Test fun calibratesFourCornersInMetres() {
        val c=RoadCalibration(quad,8.0,20.0)
        val expected=listOf(V2(0.0,0.0),V2(8.0,0.0),V2(8.0,20.0),V2(0.0,20.0))
        quad.zip(expected).forEach { (p,q)-> val r=c.project(p)!!;assertEquals(q.x,r.x,1e-7);assertEquals(q.y,r.y,1e-7) }
    }
    @Test fun doesNotExtrapolateOutsideCalibratedRoad() { assertNull(RoadCalibration(quad,8.0,20.0).project(V2(.01,.01))) }
    @Test(expected=IllegalArgumentException::class) fun rejectsCrossedCorners() { RoadCalibration(listOf(quad[0],quad[2],quad[1],quad[3]),8.0,20.0) }
    @Test(expected=IllegalArgumentException::class) fun rejectsNanDimensions() { RoadCalibration(quad,Double.NaN,20.0) }
    @Test fun movingCameraDoesNotMoveStationaryWorldPoint() {
        val road=RoadPlane(V3(0.0,0.0,0.0),V3(0.0,1.0,0.0));val target=V3(2.0,0.0,-15.0)
        listOf(V3(0.0,1.5,0.0),V3(1.0,1.5,-4.0)).forEach { camera -> val p=road.intersect(camera,target-camera)!!;assertEquals(target.x,p.x,1e-7);assertEquals(target.z,p.z,1e-7) }
    }
    @Test fun rejectsHorizonAndPointsBehindCamera() {
        val road=RoadPlane(V3(0.0,0.0,0.0),V3(0.0,1.0,0.0))
        assertNull(road.intersect(V3(0.0,1.5,0.0),V3(0.0,0.0,-1.0)))
        assertNull(road.intersect(V3(0.0,1.5,0.0),V3(0.0,1.0,-1.0)))
    }
    private fun car(i: Int,p: V2?)=Vehicle(Box(.1+i*.008,.2,.3+i*.008,.5),"car",.9,p)
    @Test fun measuresSixtyKmhUsingTimestamps() {
        val tracker=VehicleTracker();var result: TrackedVehicle?=null
        for(i in 0..10)result=tracker.update(listOf(car(i,V2(i*5.0/3,0.0))),i*.1).single()
        assertEquals(60.0,result!!.speedKmh!!,1e-7);assertEquals(1,result.id)
    }
    @Test fun noSpeedWithoutScaleOrEnoughHistory() {
        val tracker=VehicleTracker()
        for(i in 0..10)assertNull(tracker.update(listOf(car(i,null)),i*.1).single().speedKmh)
        tracker.reset();for(i in 0..3)assertNull(tracker.update(listOf(car(i,V2(i.toDouble(),0.0))),i*.1).single().speedKmh)
    }
    @Test fun tracksTwoVehiclesIndependently() {
        val tracker=VehicleTracker();var result=emptyList<TrackedVehicle>()
        for(i in 0..10)result=tracker.update(listOf(car(i,V2(i.toDouble(),0.0)),Vehicle(Box(.65,.3,.85,.7),"truck",.95,V2(0.0,i*2.0))),i*.1)
        assertEquals(2,result.map { it.id }.distinct().size)
        assertEquals(36.0,result[0].speedKmh!!,1e-6);assertEquals(72.0,result[1].speedKmh!!,1e-6)
    }
    @Test fun discardedCalibrationClearsOldSpeed() {
        val tracker=VehicleTracker();for(i in 0..8)tracker.update(listOf(car(i,V2(i.toDouble(),0.0))),i*.1)
        assertNull(tracker.update(listOf(car(9,null)),.9).single().speedKmh)
    }
    @Test fun outOfOrderFramesAreIgnored() { val t=VehicleTracker();t.update(listOf(car(0,null)),1.0);assertTrue(t.update(listOf(car(1,null)),.9).isEmpty()) }
    @Test fun expiredTrackDoesNotInheritSpeed() { val t=VehicleTracker();val id=t.update(listOf(car(0,null)),0.0).single().id;assertNotEquals(id,t.update(listOf(car(1,V2(0.0,0.0))),1.0).single().id) }
    @Test fun eanCheckDigitValidated() { assertTrue(Labels.validCheckDigit("8594000000006"));assertFalse(Labels.validCheckDigit("8594000000007")) }
    @Test fun parsesGs1WithFnc1AndVariableLength() {
        val label=Labels.parse("]C1010950600013435210LOT123\u001d17271231")
        assertTrue(label.gs1);assertEquals(listOf("01","10","17"),label.fields.map { it.ai });assertTrue(label.issues.toString(),label.issues.isEmpty())
    }
    @Test fun ordinaryNumbersAreNotGuessedAsGs1() { assertFalse(Labels.parse("00123456789012345678").gs1) }
    @Test fun hriAndInvalidDate() { val r=Labels.parse("(11)261399(10)ABC");assertEquals(2,r.fields.size);assertTrue(r.issues.isNotEmpty()) }
    @Test fun malformedGs1DoesNotInventValues() { val r=Labels.parse("]C100123");assertTrue(r.fields.isEmpty());assertTrue(r.issues.isNotEmpty()) }
    @Test fun vinRejectsForbiddenCharacters() { assertNotNull(Labels.normalizeVin("WVWZZZ1JZXW000001"));assertNull(Labels.normalizeVin("WVWZZZ1JZXW00000I")) }
    @Test fun protectsCsvFromSpreadsheetFormulaInjection() { assertEquals("\"'=1+1\",\"a\"\"b\"",Labels.csv("=1+1","a\"b")) }
    @Test fun numericCode128IsNotAssumedToBeRetailGtin() { assertNull(Labels.gtinFromScan("8594000000006","CODE 128"));assertEquals("8594000000006",Labels.gtinFromScan("8594000000006","EAN-13")) }
    @Test fun upceIsExpandedBeforeProductLookup() { assertEquals("042100005264",Labels.gtinFromScan("04252614","UPC-E")) }
    @Test fun stationaryObjectReportsZeroDespiteImageMotion() {
        val t=VehicleTracker();var r: TrackedVehicle?=null
        for(i in 0..10)r=t.update(listOf(car(i,V2(2.0,3.0))),i*.1).single()
        assertEquals(0.0,r!!.speedKmh!!,1e-8)
    }
    @Test fun ambiguityDoesNotTransferMeasuredSpeedToAnotherCar() {
        val t=VehicleTracker()
        for(i in 0..8)t.update(listOf(car(i,V2(i.toDouble(),0.0))),i*.1)
        val a=car(9,V2(9.0,0.0));val b=a.copy(box=Box(.18,.2,.38,.5),ground=V2(100.0,0.0))
        val result=t.update(listOf(a,b),.9)
        assertNotEquals(result[0].id,result[1].id);assertNull(result[1].speedKmh)
    }
}
