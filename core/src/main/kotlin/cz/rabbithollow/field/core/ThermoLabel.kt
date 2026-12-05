package cz.rabbithollow.field.core

import kotlin.math.sqrt

/** Matches the visible color of a physical indicator; it is not a thermal sensor. */
object ThermoLabel {
    @ConsistentCopyVisibility
    data class Sample internal constructor(val r: Double, val g: Double, val b: Double) {
        internal fun distance(other: Sample): Double =
            sqrt((r - other.r) * (r - other.r) + (g - other.g) * (g - other.g) + (b - other.b) * (b - other.b))
    }
    data class Reference(val nominalC: Double, val sample: Sample)
    enum class Problem { NEED_REFERENCES, BAD_REFERENCES, NO_MATCH, AMBIGUOUS }
    sealed interface Result {
        data class Match(val nominalC: Double) : Result
        data class Unreadable(val problem: Problem) : Result
    }

    /** Reject dim, clipped/white or visibly mixed patches instead of guessing. */
    fun sample(pixels: IntArray): Sample? {
        if (pixels.size < 9) return null
        val colors = buildList {
            for (rgb in pixels) {
                if ((rgb ushr 24) != 255) continue
                val r = (rgb ushr 16) and 255
                val g = (rgb ushr 8) and 255
                val b = rgb and 255
                val high = maxOf(r, g, b)
                if (high < 38 || high >= 250 || high - minOf(r, g, b) < 23) continue
                val sum = (r + g + b).toDouble()
                add(Sample(r / sum, g / sum, b / sum))
            }
        }
        val minimum = pixels.size * 0.85
        if (colors.size < minimum) return null
        fun median(channel: (Sample) -> Double) = colors.map(channel).sorted()[colors.size / 2]
        val center = Sample(median { it.r }, median { it.g }, median { it.b })
        return center.takeIf { colors.count { it.distance(center) <= 0.045 } >= minimum }
    }

    fun read(sample: Sample, references: List<Reference>): Result {
        if (references.size < 2) return Result.Unreadable(Problem.NEED_REFERENCES)
        if (!validReferences(references)) return Result.Unreadable(Problem.BAD_REFERENCES)
        val ranked = references.map { it to sample.distance(it.sample) }.sortedBy { it.second }
        if (ranked[0].second > 0.075) return Result.Unreadable(Problem.NO_MATCH)
        if (ranked[1].second - ranked[0].second < 0.03) return Result.Unreadable(Problem.AMBIGUOUS)
        return Result.Match(ranked[0].first.nominalC)
    }

    fun validReferences(references: List<Reference>): Boolean =
        references.size <= 8 && references.all { it.nominalC.isFinite() } &&
            references.indices.all { i ->
                (0 until i).all { j ->
                    references[i].nominalC != references[j].nominalC &&
                        references[i].sample.distance(references[j].sample) >= 0.085
                }
            }
}
