package cz.rabbithollow.field.core

import org.junit.Assert.*
import org.junit.Test

class ThermoLabelTest {
    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
    private fun flat(r: Int, g: Int, b: Int) = IntArray(49) { rgb(r, g, b) }
    private fun color(r: Int, g: Int, b: Int) = requireNotNull(ThermoLabel.sample(flat(r, g, b)))
    private val first = ThermoLabel.Reference(32.0, color(160, 80, 80))
    private val second = ThermoLabel.Reference(40.0, color(134, 106, 80))

    @Test fun recognizesCalibratedReferenceUnderSlightlyDifferentBrightness() {
        assertEquals(ThermoLabel.Result.Match(32.0), ThermoLabel.read(color(128, 64, 64), listOf(first, second)))
    }

    @Test fun refusesUncalibratedAndOutOfPaletteColors() {
        assertEquals(ThermoLabel.Result.Unreadable(ThermoLabel.Problem.NEED_REFERENCES),
            ThermoLabel.read(first.sample, listOf(first)))
        assertEquals(ThermoLabel.Result.Unreadable(ThermoLabel.Problem.NO_MATCH),
            ThermoLabel.read(color(70, 70, 160), listOf(first, second)))
    }

    @Test fun refusesAmbiguousMidpointAndInvalidCalibration() {
        assertEquals(ThermoLabel.Result.Unreadable(ThermoLabel.Problem.AMBIGUOUS),
            ThermoLabel.read(color(147, 93, 80), listOf(first, second)))
        assertFalse(ThermoLabel.validReferences(listOf(first, first.copy(nominalC = 33.0))))
        assertFalse(ThermoLabel.validReferences(listOf(first, second.copy(nominalC = 32.0))))
        assertFalse(ThermoLabel.validReferences(listOf(first.copy(nominalC = Double.NaN))))
    }

    @Test fun rejectsBadLightingAndPatchEdgesButToleratesAMinorityOfOutliers() {
        assertNull(ThermoLabel.sample(flat(250, 250, 250)))
        assertNull(ThermoLabel.sample(flat(25, 12, 12)))
        assertNull(ThermoLabel.sample(flat(88, 85, 84)))
        assertNull(ThermoLabel.sample(IntArray(49) { if (it % 2 == 0) rgb(160, 80, 80) else rgb(80, 160, 80) }))
        val mostlyRed = flat(160, 80, 80).apply { repeat(6) { this[it] = rgb(80, 160, 80) } }
        assertEquals(first.sample, ThermoLabel.sample(mostlyRed))
    }
}
