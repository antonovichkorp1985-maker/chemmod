package io.github.antonovichkorp.chemmod.core.electrical

import kotlin.math.acosh
import kotlin.math.cosh
import kotlin.math.sqrt
import kotlin.math.abs

/**
 * Physics model for electrical cables using catenary curve: y = a * cosh(x / a).
 *
 * Bare wire: 1 px conductor radius, no insulation.
 * Insulated wire: 3x3 px insulation cross-section around 1 px conductor.
 * Stretch limit and breakage mechanics based on material yield strength.
 * No redstone: pure mechanical/electrodynamic behavior.
 */
object CablePhysics {

    /** Conductor radius for bare wire (metres). 1 px at 16 px/m = 0.0625 m per px. */
    const val BARE_CONDUCTOR_RADIUS_M = 1.0 / 16.0

    /** Insulation outer radius for insulated wire (metres). 3 px = 3/16 m. */
    const val INSULATED_OUTER_RADIUS_M = 3.0 / 16.0

    /** Conductor radius inside insulation (metres). */
    const val INSULATED_CONDUCTOR_RADIUS_M = 1.0 / 16.0

    /** Copper density (kg/m^3). */
    const val COPPER_DENSITY_KG_M3 = 8960.0

    /** Copper yield strength (Pa) — conservative annealed copper. */
    const val COPPER_YIELD_STRENGTH_PA = 70e6

    /** Copper ultimate tensile strength (Pa). */
    const val COPPER_ULTIMATE_STRENGTH_PA = 220e6

    /** Young's modulus for copper (Pa). */
    const val COPPER_YOUNG_MODULUS_PA = 110e9

    /** Safety factor for working load limit. */
    const val SAFETY_FACTOR = 3.0

    /** Maximum allowable stretch ratio (length / span) before permanent deformation. */
    const val MAX_STRETCH_RATIO = 1.05

    /** Maximum stretch ratio before breakage. */
    const val BREAK_STRETCH_RATIO = 1.25

    /**
     * Catenary parameter 'a' from horizontal tension H and weight per unit length w.
     * a = H / w
     */
    fun catenaryParameter(horizontalTensionN: Double, weightPerMetreN: Double): Double {
        require(weightPerMetreN > 0.0) { "Weight per metre must be positive" }
        return horizontalTensionN / weightPerMetreN
    }

    /**
     * Sag at mid-span for a catenary with span L and parameter a.
     * y = a * (cosh(L / (2a)) - 1)
     */
    fun midSpanSag(spanMetres: Double, a: Double): Double {
        require(spanMetres > 0.0 && a > 0.0) { "Span and parameter a must be positive" }
        val ratio = spanMetres / (2.0 * a)
        return a * (cosh(ratio) - 1.0)
    }

    /**
     * Cable length for a catenary with span L and parameter a.
     * length = 2 * a * sinh(L / (2a))
     */
    fun catenaryLength(spanMetres: Double, a: Double): Double {
        require(spanMetres > 0.0 && a > 0.0) { "Span and parameter a must be positive" }
        val ratio = spanMetres / (2.0 * a)
        return 2.0 * a * kotlin.math.sinh(ratio)
    }

    /**
     * Horizontal tension required for a given sag and span.
     * Solves for H from sag = a * (cosh(L/(2a)) - 1) where a = H/w
     */
    fun horizontalTensionFromSag(spanMetres: Double, sagMetres: Double, weightPerMetreN: Double): Double {
        require(spanMetres > 0.0 && sagMetres >= 0.0 && weightPerMetreN > 0.0) { "Invalid parameters" }
        if (sagMetres == 0.0) return Double.MAX_VALUE

        // Binary search for parameter a
        var low = 0.001
        var high = spanMetres * 100.0
        for (i in 0 until 50) {
            val mid = (low + high) / 2.0
            val calcSag = mid * (cosh(spanMetres / (2.0 * mid)) - 1.0)
            if (calcSag > sagMetres) {
                // sag too large -> need larger parameter a (sag decreases as a increases)
                low = mid
            } else {
                // sag too small -> need smaller parameter a
                high = mid
            }
        }
        val a = (low + high) / 2.0
        return a * weightPerMetreN
    }

    /**
     * Weight per metre of bare copper wire (N/m).
     */
    fun bareWireWeightPerMetre(): Double {
        val area = Math.PI * BARE_CONDUCTOR_RADIUS_M * BARE_CONDUCTOR_RADIUS_M
        val massPerMetre = area * COPPER_DENSITY_KG_M3
        return massPerMetre * 9.81
    }

    /**
     * Weight per metre of insulated copper wire (N/m).
     * Includes conductor + insulation (PVC density ~1400 kg/m^3).
     */
    fun insulatedWireWeightPerMetre(): Double {
        val conductorArea = Math.PI * INSULATED_CONDUCTOR_RADIUS_M * INSULATED_CONDUCTOR_RADIUS_M
        val insulationArea = Math.PI * (INSULATED_OUTER_RADIUS_M * INSULATED_OUTER_RADIUS_M - INSULATED_CONDUCTOR_RADIUS_M * INSULATED_CONDUCTOR_RADIUS_M)
        val conductorMass = conductorArea * COPPER_DENSITY_KG_M3
        val insulationMass = insulationArea * 1400.0 // PVC density
        return (conductorMass + insulationMass) * 9.81
    }

    /**
     * Cross-sectional area of conductor (m^2).
     */
    fun conductorArea(bare: Boolean): Double {
        val r = if (bare) BARE_CONDUCTOR_RADIUS_M else INSULATED_CONDUCTOR_RADIUS_M
        return Math.PI * r * r
    }

    /**
     * DC resistance per metre at 20°C (ohm/m).
     * Copper resistivity = 1.68e-8 ohm*m.
     */
    fun resistancePerMetre(bare: Boolean): Double {
        val rho = 1.68e-8
        return rho / conductorArea(bare)
    }

    /**
     * Working load limit (WLL) in Newtons for the conductor.
     * WLL = yield_strength * area / safety_factor
     */
    fun workingLoadLimit(bare: Boolean): Double {
        val area = conductorArea(bare)
        return COPPER_YIELD_STRENGTH_PA * area / SAFETY_FACTOR
    }

    /**
     * Breaking load in Newtons for the conductor.
     */
    fun breakingLoad(bare: Boolean): Double {
        val area = conductorArea(bare)
        return COPPER_ULTIMATE_STRENGTH_PA * area
    }

    /**
     * Check if cable is overloaded (tension exceeds WLL).
     */
    fun isOverloaded(horizontalTensionN: Double, bare: Boolean): Boolean {
        return horizontalTensionN > workingLoadLimit(bare)
    }

    /**
     * Check if cable will break (tension exceeds ultimate strength).
     */
    fun willBreak(horizontalTensionN: Double, bare: Boolean): Boolean {
        return horizontalTensionN > breakingLoad(bare)
    }

    /**
     * Calculate stretch ratio from tension.
     * strain = stress / Young's_modulus = (H / A) / E
     * stretch_ratio = 1 + strain
     */
    fun stretchRatio(horizontalTensionN: Double, bare: Boolean): Double {
        val area = conductorArea(bare)
        val stress = horizontalTensionN / area
        val strain = stress / COPPER_YOUNG_MODULUS_PA
        return 1.0 + strain
    }

    /**
     * Check if cable has permanent deformation (stretch > MAX_STRETCH_RATIO).
     */
    fun hasPermanentDeformation(horizontalTensionN: Double, bare: Boolean): Boolean {
        return stretchRatio(horizontalTensionN, bare) > MAX_STRETCH_RATIO
    }

    /**
     * Calculate maximum span for given sag limit and tension.
     * Returns span in metres, or null if impossible.
     */
    fun maxSpanForSag(maxSagMetres: Double, horizontalTensionN: Double, bare: Boolean): Double? {
        val weightPerMetre = if (bare) bareWireWeightPerMetre() else insulatedWireWeightPerMetre()
        if (horizontalTensionN <= 0.0) return null

        val a = catenaryParameter(horizontalTensionN, weightPerMetre)
        // Solve maxSag = a * (cosh(L/(2a)) - 1) for L
        // cosh(L/(2a)) = maxSag/a + 1
        // L/(2a) = acosh(maxSag/a + 1)
        // L = 2a * acosh(maxSag/a + 1)
        val ratio = maxSagMetres / a + 1.0
        if (ratio < 1.0) return null
        return 2.0 * a * acosh(ratio)
    }

    /**
     * Result of cable segment physics simulation.
     */
    data class CableSegmentResult(
        val spanMetres: Double,
        val horizontalTensionN: Double,
        val sagMetres: Double,
        val lengthMetres: Double,
        val stretchRatio: Double,
        val overloaded: Boolean,
        val willBreak: Boolean,
        val permanentlyDeformed: Boolean,
    )

    /**
     * Simulate a cable segment between two terminals.
     *
     * @param spanMetres horizontal distance between terminals
     * @param verticalOffsetMetres height difference between terminals (positive = second terminal higher)
     * @param bare true for bare wire, false for insulated
     * @param targetSagMetres desired sag (if 0, uses natural sag under self-weight)
     */
    fun simulateSegment(
        spanMetres: Double,
        verticalOffsetMetres: Double,
        bare: Boolean,
        targetSagMetres: Double = 0.0,
    ): CableSegmentResult {
        require(spanMetres > 0.0) { "Span must be positive" }

        val weightPerMetre = if (bare) bareWireWeightPerMetre() else insulatedWireWeightPerMetre()

        var horizontalTensionN: Double
        if (targetSagMetres > 0.0) {
            horizontalTensionN = horizontalTensionFromSag(spanMetres, targetSagMetres, weightPerMetre)
        } else {
            // Natural catenary under self-weight: assume 5% sag as starting point
            val initialSag = spanMetres * 0.05
            horizontalTensionN = horizontalTensionFromSag(spanMetres, initialSag, weightPerMetre)
        }

        val a = catenaryParameter(horizontalTensionN, weightPerMetre)
        val sagMetres = midSpanSag(spanMetres, a)
        val lengthMetres = catenaryLength(spanMetres, a)
        val stretchRatio = stretchRatio(horizontalTensionN, bare)
        val overloaded = isOverloaded(horizontalTensionN, bare)
        val willBreak = willBreak(horizontalTensionN, bare)
        val permanentlyDeformed = hasPermanentDeformation(horizontalTensionN, bare)

        return CableSegmentResult(
            spanMetres = spanMetres,
            horizontalTensionN = horizontalTensionN,
            sagMetres = sagMetres,
            lengthMetres = lengthMetres,
            stretchRatio = stretchRatio,
            overloaded = overloaded,
            willBreak = willBreak,
            permanentlyDeformed = permanentlyDeformed,
        )
    }

    /**
     * Voltage drop along cable segment (V) for given current (A).
     */
    fun voltageDrop(currentAmps: Double, spanMetres: Double, bare: Boolean): Double {
        val rPerMetre = resistancePerMetre(bare)
        // Use actual cable length (catenary) for resistance calculation
        val result = simulateSegment(spanMetres, 0.0, bare)
        return currentAmps * rPerMetre * result.lengthMetres
    }

    /**
     * Power loss in cable segment (W) for given current (A).
     */
    fun powerLoss(currentAmps: Double, spanMetres: Double, bare: Boolean): Double {
        val rPerMetre = resistancePerMetre(bare)
        val result = simulateSegment(spanMetres, 0.0, bare)
        return currentAmps * currentAmps * rPerMetre * result.lengthMetres
    }
}