package cz.rabbithollow.field

import android.graphics.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.Image
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import androidx.activity.ComponentActivity
import com.google.ar.core.*
import com.google.ar.core.exceptions.NotYetAvailableException
import cz.rabbithollow.field.core.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class MovingFrame(val bitmap: Bitmap,val time: Double,val projector: ((V2)->V2?)?,val calibrated: Boolean)

/** Experimentální VIO režim. ARCore drží metricky škálovanou kameru ve světě. */
class MovingCamera(private val activity: ComponentActivity, val surface: GLSurfaceView,private val onFrame: (MovingFrame)->Unit,private val onState: (String)->Unit,private val onInvalidated: ()->Unit): GLSurfaceView.Renderer {
    private var session: Session?=null
    private var anchor: Anchor?=null
    private var texture=0
    private var w=1;private var h=1
    private var lastTime=0L
    private var lastCamera: V3?=null
    private var lastAnchor: V3?=null
    private var hadTracking=false
    private var rotation=0
    private val pendingTap=AtomicReference<V2?>(null)
    init { surface.setEGLContextClientVersion(2);surface.preserveEGLContextOnPause=true;surface.setRenderer(this) }
    fun start(): Boolean {
        return try {
            if(ArCoreApk.getInstance().requestInstall(activity,true)==ArCoreApk.InstallStatus.INSTALL_REQUESTED)return false
            if(session==null) {
                session=Session(activity).also { s -> s.configure(Config(s).apply {
                    planeFindingMode=Config.PlaneFindingMode.HORIZONTAL
                    focusMode=Config.FocusMode.AUTO
                    updateMode=Config.UpdateMode.LATEST_CAMERA_IMAGE
                }) }
                val manager=activity.getSystemService(CameraManager::class.java)
                val sensor=manager.getCameraCharacteristics(session!!.cameraConfig.cameraId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                @Suppress("DEPRECATION") val display=activity.windowManager.defaultDisplay.rotation*90
                rotation=(sensor-display+360)%360
            }
            lastTime=0L;lastCamera=null;lastAnchor=null;hadTracking=false
            session!!.resume();surface.onResume()
            onState("POHYB · experimentální · zamiř na vozovku a klepni na ni")
            true
        } catch(_:Exception){ onState("AR sledování není dostupné. Zkus režim pevné kamery nebo aktualizaci Služeb Google Play pro AR.");false }
    }
    fun selectPlane(p: V2) { pendingTap.set(p) }
    fun stop() { surface.onPause();session?.pause();anchor?.detach();anchor=null;lastCamera=null;lastAnchor=null }
    fun close() { stop();session?.close();session=null }
    override fun onSurfaceCreated(gl: GL10?,config: EGLConfig?) {
        val ids=IntArray(1);GLES20.glGenTextures(1,ids,0);texture=ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR)
    }
    override fun onSurfaceChanged(gl: GL10?,width: Int,height: Int) { w=width;h=height }
    private fun invalidateRoad() {
        anchor?.detach();anchor=null;lastAnchor=null;onInvalidated()
    }
    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val s=session ?: return
        try {
            s.setCameraTextureName(texture)
            @Suppress("DEPRECATION") val display=activity.windowManager.defaultDisplay.rotation
            s.setDisplayGeometry(display,w,h)
            val frame=s.update();val camera=frame.camera
            if(camera.trackingState!=TrackingState.TRACKING) {
                if(hadTracking)invalidateRoad()
                hadTracking=false
                onState("Pohyb: poloha není spolehlivě sledována · rychlost pozastavena")
                return
            }
            hadTracking=true
            if(frame.timestamp==0L || frame.timestamp-lastTime<66_000_000L)return
            lastTime=frame.timestamp
            val pose=camera.pose
            val cameraPoint=V3(pose.tx().toDouble(),pose.ty().toDouble(),pose.tz().toDouble())
            if(lastCamera?.let { (cameraPoint-it).length()>3.0 }==true)invalidateRoad()
            lastCamera=cameraPoint
            val intrinsic=camera.imageIntrinsics
            val size=intrinsic.imageDimensions
            fun rawPoint(p: V2): FloatArray = when(rotation) {
                90->floatArrayOf((p.y*size[0]).toFloat(),((1-p.x)*size[1]).toFloat())
                180->floatArrayOf(((1-p.x)*size[0]).toFloat(),((1-p.y)*size[1]).toFloat())
                270->floatArrayOf(((1-p.y)*size[0]).toFloat(),(p.x*size[1]).toFloat())
                else->floatArrayOf((p.x*size[0]).toFloat(),(p.y*size[1]).toFloat())
            }
            pendingTap.getAndSet(null)?.let { tap ->
                val screen=FloatArray(2)
                frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,rawPoint(tap),Coordinates2d.VIEW,screen)
                val hit=frame.hitTest(screen[0],screen[1]).firstOrNull {
                    val plane=it.trackable as? Plane
                    plane!=null && plane.type==Plane.Type.HORIZONTAL_UPWARD_FACING && plane.trackingState==TrackingState.TRACKING && plane.isPoseInPolygon(it.hitPose)
                }
                if(hit!=null) { invalidateRoad();anchor=hit.createAnchor();onState("Pohyb: vozovka ukotvena · experimentální odhad") }
                else onState("Rovina vozovky zatím nenalezena. Pomalu namiř na povrch a zkus znovu.")
            }
            val a=anchor?.takeIf { it.trackingState==TrackingState.TRACKING }
            if(anchor!=null && a==null)invalidateRoad()
            val ap=a?.pose
            val origin=ap?.let { V3(it.tx().toDouble(),it.ty().toDouble(),it.tz().toDouble()) }
            if(origin!=null && lastAnchor?.let { (origin-it).length()>0.05 }==true) {
                invalidateRoad();onState("AR mapa se posunula. Znovu vyber vozovku.")
            } else if(origin!=null)lastAnchor=origin
            val currentAnchor=anchor?.takeIf { it.trackingState==TrackingState.TRACKING }?.pose
            val plane=currentAnchor?.let {
                val n=it.getTransformedAxis(1,1f)
                RoadPlane(V3(it.tx().toDouble(),it.ty().toDouble(),it.tz().toDouble()),V3(n[0].toDouble(),n[1].toDouble(),n[2].toDouble()))
            }
            val focal=intrinsic.focalLength;val center=intrinsic.principalPoint
            val projection: ((V2)->V2?)?=plane?.let { road -> { p: V2 ->
                val px=rawPoint(p)
                val r=pose.rotateVector(floatArrayOf((px[0]-center[0])/focal[0],-(px[1]-center[1])/focal[1],-1f))
                road.intersect(cameraPoint,V3(r[0].toDouble(),r[1].toDouble(),r[2].toDouble()))?.let { V2(it.x,it.z) }
            } }
            frame.acquireCameraImage().use { image ->
                val raw=rgb(image)
                val bitmap=if(rotation==0)raw else Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply { postRotate(rotation.toFloat()) },true)
                onFrame(MovingFrame(bitmap,frame.timestamp/1e9,projection,plane!=null))
            }
        } catch(_:NotYetAvailableException) { /* CPU snímek ještě není dostupný. */ }
        catch(_:Exception) { invalidateRoad();onState("AR kamera přerušena · měření pozastaveno") }
    }
    private fun rgb(image: Image): Bitmap {
        val w=image.width;val h=image.height;val data=ByteArray(w*h*3/2)
        val planes=image.planes
        for(y in 0 until h)for(x in 0 until w)data[y*w+x]=planes[0].buffer.get(y*planes[0].rowStride+x*planes[0].pixelStride)
        var index=w*h
        for(y in 0 until h/2)for(x in 0 until w/2) {
            data[index++]=planes[2].buffer.get(y*planes[2].rowStride+x*planes[2].pixelStride)
            data[index++]=planes[1].buffer.get(y*planes[1].rowStride+x*planes[1].pixelStride)
        }
        val stream=ByteArrayOutputStream();YuvImage(data,android.graphics.ImageFormat.NV21,w,h,null).compressToJpeg(Rect(0,0,w,h),88,stream)
        val bytes=stream.toByteArray();return BitmapFactory.decodeByteArray(bytes,0,bytes.size)
    }
}
