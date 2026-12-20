package io.github.antonovichkorp.chemmod.core.physics

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import kotlin.math.exp

data class PhotochemicalReactionOutcome(
    val proceeds: Boolean,
    val reactionClass: String,
    val equation: String,
    val requiredUvIntensity: Double,
    val reason: String,
)

data class PhosphorChargeState(
    /** Stored excited-state energy fraction in [0.0, 1.0]. */
    val storedEnergyFraction: Double,
    /** Current visible afterglow brightness in [0.0, 1.0] (brightest in dark after light exposure). */
    val afterglowBrightness: Double,
    val isCharging: Boolean,
)

/**
 * First-principles Photochemistry (sunlight/UV radical initiation) & Phosphor light-storage engine
 * (ZERO substance tables).
 *
 *  - Free-radical photo-halogenation (`R-H + X2 --(hν)--> R-X + HX`, e.g. `CH4 + Cl2 -> CH3Cl + HCl`):
 *    requires UV photons (`uvIntensity >= 0.35`, e.g. direct sunlight) to homolytically cleave Cl-Cl/Br-Br;
 *    does NOT proceed in darkness!
 *  - Phosphor energy storage: phosphorescent materials (ZnS/CdS, Eu/Tb/Dy lanthanides) charge up
 *    under light (`charge -> 1.0`) and slowly emit stored photons in the dark (`exp(-dt / tau)`).
 */
object PhotochemistryAndPhosphorEngine {

    /**
     * Evaluates whether [reactants] undergo a UV-driven photochemical reaction at [uvIntensity] in [0, 1].
     */
    @JvmStatic
    fun evaluatePhotochemicalReaction(
        reactants: List<Molecule>,
        uvIntensity: Double,
    ): PhotochemicalReactionOutcome? {
        val halogen = reactants.firstOrNull { m ->
            val atoms = m.graph.atoms
            atoms.size == 2 && atoms[0].element.symbol == atoms[1].element.symbol &&
                atoms[0].element.symbol in setOf("Cl", "Br")
        }
        val alkane = reactants.firstOrNull { m ->
            val g = m.graph
            val symbols = g.atoms.map { it.element.symbol }.toSet()
            symbols.contains("C") && (symbols - setOf("C", "H")).isEmpty() &&
                g.bonds.none { it.order != BondOrder.SINGLE }
        }
        if (halogen != null && alkane != null) {
            val xSym = halogen.graph.atoms[0].element.symbol
            val reqUv = if (xSym == "Cl") 0.35 else 0.50
            val proceeds = uvIntensity >= reqUv
            return PhotochemicalReactionOutcome(
                proceeds = proceeds,
                reactionClass = "photochemical_radical_halogenation",
                equation = "${alkane.formula()} + ${xSym}2 --(hν)--> R-$xSym + H$xSym",
                requiredUvIntensity = reqUv,
                reason = if (proceeds) {
                    "UV light (%.0f%%) cleaves $xSym-$xSym homolytically into radicals, driving chain halogenation".format(uvIntensity * 100.0)
                } else {
                    "Too dark (UV %.0f%% < %.0f%%): requires sunlight/UV to initiate $xSym-$xSym homolysis".format(uvIntensity * 100.0, reqUv * 100.0)
                },
            )
        }
        return null
    }

    /**
     * Advances a phosphor's stored light energy over [dtSeconds] given ambient [lightIntensity] in [0, 1].
     * Charges quickly under bright sunlight/light; decays slowly with time constant [decayTauSeconds] in darkness.
     */
    @JvmStatic
    @JvmOverloads
    fun stepPhosphorCharge(
        currentCharge: Double,
        lightIntensity: Double,
        dtSeconds: Double,
        decayTauSeconds: Double = 90.0,
    ): PhosphorChargeState {
        val c0 = currentCharge.coerceIn(0.0, 1.0)
        val light = lightIntensity.coerceIn(0.0, 1.0)
        val dt = dtSeconds.coerceAtLeast(0.0)
        val isCharging = light >= 0.45
        val c1 = if (isCharging) {
            // Asymptotic charging under light (time constant ~12 s in full sun)
            1.0 - (1.0 - c0) * exp(-dt * light / 12.0)
        } else {
            // Exponential phosphorescent afterglow decay in darkness
            c0 * exp(-dt / decayTauSeconds.coerceAtLeast(1.0))
        }.coerceIn(0.0, 1.0)
        // Afterglow is most visible in darkness (or proportional to stored charge)
        val brightness = if (isCharging) c1 * 0.4 else c1
        return PhosphorChargeState(
            storedEnergyFraction = c1,
            afterglowBrightness = brightness,
            isCharging = isCharging,
        )
    }
}
