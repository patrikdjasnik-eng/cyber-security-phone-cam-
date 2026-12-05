package cz.rabbithollow.field

import android.graphics.Matrix
import cz.rabbithollow.field.core.*

/** Přímý převod přes souřadnice senzoru nezávisí na shodě viewportů obou streamů. */
object CameraGeometry {
    /** Paprsek v soustavě pevné kamery. Inverze zachovává výřez streamu a rotaci bitmapy. */
    fun bearing(sensorToBuffer: Matrix,width: Int,height: Int,rotation: Int,lens: LensEstimate): ((V2)->V3?)? {
        if(minOf(width,height)<=0 || rotation !in setOf(0,90,180,270))return null
        val inverse=Matrix();if(!sensorToBuffer.invert(inverse))return null
        return {p->
            if(!p.finite() || p.x !in 0.0..1.0 || p.y !in 0.0..1.0)null else {
                val q=when(rotation){90->V2(p.y,1-p.x);180->V2(1-p.x,1-p.y);270->V2(1-p.y,p.x);else->p}
                val point=floatArrayOf((q.x*width).toFloat(),(q.y*height).toFloat());inverse.mapPoints(point)
                lens.ray(V2(point[0].toDouble(),point[1].toDouble())).takeIf {it.length().isFinite()}
            }
        }
    }
    fun fromSensor(sensorToBuffer: Matrix,sensorToView: Matrix,width: Int,height: Int,rotation: Int,viewWidth: Int,viewHeight: Int): FrameMapping? {
        if(minOf(width,height,viewWidth,viewHeight)<=0)return null
        val inverse=Matrix();if(!sensorToBuffer.invert(inverse))return null
        val mapping=Matrix().apply {setConcat(sensorToView,inverse)}
        val points=when(rotation) {
            90->floatArrayOf(0f,height.toFloat(),0f,0f,width.toFloat(),height.toFloat())
            180->floatArrayOf(width.toFloat(),height.toFloat(),0f,height.toFloat(),width.toFloat(),0f)
            270->floatArrayOf(width.toFloat(),0f,width.toFloat(),height.toFloat(),0f,0f)
            else->floatArrayOf(0f,0f,width.toFloat(),0f,0f,height.toFloat())
        }
        mapping.mapPoints(points)
        return runCatching {FrameMapping.fromPoints(V2(points[0]/viewWidth.toDouble(),points[1]/viewHeight.toDouble()),
            V2(points[2]/viewWidth.toDouble(),points[3]/viewHeight.toDouble()),V2(points[4]/viewWidth.toDouble(),points[5]/viewHeight.toDouble()))}.getOrNull()
    }
}
