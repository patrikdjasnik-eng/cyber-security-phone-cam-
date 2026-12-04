package cz.rabbithollow.field

import android.graphics.Matrix
import cz.rabbithollow.field.core.*

/** Přímý převod přes souřadnice senzoru nezávisí na shodě viewportů obou streamů. */
object CameraGeometry {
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
