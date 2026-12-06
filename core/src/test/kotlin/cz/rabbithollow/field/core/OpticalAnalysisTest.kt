package cz.rabbithollow.field.core

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class OpticalAnalysisTest {
    private val side=OpticalAnalysis.SIDE
    private val random=Random(42)
    private val sample=IntArray(side*side){random.nextInt(35,220)}
    private val shifted=IntArray(side*side){i->sample[(i/side)*side+(i%side+2).coerceAtMost(side-1)]}
    @Test fun firstFrameHasNoMotion(){assertNull(OpticalAnalysis.analyze(sample,null,.2).motionPixels)}
    @Test fun stationaryTexture(){assertEquals(0.0,OpticalAnalysis.analyze(sample,sample,.2).motionPixels!!,1e-9)}
    @Test fun twoPixelTranslation(){assertEquals(2.0,OpticalAnalysis.analyze(shifted,sample,.2).motionPixels!!,1e-9)}
    @Test fun rejectsFlatImage(){assertNull(OpticalAnalysis.analyze(IntArray(side*side){90},sample,.2).motionPixels)}
    @Test fun rejectsStaleFrames(){assertNull(OpticalAnalysis.analyze(shifted,sample,2.0).motionPixels)}
    @Test fun rejectsLightingChange(){assertNull(OpticalAnalysis.analyze(sample.map{(it+70).coerceAtMost(255)}.toIntArray(),sample,.2).motionPixels)}
}
