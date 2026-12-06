package cz.rabbithollow.field

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import cz.rabbithollow.field.core.Box
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

internal object PlateFormat {
    // Běžné sedmimístné české RZ. Záměrně bez odhadu nečitelných znaků.
    fun candidate(lines: List<String>): String? {
        val matches=lines.map {it.uppercase(Locale.ROOT).replace(Regex("[ -]"),"")}
            .filter {Regex("[0-9][A-Z][A-Z0-9][0-9]{4}").matches(it)}.distinct()
        return matches.singleOrNull()
    }
}
internal class PlateReader: AutoCloseable {
    private val reader=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    /** Samostatný výřez; zbytek snímku ani SPZ neopouštějí telefon. */
    fun read(source: Bitmap,box: Box,onResult: (Result<String?>)->Unit) {
        val left=floor(box.left*source.width).toInt().coerceIn(0,source.width-1)
        val top=floor(box.top*source.height).toInt().coerceIn(0,source.height-1)
        val right=ceil(box.right*source.width).toInt().coerceIn(left+1,source.width)
        val bottom=ceil(box.bottom*source.height).toInt().coerceIn(top+1,source.height)
        if(right-left<120 || bottom-top<60){onResult(Result.success(null));return}
        val crop=Bitmap.createBitmap(source,left,top,right-left,bottom-top)
        val owned=if(crop===source)source.copy(Bitmap.Config.ARGB_8888,false)else crop
        try {
            reader.process(InputImage.fromBitmap(owned,0))
                .addOnCompleteListener(java.util.concurrent.Executor { it.run() }) {task->
                    val result=runCatching {
                        if(!task.isSuccessful)throw task.exception ?: IllegalStateException("OCR nedokončeno")
                        PlateFormat.candidate(task.result.textBlocks.flatMap {block->block.lines.map {it.text}})
                    }
                    owned.recycle()
                    onResult(result)
                }
        } catch(e: Exception){owned.recycle();onResult(Result.failure(e))}
    }
    override fun close(){reader.close()}
}
