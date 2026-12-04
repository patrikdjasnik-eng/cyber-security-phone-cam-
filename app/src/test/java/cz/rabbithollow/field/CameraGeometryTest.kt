package cz.rabbithollow.field

import android.graphics.Matrix
import cz.rabbithollow.field.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CameraGeometryTest {
    @Test fun sensorFallbackAlignsUprightImagesForAllFourRotations() {
        val rotations=mapOf(
            0 to floatArrayOf(2f,0f,0f,0f,3f,0f,0f,0f,1f),
            90 to floatArrayOf(0f,-4f,400f,1.5f,0f,0f,0f,0f,1f),
            180 to floatArrayOf(-2f,0f,400f,0f,-3f,300f,0f,0f,1f),
            270 to floatArrayOf(0f,4f,0f,-1.5f,0f,300f,0f,0f,1f))
        rotations.forEach {(rotation,values)->
            val toView=Matrix().apply {setValues(values)}
            val mapping=CameraGeometry.fromSensor(Matrix(),toView,200,100,rotation,400,300)!!
            listOf(V2(0.0,0.0),V2(1.0,1.0),V2(.3,.7)).forEach {p->
                val actual=mapping.toView(p);assertEquals("rotation $rotation",p.x,actual.x,1e-6);assertEquals(p.y,actual.y,1e-6)
            }
        }
    }
    @Test fun differentSensorCropsAndLetterboxingRemainInvertible() {
        val sensorToBuffer=Matrix().apply {setValues(floatArrayOf(.5f,0f,-100f,0f,.5f,-50f,0f,0f,1f))}
        val sensorToView=Matrix().apply {setValues(floatArrayOf(1f,0f,-200f,0f,1f,100f,0f,0f,1f))}
        val mapping=CameraGeometry.fromSensor(sensorToBuffer,sensorToView,400,200,0,800,800)!!
        val origin=mapping.toView(V2(0.0,0.0));assertEquals(0.0,origin.x,1e-6);assertEquals(.25,origin.y,1e-6)
        val end=mapping.toView(V2(1.0,1.0));assertEquals(1.0,end.x,1e-6);assertEquals(.75,end.y,1e-6)
        assertNull(mapping.toImage(V2(.5,.1)))
        val p=V2(.23,.71);val back=mapping.toImage(mapping.toView(p))!!;assertEquals(p.x,back.x,1e-6);assertEquals(p.y,back.y,1e-6)
    }
    @Test fun absentOrInvalidGeometryDoesNotProduceAFakeIdentityTransform() {
        val singular=Matrix().apply {setScale(0f,0f)}
        assertNull(CameraGeometry.fromSensor(singular,Matrix(),200,100,0,400,300))
        assertNull(CameraGeometry.fromSensor(Matrix(),Matrix(),200,100,0,0,300))
    }
}
