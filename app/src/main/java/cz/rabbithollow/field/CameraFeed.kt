package cz.rabbithollow.field

import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.os.SystemClock
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/** Celý analyzovaný obraz se zobrazuje s FIT_CENTER. Žádné skryté oříznutí náhledu. */
@androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
class CameraFeed(private val activity: ComponentActivity, private val onFrame: (Bitmap, Double) -> Unit, private val onState: (String) -> Unit) {
    private val worker=Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider?=null
    private var camera: Camera?=null
    private var generation=0
    private var lensIndex=0
    private var lenses: List<CameraInfo> = emptyList()
    var zoomMin=1f; private set
    var zoomMax=4f; private set
    var torch=false; private set
    fun start() {
        val epoch=++generation
        val future=ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if(epoch!=generation)return@addListener
            try {
                provider=future.get()
                lenses=provider!!.availableCameraInfos.filter {
                    Camera2CameraInfo.from(it).getCameraCharacteristic(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK
                }.sortedBy {
                    Camera2CameraInfo.from(it).getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.minOrNull() ?: 99f
                }
                // Nejširší dostupný zadní objektiv; skryté fyzické kamery Android nemusí zpřístupnit.
                lensIndex=lensIndex.coerceIn(0,(lenses.size-1).coerceAtLeast(0))
                bind()
            } catch(_:Exception){onState("Kameru se nepodařilo otevřít. Zkontroluj oprávnění a jiné aplikace.")}
        },ContextCompat.getMainExecutor(activity))
    }
    private fun bind() {
        val owner=provider ?: return
        val info=lenses.getOrNull(lensIndex)
        val selector=if(info==null)CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.Builder().addCameraFilter { list -> list.filter { it==info } }.build()
        val analysis=ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280,720),ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        val epoch=generation
        analysis.setAnalyzer(worker) { image ->
            try {
                if(epoch==generation) {
                    val raw=image.toBitmap()
                    val rotation=image.imageInfo.rotationDegrees
                    val bitmap=if(rotation==0)raw else Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply { postRotate(rotation.toFloat()) },true)
                    onFrame(bitmap,image.imageInfo.timestamp/1e9)
                }
            } catch(_:Exception){ activity.runOnUiThread { onState("Chyba zpracování obrazu kamery.") } }
            finally { image.close() }
        }
        owner.unbindAll()
        camera=owner.bindToLifecycle(activity,selector,analysis)
        camera!!.cameraInfo.zoomState.observe(activity) { z -> zoomMin=z.minZoomRatio;zoomMax=z.maxZoomRatio.coerceAtMost(8f) }
        camera!!.cameraInfo.zoomState.value?.let { zoomMin=it.minZoomRatio;zoomMax=it.maxZoomRatio.coerceAtMost(8f) }
        camera!!.cameraControl.setZoomRatio(zoomMin)
        torch=false
        val focus=SurfaceOrientedMeteringPointFactory(1f,1f).createPoint(0.5f,0.5f)
        camera!!.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(focus).build())
        onState("Zadní kamera · celý záběr")
    }
    fun nextLens() { if(lenses.size>1) { lensIndex=(lensIndex+1)%lenses.size;generation++;bind() } else onState("Další zadní objektiv Android nezpřístupnil.") }
    fun zoom(fraction: Float) { camera?.cameraControl?.setZoomRatio(zoomMin+(zoomMax-zoomMin)*fraction.coerceIn(0f,1f)) }
    fun toggleTorch() { if(camera?.cameraInfo?.hasFlashUnit()==true) {torch=!torch;camera?.cameraControl?.enableTorch(torch)} }
    fun stop() { generation++;provider?.unbindAll();camera=null }
    fun close() { stop();worker.shutdown() }
}
