package io.github.antonovichkorp.chemmod.core.bridge

import io.github.antonovichkorp.chemmod.core.Molecule

/** Reason a bridge refused a conversion (surfaced to the player via localized toast). */
enum class BridgeRejectionReason(val translationKey: String) {
    PURITY_TOO_LOW("message.chemmod.bridge.mekanism.purity_too_low"),
    MIXTURE_NOT_SUPPORTED("message.chemmod.bridge.mekanism.mixture_rejected"),
    INVALID_AMOUNT("message.chemmod.bridge.gt.invalid_moles"),
}

sealed interface MekanismConversionResult {
    data class Accepted(
        val molecule: Molecule,
        val canonicalKey: String,
        val moles: Double,
        val millibuckets: Double,
        val purity: Double,
    ) : MekanismConversionResult

    data class Rejected(
        val reason: BridgeRejectionReason,
        val detail: String,
        val actualPurity: Double? = null,
    ) : MekanismConversionResult {
        val toastKey: String get() = reason.translationKey
    }
}

/**
 * 5.4 (E1) Mekanism bidirectional molar bridge model.
 *
 * Pure core logic with zero Mekanism runtime dependency so ChemMod builds and runs completely
 * standalone. Enforces the >= 99.9% purity gate and rejects multi-component mixtures with a
 * localized toast key rather than silently discarding impurities.
 */
object MekanismBridgeModel {
    /** Minimum molar purity (99.9%) required to convert between ChemMod and Mekanism. */
    const val MIN_PURITY = 0.999
    /** Standard molar-to-millibucket factor (1 mol = 1000 mB). */
    const val MILLIBUCKETS_PER_MOLE = 1000.0

    @JvmStatic
    fun toMekanism(molecule: Molecule, moles: Double, purity: Double): MekanismConversionResult {
        if (!moles.isFinite() || moles <= 0.0) {
            return MekanismConversionResult.Rejected(
                BridgeRejectionReason.INVALID_AMOUNT,
                "moles must be positive and finite",
            )
        }
        if (!purity.isFinite() || purity < MIN_PURITY) {
            return MekanismConversionResult.Rejected(
                BridgeRejectionReason.PURITY_TOO_LOW,
                "purity ${purity * 100.0}% is below required 99.9%",
                actualPurity = purity,
            )
        }
        val clampedPurity = purity.coerceAtMost(1.0)
        return MekanismConversionResult.Accepted(
            molecule = molecule,
            canonicalKey = molecule.canonicalKey(),
            moles = moles,
            millibuckets = moles * MILLIBUCKETS_PER_MOLE,
            purity = clampedPurity,
        )
    }

    /**
     * Evaluate a multi-component mixture: Mekanism chemicals represent single pure species, so
     * any mixture with > 1 non-zero species is rejected with a localized toast rather than
     * silently dropping components.
     */
    @JvmStatic
    fun mixtureToMekanism(components: Map<Molecule, Double>): MekanismConversionResult {
        val active = components.filterValues { it.isFinite() && it > 1e-12 }
        if (active.isEmpty()) {
            return MekanismConversionResult.Rejected(
                BridgeRejectionReason.INVALID_AMOUNT,
                "empty mixture cannot be converted",
            )
        }
        if (active.size > 1) {
            return MekanismConversionResult.Rejected(
                BridgeRejectionReason.MIXTURE_NOT_SUPPORTED,
                "mixture with ${active.size} components cannot convert to a single Mekanism chemical",
            )
        }
        val (onlyMolecule, moles) = active.entries.single()
        return toMekanism(onlyMolecule, moles, purity = 1.0)
    }

    @JvmStatic
    fun fromMekanism(molecule: Molecule, millibuckets: Double): MekanismConversionResult {
        if (!millibuckets.isFinite() || millibuckets <= 0.0) {
            return MekanismConversionResult.Rejected(
                BridgeRejectionReason.INVALID_AMOUNT,
                "millibuckets must be positive and finite",
            )
        }
        val moles = millibuckets / MILLIBUCKETS_PER_MOLE
        return MekanismConversionResult.Accepted(
            molecule = molecule,
            canonicalKey = molecule.canonicalKey(),
            moles = moles,
            millibuckets = millibuckets,
            purity = 1.0,
        )
    }
}
