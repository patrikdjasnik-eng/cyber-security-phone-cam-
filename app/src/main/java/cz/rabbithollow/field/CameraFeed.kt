package cz.rabbithollow.field

import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.camera.view.transform.CoordinateTransform
import androidx.camera.view.transform.ImageProxyTransformFactory
import androidx.core.content.ContextCompat
import cz.rabbithollow.field.core.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** GPU náhled běží nezávisle na detekci. Bitmapa vzniká pouze pro přijatý analytický snímek. */
@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class,androidx.camera.view.TransformExperimental::class)
class CameraFeed(private val activity: ComponentActivity,private val view: PreviewView,
    private val onFrame: (CameraFrame)->Unit,private val onState: (CameraStatus)->Unit,
    private val onMessage: (String)->Unit,private val onFocus: (Boolean)->Unit) {
    private val main=ContextCompat.getMainExecutor(activity)
    private val worker=Executors.newSingleThreadExecutor()
    private val inFlight=AtomicBoolean(false)
    private val factory=ImageProxyTransformFactory().apply { isUsingCropRect=true;isUsingRotationDegrees=true }
    private var provider: ProcessCameraProvider?=null
    private var camera: Camera?=null
    @Volatile private var generation=0
    private var lensIndex=0
    private var mainEquivalent=26f
    private var lenses: List<CameraInfo> = emptyList()
    private var lastAnalysis=0L
    private var selectedLensId: String?=null
    private var focusSerial=0
    private var recoveryAttempts=0
    private var recoveryScheduled=false
    private var requested=false
    var status=CameraStatus();private set
    var quality=CameraQuality.BALANCED;private set
    var barcodeMode=true
    var airMode=false
    private var opticsBlockedUntil=0L
    var shouldAnalyze: ()->Boolean={true}
    var diagnostics: PipelineDiagnostics?=null
    init {view.implementationMode=PreviewView.ImplementationMode.COMPATIBLE;view.scaleType=PreviewView.ScaleType.FIT_CENTER}
    private fun publish(next: CameraStatus) {status=next;onState(next)}
    private fun equivalent(info: CameraInfo): Float {
        val c=Camera2CameraInfo.from(info)
        val focal=c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return 26f
        val sensor=c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: return focal
        return focal*36f/sensor
    }
    private fun lensName(info: CameraInfo): String {
        val ratio=equivalent(info)/mainEquivalent
        return when {ratio<.85f->"Široký";ratio>1.3f->"Tele";else->"Hlavní"}
    }
    fun start() {
        if(camera!=null || requested)return
        requested=true;recoveryAttempts=0
        openCamera()
    }
    private fun openCamera() {
        if(!requested)return
        val version=++generation
        view.post {
            val future=ProcessCameraProvider.getInstance(activity)
            future.addListener({
                if(version!=generation)return@addListener
                try {
                    provider=future.get()
                    lenses=provider!!.availableCameraInfos.filter {Camera2CameraInfo.from(it).getCameraCharacteristic(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK}.sortedBy {equivalent(it)}
                    val default=CameraSelector.DEFAULT_BACK_CAMERA.filter(lenses).firstOrNull() ?: lenses.firstOrNull() ?: error("Chybí zadní kamera")
                    mainEquivalent=equivalent(default)
                    lensIndex=lenses.indexOfFirst {Camera2CameraInfo.from(it).cameraId==selectedLensId}.takeIf {it>=0} ?: lenses.indexOf(default)
                    bind()
                } catch(e: Exception){diagnostics?.failure("Kamera: ${e.javaClass.simpleName}: ${e.message.orEmpty()}");recover("Kameru se nepodařilo otevřít.")}
            },main)
        }
    }
    private fun selector(size: Size)=ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(ResolutionStrategy(size,ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()
    private fun bind(allowFallback: Boolean=true) {
        val owner=provider ?: return
        val info=lenses.getOrNull(lensIndex) ?: return
        val version=++generation
        selectedLensId=Camera2CameraInfo.from(info).cameraId
        val selection=CameraSelector.Builder().addCameraFilter {list->list.filter {it==info}}.build()
        val previewBuilder=Preview.Builder().setResolutionSelector(selector(Size(1920,1080)))
        if(airMode)androidx.camera.camera2.interop.Camera2Interop.Extender(previewBuilder)
            .setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            .setCaptureRequestOption(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        val preview=previewBuilder.build()
        val characteristics=Camera2CameraInfo.from(info)
        val focal=characteristics.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.singleOrNull()
        val physical=characteristics.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val pixels=characteristics.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val lens=if(airMode && focal!=null && focal>0 && physical!=null && physical.width>0 && physical.height>0 && pixels!=null)
            LensEstimate(focal*pixels.width/physical.width.toDouble(),focal*pixels.height/physical.height.toDouble(),pixels.width/2.0,pixels.height/2.0)else null
        val size=if(barcodeMode)Size(quality.width,quality.height) else Size(960,540)
        val analysis=ImageAnalysis.Builder().setResolutionSelector(selector(size))
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        analysis.setAnalyzer(worker) {image->
            var reserved=false
            var bitmap: Bitmap?=null
            try {
                if(version!=generation)return@setAnalyzer
                diagnostics?.capture()
                val now=SystemClock.elapsedRealtime()
                if(version!=generation || !shouldAnalyze() || now-lastAnalysis<quality.intervalMs || !inFlight.compareAndSet(false,true))return@setAnalyzer
                reserved=true;lastAnalysis=now
                val source=runCatching {factory.getOutputTransform(image)}.getOrNull()
                val sensorToBuffer=Matrix(image.imageInfo.sensorToBufferTransformMatrix)
                val rawWidth=image.width;val rawHeight=image.height
                val raw=image.toBitmap();val rotation=image.imageInfo.rotationDegrees
                val result=if(rotation==0)raw else Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply {postRotate(rotation.toFloat())},true).also {if(it!==raw)raw.recycle()}
                bitmap=result
                val time=image.imageInfo.timestamp/1e9
                val posted = view.post framePost@{
                    if(version!=generation){result.recycle();inFlight.set(false);return@framePost}
                    val direct=runCatching {view.sensorToViewTransform?.let {CameraGeometry.fromSensor(sensorToBuffer,it,rawWidth,rawHeight,rotation,view.width,view.height)}}.getOrNull()
                    val mapping=direct ?: runCatching {
                        val target=view.outputTransform ?: return@runCatching null
                        if(source==null || view.width==0 || view.height==0)return@runCatching null
                        val points=floatArrayOf(0f,0f,result.width.toFloat(),0f,0f,result.height.toFloat());CoordinateTransform(source,target).mapPoints(points)
                        FrameMapping.fromPoints(V2(points[0]/view.width.toDouble(),points[1]/view.height.toDouble()),
                            V2(points[2]/view.width.toDouble(),points[3]/view.height.toDouble()),V2(points[4]/view.width.toDouble(),points[5]/view.height.toDouble()))
                    }.getOrNull()
                    // Chybějící zarovnání skryje rámečky, ale nesmí zablokovat samotný detektor.
                    diagnostics?.deliver(mapping!=null)
                    // Matice mezi streamy negarantuje digitální zoom. Odhad letu proto pouze při 1×.
                    val bearing=if(lens!=null && kotlin.math.abs(status.zoom-1f)<.001f && SystemClock.elapsedRealtime()>=opticsBlockedUntil)
                        CameraGeometry.bearing(sensorToBuffer,rawWidth,rawHeight,rotation,lens)else null
                    val frame=CameraFrame(result,time,mapping,bearing=bearing,finished={inFlight.set(false)})
                    try {onFrame(frame)} catch(e: Exception){frame.close();diagnostics?.failure(e.javaClass.simpleName+": "+e.message);onMessage("Snímek se nepodařilo zpracovat. Otevři diagnostiku.")}
                }
                if(!posted){result.recycle();bitmap=null;inFlight.set(false);reserved=false;diagnostics?.failure("Náhled nepřijal analytický snímek.")}
            } catch(e: Exception){bitmap?.recycle();if(reserved)inFlight.set(false);diagnostics?.failure(e.javaClass.simpleName+": "+e.message);activity.runOnUiThread {onMessage("Analýza snímku byla přerušena. Otevři diagnostiku.")}}
            finally {image.close()}
        }
        camera?.cameraInfo?.zoomState?.removeObservers(activity)
        camera?.cameraInfo?.cameraState?.removeObservers(activity)
        owner.unbindAll()
        camera=null
        preview.setSurfaceProvider(view.surfaceProvider)
        val group=UseCaseGroup.Builder().addUseCase(preview).addUseCase(analysis)
        view.viewPort?.let {group.setViewPort(it)}
        try {camera=owner.bindToLifecycle(activity,selection,group.build())}
        catch(e: IllegalArgumentException) {
            if(allowFallback && quality==CameraQuality.DETAIL){quality=CameraQuality.BALANCED;onMessage("Kamera zvolila vyvážený profil; kombinaci vyšších rozlišení nepodporuje.");bind(false);return}
            throw e
        }
        val current=camera!!
        val exposure=current.cameraInfo.exposureState
        val p=preview.resolutionInfo?.resolution;val a=analysis.resolutionInfo?.resolution
        publish(CameraStatus(lensName(info),p?.let {"${it.width} × ${it.height}"} ?: "Nativní náhled",a?.let {"${it.width} × ${it.height}"} ?: "—",
            hasFlash=current.cameraInfo.hasFlashUnit(),minExposure=exposure.exposureCompensationRange.lower,maxExposure=exposure.exposureCompensationRange.upper,
            exposureIndex=exposure.exposureCompensationIndex,exposureStep=exposure.exposureCompensationStep.toFloat(),running=true))
        current.cameraInfo.zoomState.observe(activity) {z->publish(status.copy(zoom=z.zoomRatio,minZoom=z.minZoomRatio,maxZoom=z.maxZoomRatio.coerceAtMost(8f)))}
        current.cameraInfo.zoomState.value?.let {z->current.cameraControl.setZoomRatio(1f.coerceIn(z.minZoomRatio,z.maxZoomRatio))}
        current.cameraInfo.cameraState.observe(activity) {state->if(state.error!=null && version==generation)recover("Kamera ohlásila chybu (${state.error!!.code}).")}
        onMessage("Celý záběr · ${status.lens.lowercase()} objektiv · klepni pro ostření")
    }
    private fun recover(message: String) {
        if(!requested || recoveryScheduled)return
        if(recoveryAttempts>=2){
            onMessage("$message Automatická obnova nebyla úspěšná.")
            return
        }
        recoveryAttempts++
        recoveryScheduled=true
        val version=generation
        onMessage("$message Obnovuji kameru ($recoveryAttempts/2)…")
        view.postDelayed({
            if(version==generation && requested){
                recoveryScheduled=false
                camera?.cameraInfo?.zoomState?.removeObservers(activity)
                camera?.cameraInfo?.cameraState?.removeObservers(activity)
                provider?.unbindAll();camera=null
                publish(status.copy(running=false,torch=false))
                openCamera()
            }
        },1000L)
    }
    private fun rebindSafely() {
        try {bind()} catch(e: Exception) {
            diagnostics?.failure("Konfigurace kamery: "+e.javaClass.simpleName)
            recover("Konfigurace kamery není dostupná.")
        }
    }
    fun setQuality(next: CameraQuality) {if(quality!=next){quality=next;if(camera!=null)rebindSafely()}}
    fun nextLens() {if(lenses.size>1){lensIndex=(lensIndex+1)%lenses.size;rebindSafely()}else onMessage("Další zadní objektiv Android nezpřístupnil.")}
    fun zoom(progress: Float)=zoomRatio(ZoomScale.ratio(progress.toDouble(),status.minZoom.toDouble(),status.maxZoom.toDouble()).toFloat())
    fun zoomRatio(ratio: Float) {
        val c=camera ?: return;val version=generation
        opticsBlockedUntil=SystemClock.elapsedRealtime()+1000
        val future=c.cameraControl.setZoomRatio(ratio.coerceIn(status.minZoom,status.maxZoom))
        future.addListener({if(version==generation)try {future.get()}catch(_:Exception){onMessage("Změna přiblížení nebyla dokončena.")}},main)
    }
    fun focus(x: Float,y: Float) {
        val c=camera ?: return
        val point=view.meteringPointFactory.createPoint(x,y)
        val version=generation
        val focusRequest=++focusSerial
        val future=c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(point,FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE).setAutoCancelDuration(4,TimeUnit.SECONDS).build())
        future.addListener({if(version==generation && focusRequest==focusSerial)try {onFocus(future.get().isFocusSuccessful)}catch(_:Exception){onFocus(false)}},main)
    }
    fun setExposure(index: Int) {
        val c=camera ?: return;val version=generation
        val future=c.cameraControl.setExposureCompensationIndex(index.coerceIn(status.minExposure,status.maxExposure))
        future.addListener({if(version==generation)try {publish(status.copy(exposureIndex=future.get()))}catch(_:Exception){onMessage("Expozici se nepodařilo změnit.")}},main)
    }
    fun toggleTorch() {
        val c=camera ?: return;if(!status.hasFlash){onMessage("Tento objektiv nemá přisvícení.");return}
        val next=!status.torch;val version=generation;val future=c.cameraControl.enableTorch(next)
        future.addListener({if(version==generation)try {future.get();publish(status.copy(torch=next))}catch(_:Exception){onMessage("Přisvícení není dostupné.")}},main)
    }
    fun stop() {requested=false;recoveryScheduled=false;generation++;camera?.cameraInfo?.zoomState?.removeObservers(activity);camera?.cameraInfo?.cameraState?.removeObservers(activity);provider?.unbindAll();camera=null;publish(status.copy(running=false,torch=false))}
    fun close() {stop();worker.shutdown()}
}
