package cz.rabbithollow.field.core

import kotlin.math.*

data class SpatialReading(val rangeMetres: Double, val horizontalSpanMetres: Double?, val source: String)
data class OpticalReading(val brightness: Double, val contrast: Double, val motionPixels: Double?, val elapsed: Double?)

/** Pixel measurements, not calibrated light, material identity or physical vibration. */
object OpticalAnalysis {
    const val SIDE = 64
    fun analyze(current: IntArray, previous: IntArray?, dt: Double): OpticalReading {
        require(current.size == SIDE*SIDE && current.all { it in 0..255 })
        val mean = current.average()
        val contrast = sqrt(current.sumOf { (it-mean)*(it-mean) }/current.size)
        if(previous == null || previous.size != current.size || !dt.isFinite() || dt !in .03..1.0 || contrast < 8.0)
            return OpticalReading(mean,contrast,null,null)
        val oldMean = previous.average()
        val oldContrast = sqrt(previous.sumOf { (it-oldMean)*(it-oldMean) }/previous.size)
        if(oldContrast < 8.0 || abs(mean-oldMean)>35) return OpticalReading(mean,contrast,null,null)
        data class Candidate(val x: Int,val y: Int,val error: Double)
        val candidates = ArrayList<Candidate>(81)
        for(dy in -4..4) for(dx in -4..4) {
            var error=0.0
            for(y in 8 until SIDE-8 step 2) for(x in 8 until SIDE-8 step 2) {
                error += abs((current[y*SIDE+x]-mean)-(previous[(y+dy)*SIDE+x+dx]-oldMean))
            }
            candidates.add(Candidate(dx,dy,error/576))
        }
        val best=candidates.minBy { it.error }
        val alternative=candidates.filter {it!=best}.minOf {it.error}
        val reliable=abs(best.x)<4 && abs(best.y)<4 && best.error<12 && alternative-best.error>1.5
        return OpticalReading(mean,contrast,if(reliable)hypot(best.x.toDouble(),best.y.toDouble()) else null,if(reliable)dt else null)
    }
}
