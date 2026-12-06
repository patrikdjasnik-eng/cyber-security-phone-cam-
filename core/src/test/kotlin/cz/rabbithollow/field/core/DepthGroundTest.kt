package cz.rabbithollow.field.core

import org.junit.Test
import org.junit.Assert.*

class DepthGroundTest {
    private val camera=V3(0.0,1.5,0.0)
    private val ground=listOf(-1.0,0.0,1.0).flatMap { x ->
        listOf(-2.0,-3.0,-4.0).map { z->V3(x,0.0,z) }
    }
    @Test fun flatGroundRejectsIsolatedOutlier(){
        val g=DepthGround.fit(ground+V3(0.0,.8,-2.0),camera)!!
        assertEquals(0.0,g.height,1e-8)
        val patch=GroundPatch(RoadPlane(V3(0.0,g.height,0.0),V3(0.0,1.0,0.0)),g.polygon)
        assertTrue(patch.contains(V2(0.0,-3.0)))
        assertFalse(patch.contains(V2(0.0,-6.0)))
    }
    @Test fun rejectsEmptyAndCollinear(){
        assertNull(DepthGround.fit(emptyList(),camera))
        assertNull(DepthGround.fit((1..9).map { V3(0.0,0.0,-it*.4) },camera))
    }
    @Test fun rejectsAmbiguousHeights(){
        val mixed=ground.take(6)+ground.takeLast(6).map { it.copy(y=.7) }
        assertNull(DepthGround.fit(mixed,camera))
    }
    @Test fun rejectsFarAndAboveCamera(){
        assertNull(DepthGround.fit(ground.map {it.copy(z=it.z-20)},camera))
        assertNull(DepthGround.fit(ground.map {it.copy(y=2.0)},camera))
    }
    @Test fun rejectsInsufficientArea(){
        assertNull(DepthGround.fit(ground.map {it.copy(x=it.x*.01,z=-2+it.z*.01)},camera))
    }
}
