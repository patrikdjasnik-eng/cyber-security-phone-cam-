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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Experimentální VIO režim. ARCore drží metricky škálovanou kameru ve světě. */
class MovingCamera(private val activity: ComponentActivity, val surface: GLSurfaceView,private val onFrame: (CameraFrame)->Unit,private val onState: (String)->Unit,private val onInvalidated: ()->Unit): GLSurfaceView.Renderer {
    private var session: Session?=null
    private var anchor: Anchor?=null
    private var selectedPlane: Plane?=null
    private var depthPolygon=emptyList<V3>() // v souřadnicích kotvy
    private var depthSince: Double?=null
    private var depthLast: Double?=null
    private var depthHeight: Double?=null
    private var depthSamples=0
    private var depthProbeAt=Double.NEGATIVE_INFINITY
    private var depthEnabled=false
    private fun resetDepthCandidate(){depthSince=null;depthLast=null;depthHeight=null;depthSamples=0}
    private val automatic=AutoCalibration()
    private val planeIds=mutableMapOf<Plane,Int>()
    private var nextPlaneId=1
    private data class PlanePick(val plane: Plane,val pose: Pose,val distance: Double)
    private var searchingSince: Double?=null
    @Volatile var diagnosticsText="AR zatím neběželo.";private set
    private val pendingReset=AtomicBoolean(false)
    private var installRequested=false
    var awaitingInstall=false;private set
    var running=false;private set
    private var texture=0
    private var w=1;private var h=1
    private var lastTime=0L
    private var lastCamera: V3?=null
    private var hadTracking=false
    private var rotation=0
    @Volatile var spatialMode=false
    var shouldAnalyze: ()->Boolean={true}
    private val inFlight=AtomicBoolean(false)
    private var program=0
    private var drawLeft=0;private var drawTop=0;private var drawWidth=1;private var drawHeight=1
    private fun buffer(values: FloatArray): FloatBuffer=ByteBuffer.allocateDirect(values.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {put(values);position(0)}
    private val vertices=buffer(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f))
    private val uv=buffer(FloatArray(8))
    private val lastMessage=AtomicReference<String?>(null)
    private fun publishState(message: String) {
        if(lastMessage.getAndSet(message)!=message)onState(message)
    }
    private val pendingTap=AtomicReference<V2?>(null)
    init { surface.setEGLContextClientVersion(2);surface.preserveEGLContextOnPause=true;surface.setRenderer(this) }
    fun start(): Boolean {
        if(running)return true
        lastMessage.set(null)
        awaitingInstall=false
        return try {
            if(ArCoreApk.getInstance().requestInstall(activity,!installRequested)==ArCoreApk.InstallStatus.INSTALL_REQUESTED){installRequested=true;awaitingInstall=true;publishState("Připravuji Služby Google Play pro AR. Dokonči instalaci; pak lze AR používat offline.");return false}
            if(session==null) {
                session=Session(activity).also { s ->
                    depthEnabled=s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                    s.configure(Config(s).apply {
                    if(depthEnabled)depthMode=Config.DepthMode.AUTOMATIC
                    planeFindingMode=Config.PlaneFindingMode.HORIZONTAL
                    focusMode=Config.FocusMode.AUTO
                    updateMode=Config.UpdateMode.LATEST_CAMERA_IMAGE
                }) }
                val manager=activity.getSystemService(CameraManager::class.java)
                val sensor=manager.getCameraCharacteristics(session!!.cameraConfig.cameraId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
                @Suppress("DEPRECATION") val display=activity.windowManager.defaultDisplay.rotation*90
                rotation=(sensor-display+360)%360
            }
            lastTime=0L;lastCamera=null;hadTracking=false
            session!!.resume();surface.onResume()
            running=true
            publishState("AUTO AR · zamiř na zem a chvíli telefonem pomalu pohybuj. Hledám metrickou rovinu.")
            true
        } catch(e: Exception){ publishState("Automatické AR není dostupné (${e.javaClass.simpleName}). Zkus režim Ruční nebo aktualizaci Služeb Google Play pro AR.");false }
    }
    fun selectPlane(p: V2) { pendingTap.set(p) }
    fun recalibrate(){pendingReset.set(true)}
    fun stop() { surface.onPause();session?.pause();running=false;anchor?.detach();anchor=null;selectedPlane=null;depthPolygon=emptyList();resetDepthCandidate();lastCamera=null;searchingSince=null;automatic.reset();planeIds.clear();pendingTap.set(null);pendingReset.set(false)}
    fun close() { stop();session?.close();session=null }
    override fun onSurfaceCreated(gl: GL10?,config: EGLConfig?) {
        val ids=IntArray(1);GLES20.glGenTextures(1,ids,0);texture=ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE)
        val vertex=shader(GLES20.GL_VERTEX_SHADER,"attribute vec2 position; attribute vec2 texcoord; varying vec2 uv; void main(){gl_Position=vec4(position,0.0,1.0);uv=texcoord;}")
        val fragment=shader(GLES20.GL_FRAGMENT_SHADER,"#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES image; varying vec2 uv; void main(){gl_FragColor=texture2D(image,uv);}")
        program=GLES20.glCreateProgram();GLES20.glAttachShader(program,vertex);GLES20.glAttachShader(program,fragment);GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vertex);GLES20.glDeleteShader(fragment)
        val linked=IntArray(1);GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,linked,0);check(linked[0]!=0)
    }
    override fun onSurfaceChanged(gl: GL10?,width: Int,height: Int) { w=width;h=height }
    private fun invalidateRoad() {
        anchor?.detach();anchor=null;selectedPlane=null;depthPolygon=emptyList();resetDepthCandidate();lastCamera=null;searchingSince=null;automatic.reset();onInvalidated()
    }
    private fun planeArea(plane: Plane): Double {
        val points=plane.polygon;val count=points.remaining()/2;val offset=points.position()
        if(count<3)return 0.0
        var sum=0.0
        for(i in 0 until count){val j=(i+1)%count;sum+=points[offset+2*i].toDouble()*points[offset+2*j+1]-points[offset+2*j].toDouble()*points[offset+2*i+1]}
        return kotlin.math.abs(sum)/2
    }
    override fun onDrawFrame(gl: GL10?) {
        GLES20.glViewport(0,0,w,h);GLES20.glClearColor(.027f,.035f,.051f,1f);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val s=session ?: return
        try {
            s.setCameraTextureName(texture)
            @Suppress("DEPRECATION") val display=activity.windowManager.defaultDisplay.rotation
            val textureSize=s.cameraConfig.textureSize
            val rw=if(rotation%180==0)textureSize.width else textureSize.height;val rh=if(rotation%180==0)textureSize.height else textureSize.width
            val scale=minOf(w.toFloat()/rw,h.toFloat()/rh)
            drawWidth=(rw*scale).toInt().coerceAtLeast(1);drawHeight=(rh*scale).toInt().coerceAtLeast(1)
            drawLeft=(w-drawWidth)/2;drawTop=(h-drawHeight)/2
            s.setDisplayGeometry(display,drawWidth,drawHeight)
            val frame=s.update();val camera=frame.camera
            if(pendingReset.getAndSet(false))invalidateRoad()
            if(frame.timestamp!=0L)drawCamera(frame)
            if(camera.trackingState!=TrackingState.TRACKING) {
                if(hadTracking)invalidateRoad()
                hadTracking=false
                publishState("AR nesleduje polohu. Pomalu zamiř na osvětlenou zem s viditelnou strukturou; rychlost pozastavena.")
                return
            }
            hadTracking=true
            if(frame.timestamp==0L || frame.timestamp-lastTime<66_000_000L)return
            lastTime=frame.timestamp
            val pose=camera.pose
            val cameraPoint=V3(pose.tx().toDouble(),pose.ty().toDouble(),pose.tz().toDouble())
            val intrinsic=camera.imageIntrinsics
            val size=intrinsic.imageDimensions
            val focal=intrinsic.focalLength;val center=intrinsic.principalPoint
            fun rawPoint(p: V2): FloatArray = when(rotation) {
                90->floatArrayOf((p.y*size[0]).toFloat(),((1-p.x)*size[1]).toFloat())
                180->floatArrayOf(((1-p.x)*size[0]).toFloat(),((1-p.y)*size[1]).toFloat())
                270->floatArrayOf(((1-p.y)*size[0]).toFloat(),(p.x*size[1]).toFloat())
                else->floatArrayOf((p.x*size[0]).toFloat(),(p.y*size[1]).toFloat())
            }
            fun eligible(hit: HitResult): Boolean {
                val plane=hit.trackable as? Plane ?: return false
                return plane.type==Plane.Type.HORIZONTAL_UPWARD_FACING && plane.trackingState==TrackingState.TRACKING && plane.subsumedBy==null && plane.isPoseInPolygon(hit.hitPose)
            }
            // Sloučení stejné země do rodičovské roviny není ztráta metrického ukotvení.
            selectedPlane?.let {p->val parent=p.subsumedBy
                if(parent!=null && parent.trackingState==TrackingState.TRACKING)selectedPlane=parent
                else if(p.trackingState!=TrackingState.TRACKING)invalidateRoad()
            }
            if(anchor==null) {
                if(planeIds.size>256){planeIds.clear();automatic.reset()}
                val hits=listOf(.5f to .72f,.28f to .8f,.72f to .8f).flatMap {(x,y)->frame.hitTest(drawWidth*x,drawHeight*y)}.filter(::eligible)
                // Známá zem může být vedle tří pomocných paprsků. Prohledej i viditelné sledované roviny.
                val inverse=pose.inverse()
                val visible=s.getAllTrackables(Plane::class.java).filter {it.type==Plane.Type.HORIZONTAL_UPWARD_FACING && it.trackingState==TrackingState.TRACKING && it.subsumedBy==null}.mapNotNull {p->
                    val polygon=p.polygon;val count=polygon.remaining()/2;if(count<3)return@mapNotNull null
                    var x=0f;var z=0f;while(polygon.remaining()>=2){x+=polygon.get();z+=polygon.get()}
                    val anchorPose=p.centerPose.compose(Pose.makeTranslation(x/count,0f,z/count))
                    val local=inverse.transformPoint(floatArrayOf(anchorPose.tx(),anchorPose.ty(),anchorPose.tz()))
                    if(local[2]>=-.1f)return@mapNotNull null
                    val image=floatArrayOf(local[0]/-local[2]*focal[0]+center[0],-local[1]/-local[2]*focal[1]+center[1]);val screen=FloatArray(2)
                    frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,image,Coordinates2d.VIEW,screen)
                    if(screen[0] !in 0f..drawWidth.toFloat() || screen[1] !in drawHeight*.3f..drawHeight.toFloat())return@mapNotNull null
                    PlanePick(p,anchorPose,kotlin.math.sqrt(local.sumOf {it.toDouble()*it}))
                }
                val picks=visible+hits.map {PlanePick(it.trackable as Plane,it.hitPose,it.distance.toDouble())}
                val byId=picks.associateBy {planeIds.getOrPut(it.plane){nextPlaneId++}}
                val candidates=byId.map {(id,pick)->val p=pick.plane;PlaneCandidate(id,planeArea(p),cameraPoint.y-p.centerPose.ty(),pick.distance,p.centerPose.ty().toDouble())}
                val usable=candidates.filter(automatic::accepts)
                diagnosticsText="Viditelné roviny: ${visible.size}; kandidáti: ${candidates.size}; vhodní: ${usable.size}. "+candidates.take(6).joinToString {"#${it.id}: plocha %.2f m², pod kamerou %.2f m, vzdálenost %.2f m".format(java.util.Locale.ROOT,it.area,it.heightBelowCamera,it.distance)}
                val chosen=automatic.observe(candidates,frame.timestamp/1e9)?.let {byId[it]}
                if(chosen!=null){invalidateRoad();anchor=chosen.plane.createAnchor(chosen.pose);selectedPlane=chosen.plane;publishState("AUTO · rovina ukotvena. Ověř fialově vyznačenou zem; klepnutím můžeš vybrat jinou.")}
                else {
                    val now=frame.timestamp/1e9;if(searchingSince==null)searchingSince=now
                    val help=if(now-searchingSince!!>10)" Zem zatím nezaměřena; zamiř na strukturovanou plochu před sebou, nebo použij Ruční."else " Zamiř níž a pomalu telefonem pohybuj."
                    // Hloubkové body jsou metrická záloha, nikoli libovolná rovina ve fiktivní vzdálenosti.
                    if(depthEnabled && usable.isEmpty() && now-searchingSince!!>=2.0) {
                      if(now-depthProbeAt>=.25 || now<depthProbeAt){
                        depthProbeAt=now
                        val samples=buildList<V3> {
                            for(y in listOf(.55f,.65f,.75f,.85f,.94f))for(x in listOf(.12f,.30f,.50f,.70f,.88f)) {
                                val hit=frame.hitTest(drawWidth*x,drawHeight*y).firstOrNull { it.trackable is DepthPoint } ?: continue
                                val normal=hit.hitPose.getTransformedAxis(1,1f)
                                if(normal[1]<.90f)continue
                                add(V3(hit.hitPose.tx().toDouble(),hit.hitPose.ty().toDouble(),hit.hitPose.tz().toDouble()))
                            }
                        }
                        val ground=DepthGround.fit(samples,cameraPoint)
                        diagnosticsText += "; Depth: ${samples.size} bodů; ${if(ground==null) "bez roviny" else "kandidát země"}"
                        if(ground==null)resetDepthCandidate() else {
                            if(depthLast?.let {now-it>1.0}!=false || depthHeight?.let {kotlin.math.abs(it-ground.height)>.10}!=false){resetDepthCandidate();depthSince=now}
                            depthLast=now;depthHeight=ground.height;depthSamples++
                            if(depthSamples>=6 && now-(depthSince ?: now)>=.8){
                                val center=ground.polygon.reduce {a,b->a+b}*(1.0/ground.polygon.size)
                                val origin=Pose.makeTranslation(center.x.toFloat(),ground.height.toFloat(),center.y.toFloat())
                                val local=ground.polygon.map {V3(it.x-center.x,0.0,it.y-center.y)}
                                invalidateRoad();anchor=s.createAnchor(origin);depthPolygon=local
                                publishState("DEPTH · odhad země z hloubkových bodů. Ověř fialovou plochu; platí jen uvnitř ní.")
                            }
                        }
                      }
                    } else resetDepthCandidate()
                    if(anchor==null)publishState(when {
                        candidates.isEmpty()->"AR sleduje telefon · zemi hledám (${visible.size} viditelných rovin).$help"
                        usable.isEmpty()->"AR našlo plochy, zatím žádnou vhodnou zem. Zkus větší a bližší plochu; případně Ruční."
                        else->"Stabilizuji kalibraci · ${(automatic.progress*100).toInt()} % · ${usable.size} vhodných ploch${if(now-searchingSince!!>10)". Sleduj chvíli stejnou zem; případně použij Ruční."else ""}"
                    })
                }
            }
            pendingTap.getAndSet(null)?.let { tap ->
                val screen=FloatArray(2)
                frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,rawPoint(tap),Coordinates2d.VIEW,screen)
                val hit=frame.hitTest(screen[0],screen[1]).firstOrNull(::eligible)
                if(hit!=null) { invalidateRoad();anchor=hit.createAnchor();selectedPlane=hit.trackable as Plane;publishState("AR · vybraná rovina ukotvena · měřítko v metrech určilo AR") }
                else publishState("Rovina v bodě zatím nenalezena. Depth může automaticky zaměřit zem; případně použij Ruční.")
            }
            val a=anchor?.takeIf { it.trackingState==TrackingState.TRACKING }
            if(anchor!=null && a==null)invalidateRoad()
            val currentAnchor=anchor?.takeIf { it.trackingState==TrackingState.TRACKING }?.pose
            val relativeCamera=currentAnchor?.inverse()?.transformPoint(floatArrayOf(pose.tx(),pose.ty(),pose.tz()))?.let {V3(it[0].toDouble(),it[1].toDouble(),it[2].toDouble())}
            if(relativeCamera!=null && lastCamera?.let {(relativeCamera-it).length()>3.0}==true){invalidateRoad();publishState("AR poloha skokově změněna vůči ukotvení · zaměřuji znovu.");return}
            lastCamera=relativeCamera
            val plane=currentAnchor?.let {
                val n=it.getTransformedAxis(1,1f)
                RoadPlane(V3(it.tx().toDouble(),it.ty().toDouble(),it.tz().toDouble()),V3(n[0].toDouble(),n[1].toDouble(),n[2].toDouble()))
            }
            val worldVertices=selectedPlane?.let {p->val polygon=p.polygon;buildList {
                while(polygon.remaining()>=2){val q=p.centerPose.transformPoint(floatArrayOf(polygon.get(),0f,polygon.get()));add(V3(q[0].toDouble(),q[1].toDouble(),q[2].toDouble()))}
            }} ?: currentAnchor?.let {a->depthPolygon.map {v->val q=a.transformPoint(floatArrayOf(v.x.toFloat(),v.y.toFloat(),v.z.toFloat()));V3(q[0].toDouble(),q[1].toDouble(),q[2].toDouble())}}.orEmpty()
            val reference=currentAnchor?.let {a->
                val x=a.getTransformedAxis(0,1f);val z=a.getTransformedAxis(2,1f)
                PlaneReference(V3(a.tx().toDouble(),a.ty().toDouble(),a.tz().toDouble()),V3(x[0].toDouble(),x[1].toDouble(),x[2].toDouble()),V3(z[0].toDouble(),z[1].toDouble(),z[2].toDouble()))
            }
            val patch=plane?.takeIf {worldVertices.size>=3}?.let {GroundPatch(it,worldVertices.map {v->V2(v.x,v.z)},reference)}
            val projection: ((V2)->V2?)?=patch?.let { ground -> { p: V2 ->
                val px=rawPoint(p)
                val r=pose.rotateVector(floatArrayOf((px[0]-center[0])/focal[0],-(px[1]-center[1])/focal[1],-1f))
                ground.project(cameraPoint,V3(r[0].toDouble(),r[1].toDouble(),r[2].toDouble()))
            } }
            val inverse=pose.inverse()
            val localVertices=worldVertices.map {v->val p=inverse.transformPoint(floatArrayOf(v.x.toFloat(),v.y.toFloat(),v.z.toFloat()));V3(p[0].toDouble(),p[1].toDouble(),p[2].toDouble())}
            val clipped=buildList {
                localVertices.indices.forEach {i->val a=localVertices[i];val b=localVertices[(i+1)%localVertices.size];val ai=a.z<=-.1;val bi=b.z<=-.1
                    if(ai)add(a)
                    if(ai!=bi)add(a+(b-a)*((-.1-a.z)/(b.z-a.z)))
                }
            }
            val outline=GroundPatch.clipImagePolygon(clipped.map {v->
                val x=(v.x/-v.z*focal[0]+center[0])/size[0];val y=(-v.y/-v.z*focal[1]+center[1])/size[1]
                when(rotation){90->V2(1-y,x);180->V2(1-x,1-y);270->V2(y,1-x);else->V2(x,y)}
            })
            if(!shouldAnalyze() || !inFlight.compareAndSet(false,true))return
            try {frame.acquireCameraImage().use { image ->
                val raw=rgb(image)
                val bitmap=if(rotation==0)raw else Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply {postRotate(rotation.toFloat())},true).also {if(it!==raw)raw.recycle()}
                fun point(p: V2): V2 {val view=FloatArray(2);frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,rawPoint(p),Coordinates2d.VIEW,view);return V2((view[0]+drawLeft)/w.toDouble(),(view[1]+drawTop)/h.toDouble())}
                val mapping=FrameMapping.fromPoints(point(V2(0.0,0.0)),point(V2(1.0,0.0)),point(V2(0.0,1.0)))
                val viewport=Box(drawLeft/w.toDouble(),drawTop/h.toDouble(),(drawLeft+drawWidth)/w.toDouble(),(drawTop+drawHeight)/h.toDouble())
                val spatial=if(spatialMode)runCatching {
                    fun surfaceHit(x: Double,y: Double): HitResult? {
                        val screen=FloatArray(2)
                        frame.transformCoordinates2d(Coordinates2d.IMAGE_PIXELS,rawPoint(V2(x,y)),Coordinates2d.VIEW,screen)
                        return frame.hitTest(screen[0],screen[1]).firstOrNull { hit->
                            val track=hit.trackable
                            hit.distance.isFinite() && hit.distance in .2f..15f &&
                                ((track is Plane && track.trackingState==TrackingState.TRACKING && track.isPoseInPolygon(hit.hitPose)) ||
                                    (track is DepthPoint && track.trackingState==TrackingState.TRACKING))
                        }
                    }
                    val mid=surfaceHit(.5,.5)
                    mid?.let { hit->
                        val plane=hit.trackable as? Plane
                        val left=surfaceHit(.4,.5)
                        val right=surfaceHit(.6,.5)
                        val span=if(plane!=null && left!=null && right!=null && left.trackable==plane && right.trackable==plane){
                            val a=left.hitPose;val b=right.hitPose
                            V3((a.tx()-b.tx()).toDouble(),(a.ty()-b.ty()).toDouble(),(a.tz()-b.tz()).toDouble()).length().takeIf {it.isFinite() && it>0}
                        }else null
                        SpatialReading(hit.distance.toDouble(),span,if(plane!=null)"AR rovina"else "AR Depth")
                    }
                }.getOrNull()else null
                onFrame(CameraFrame(bitmap,frame.timestamp/1e9,mapping,projection,viewport,outline,spatial=spatial,finished={inFlight.set(false)}))
            }} catch(e: Exception){inFlight.set(false);throw e}
        } catch(_:NotYetAvailableException) { /* CPU snímek ještě není dostupný. */ }
        catch(e: Exception) { invalidateRoad();publishState("AR kamera přerušena (${e.javaClass.simpleName}) · měření pozastaveno; zkus Ruční nebo nové zaměření.") }
    }
    private fun shader(type: Int,source: String): Int {
        val shader=GLES20.glCreateShader(type);GLES20.glShaderSource(shader,source);GLES20.glCompileShader(shader)
        val compiled=IntArray(1);GLES20.glGetShaderiv(shader,GLES20.GL_COMPILE_STATUS,compiled,0)
        check(compiled[0]!=0);return shader
    }
    private fun drawCamera(frame: Frame) {
        vertices.position(0);uv.position(0)
        frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,vertices,Coordinates2d.TEXTURE_NORMALIZED,uv)
        vertices.position(0);uv.position(0)
        GLES20.glViewport(drawLeft,h-drawTop-drawHeight,drawWidth,drawHeight);GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(program);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"image"),0)
        val position=GLES20.glGetAttribLocation(program,"position");val tex=GLES20.glGetAttribLocation(program,"texcoord")
        GLES20.glEnableVertexAttribArray(position);GLES20.glEnableVertexAttribArray(tex)
        GLES20.glVertexAttribPointer(position,2,GLES20.GL_FLOAT,false,0,vertices);GLES20.glVertexAttribPointer(tex,2,GLES20.GL_FLOAT,false,0,uv)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4)
        GLES20.glDisableVertexAttribArray(position);GLES20.glDisableVertexAttribArray(tex)
    }
    private fun rgb(image: Image): Bitmap {
        val planes=image.planes.map {YuvRgb.Plane(it.buffer,it.rowStride,it.pixelStride)}
        val pixels=YuvRgb.convert(image.width,image.height,planes[0],planes[1],planes[2])
        return Bitmap.createBitmap(pixels,image.width,image.height,Bitmap.Config.ARGB_8888)
    }
}
