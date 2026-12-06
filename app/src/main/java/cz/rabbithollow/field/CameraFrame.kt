package cz.rabbithollow.field

import android.graphics.Bitmap
import cz.rabbithollow.field.core.*
import java.util.concurrent.atomic.AtomicBoolean

class CameraFrame(val bitmap: Bitmap,val time: Double,val mapping: FrameMapping?,val projector: ((V2)->V2?)?=null,val viewport: Box?=null,val planeOutline: List<V2> = emptyList(),val bearing: ((V2)->V3?)?=null,val spatial: SpatialReading?=null,private val finished: ()->Unit={}) : AutoCloseable {
    private val released=AtomicBoolean(false)
    override fun close() {if(released.compareAndSet(false,true)){bitmap.recycle();finished()}}
}

enum class CameraQuality(val label: String,val width: Int,val height: Int,val intervalMs: Long) {
    BALANCED("Vyvážená",1280,720,110),DETAIL("Detail štítků",1920,1080,160)
}

data class CameraStatus(val lens: String="Hlavní",val preview: String="Čekám na kameru",val analysis: String="—",val zoom: Float=1f,
    val minZoom: Float=1f,val maxZoom: Float=4f,val hasFlash: Boolean=false,val torch: Boolean=false,
    val minExposure: Int=0,val maxExposure: Int=0,val exposureIndex: Int=0,val exposureStep: Float=0f,val running: Boolean=false)
