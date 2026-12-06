package cz.rabbithollow.field

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import cz.rabbithollow.field.core.*
import java.util.concurrent.TimeUnit

data class CodeHit(val value: String?,val format: String,val box: Box)
class OnDeviceVision(private val context: Context) : AutoCloseable {
    private var detector: ObjectDetector?=null
    private var animalDetector: ObjectDetector?=null
    private val scanner=BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).enableAllPotentialBarcodes().build())
    private val reader=com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS)
    private val materialLabelerDelegate=lazy {
        com.google.mlkit.vision.label.ImageLabeling.getClient(
            com.google.mlkit.vision.label.defaults.ImageLabelerOptions.Builder().setConfidenceThreshold(.65f).build())
    }
    fun materials(bitmap: Bitmap): List<Pair<String,Float>> {
        val width=(bitmap.width/2).coerceAtLeast(1);val height=(bitmap.height/2).coerceAtLeast(1)
        val crop=Bitmap.createBitmap(bitmap,(bitmap.width-width)/2,(bitmap.height-height)/2,width,height)
        val owned=crop.copy(Bitmap.Config.ARGB_8888,false)
        if(crop!==bitmap)crop.recycle()
        val task=try {materialLabelerDelegate.value.process(InputImage.fromBitmap(owned,0))} catch(e: Exception){owned.recycle();throw e}
        task.addOnCompleteListener(java.util.concurrent.Executor {it.run()}) {owned.recycle()}
        return Tasks.await(task,5,TimeUnit.SECONDS).mapNotNull {label->
            val name=when(label.text.lowercase(java.util.Locale.ROOT)){
                "metal"->"Kov";"textile"->"Textil";"leather"->"Kůže";"paper"->"Papír"
                "cotton"->"Bavlna";"wool"->"Vlna";"denim"->"Džínovina"
                "porcelain"->"Porcelán";"brick"->"Cihla";"asphalt"->"Asfalt"
                "rock"->"Kámen";"sand"->"Písek";"soil"->"Zemina";"ice"->"Led"
                else->null
            }
            if(name==null || !label.confidence.isFinite() || label.confidence<.65f)null else name to label.confidence
        }.sortedByDescending {it.second}.take(3)
    }
    fun vehicles(bitmap: Bitmap,animals: Boolean=false,universal: Boolean=false): List<Vehicle> {
        fun create(asset: String)=ObjectDetector.createFromOptions(context,ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(asset).build())
            .setRunningMode(RunningMode.IMAGE).setMaxResults(50).setScoreThreshold(0.30f).build())
        val selected=if(animals)animalDetector ?: create("efficientdet_lite2.tflite").also {animalDetector=it}
            else detector ?: create("efficientdet_lite0.tflite").also {detector=it}
        // MPImage spravuje životnost svého bitmapového kontejneru; náhled má vlastní kopii.
        val inferenceBitmap=bitmap.copy(Bitmap.Config.ARGB_8888,false)
        val input=BitmapImageBuilder(inferenceBitmap).build()
        try {
            return selected.detect(input).detections().mapNotNull { detection ->
                val category=detection.categories().maxByOrNull { it.score() } ?: return@mapNotNull null
                val label=MotionClasses.normalized(category.categoryName())
                if(!universal && label !in (if(animals)MotionClasses.animals else MotionClasses.traffic))return@mapNotNull null
                val b=detection.boundingBox()
                Vehicle(Box(b.left/bitmap.width.toDouble(),b.top/bitmap.height.toDouble(),b.right/bitmap.width.toDouble(),b.bottom/bitmap.height.toDouble()),category.categoryName(),category.score().toDouble(),null)
            }
        } finally { input.close() }
    }
    fun codes(bitmap: Bitmap): List<CodeHit> {
        // Při timeoutu může ML Kit stále pracovat. Vlastní kopie žije až do dokončení úlohy.
        val owned=bitmap.copy(Bitmap.Config.ARGB_8888,false)
        val task=try {scanner.process(InputImage.fromBitmap(owned,0))} catch(e: Exception){owned.recycle();throw e}
        task.addOnCompleteListener(java.util.concurrent.Executor {it.run()}) {owned.recycle()}
        return Tasks.await(task,5,TimeUnit.SECONDS).mapNotNull {barcode->
            val b=barcode.boundingBox ?: return@mapNotNull null
            CodeHit(barcode.rawValue,formatName(barcode.format),Box(b.left/bitmap.width.toDouble(),b.top/bitmap.height.toDouble(),b.right/bitmap.width.toDouble(),b.bottom/bitmap.height.toDouble()))
        }
    }
    fun text(bitmap: Bitmap): List<CodeHit> {
        val owned=bitmap.copy(Bitmap.Config.ARGB_8888,false)
        val task=try {reader.process(InputImage.fromBitmap(owned,0))} catch(e: Exception){owned.recycle();throw e}
        task.addOnCompleteListener(java.util.concurrent.Executor {it.run()}) {owned.recycle()}
        return Tasks.await(task,5,TimeUnit.SECONDS).textBlocks.mapNotNull {block->
            val b=block.boundingBox ?: return@mapNotNull null
            CodeHit(block.text,"TEXT",Box(b.left/bitmap.width.toDouble(),b.top/bitmap.height.toDouble(),b.right/bitmap.width.toDouble(),b.bottom/bitmap.height.toDouble()))
        }
    }
    override fun close() { detector?.close();animalDetector?.close();scanner.close();reader.close();if(materialLabelerDelegate.isInitialized())materialLabelerDelegate.value.close() }
    private fun formatName(format: Int)=when(format) {
        Barcode.FORMAT_CODE_128->"CODE 128";Barcode.FORMAT_CODE_39->"CODE 39";Barcode.FORMAT_CODE_93->"CODE 93"
        Barcode.FORMAT_EAN_13->"EAN-13";Barcode.FORMAT_EAN_8->"EAN-8";Barcode.FORMAT_UPC_A->"UPC-A";Barcode.FORMAT_UPC_E->"UPC-E"
        Barcode.FORMAT_QR_CODE->"QR";Barcode.FORMAT_DATA_MATRIX->"DATA MATRIX";Barcode.FORMAT_PDF417->"PDF417"
        Barcode.FORMAT_ITF->"ITF";Barcode.FORMAT_CODABAR->"CODABAR";Barcode.FORMAT_AZTEC->"AZTEC";else->"KÓD"
    }
}
