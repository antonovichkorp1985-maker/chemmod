package io.github.antonovichkorp.chemmod.core.bridge

import io.github.antonovichkorp.chemmod.core.Molecule

/** Exact molar transfer packet between GregTech (GTCEu) and ChemMod (plan 5.5 / E3). */
data class MolarBridgePacket(
    val molecule: Molecule,
    val canonicalKey: String,
    val moles: Double,
    val gtMillibuckets: Double,
)

/**
 * 5.5 (E3) GregTech bidirectional molar bridge model.
 *
 * Guarantees exact 1:1 molar identity in both directions: 1 mol of any valid molecular graph
 * (such as NH3) entering from GT equals 1 mol in ChemMod, and 1 mol leaving ChemMod equals
 * 1 mol (1000 mB) in GT. No substance table: identity is always [Molecule.canonicalKey].
 */
object GregTechBridgeModel {
    /** Standard GT molar fluid/gas equivalence: 1 mol = 1000 mB. */
    const val GT_MILLIBUCKETS_PER_MOLE = 1000.0

    @JvmStatic
    fun fromGregTechMoles(molecule: Molecule, gtMoles: Double): MolarBridgePacket {
        require(molecule.validate().isEmpty()) { "Molecule must be a valid molecular graph" }
        require(gtMoles.isFinite() && gtMoles > 0.0) { "GT molar flow must be positive and finite" }
        return MolarBridgePacket(
            molecule = molecule,
            canonicalKey = molecule.canonicalKey(),
            moles = gtMoles,
            gtMillibuckets = gtMoles * GT_MILLIBUCKETS_PER_MOLE,
        )
    }

    @JvmStatic
    fun fromGregTechMillibuckets(molecule: Molecule, gtMillibuckets: Double): MolarBridgePacket {
        require(gtMillibuckets.isFinite() && gtMillibuckets > 0.0) { "GT millibuckets must be positive and finite" }
        return fromGregTechMoles(molecule, gtMillibuckets / GT_MILLIBUCKETS_PER_MOLE)
    }

    @JvmStatic
    fun toGregTech(molecule: Molecule, chemModMoles: Double): MolarBridgePacket {
        require(molecule.validate().isEmpty()) { "Molecule must be a valid molecular graph" }
        require(chemModMoles.isFinite() && chemModMoles > 0.0) { "ChemMod molar flow must be positive and finite" }
        return MolarBridgePacket(
            molecule = molecule,
            canonicalKey = molecule.canonicalKey(),
            moles = chemModMoles,
            gtMillibuckets = chemModMoles * GT_MILLIBUCKETS_PER_MOLE,
        )
    }
}
