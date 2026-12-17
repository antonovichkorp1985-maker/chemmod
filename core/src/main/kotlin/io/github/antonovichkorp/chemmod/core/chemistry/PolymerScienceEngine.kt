package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

enum class PolymerClass {
    THERMOPLASTIC,
    ELASTOMER,
    THERMOSET,
    FLUOROPOLYMER,
    ARAMID_HIGH_STRENGTH,
}

data class PolymerProperties(
    val monomerFormula: String,
    val polymerClass: PolymerClass,
    val degreeOfPolymerizationN: Int,
    val molarMassGPerMol: Double,
    val glassTransitionTempK: Double,
    val degradationTempK: Double,
    val tensileStrengthMpa: Double,
    val chemicalResistanceScore: Double, // 0..1 (PTFE ~ 0.99)
    val crosslinkDensity: Double,        // 0 = linear thermoplastic, >0 = vulcanized/thermoset
)

/**
 * First-principles Macromolecular / Polymer Science (VMS) engine (ZERO substance tables).
 *
 * Computes polymer properties strictly from the monomer [Molecule] graph, degree of polymerization n,
 * and crosslinking density (e.g. sulfur vulcanization of rubber):
 *  - Flory-Fox glass transition T_g(M_n) = T_g_inf - K / M_n;
 *  - Chain stiffness from aromatic rings (Kevlar/polystyrene), C-F dipoles (PTFE), H-bonding (Nylon/aramids);
 *  - Vulcanization / crosslinking converts soft elastomers into tough rubber or rigid thermosets.
 */
object PolymerScienceEngine {

    @JvmStatic
    @JvmOverloads
    fun synthesizePolymer(
        monomer: Molecule,
        degreeOfPolymerizationN: Int = 1000,
        crosslinkDensity: Double = 0.0,
    ): PolymerProperties {
        val n = degreeOfPolymerizationN.coerceAtLeast(10)
        val xLink = crosslinkDensity.coerceIn(0.0, 1.0)
        val g = monomer.graph
        val atoms = g.atoms
        val symbols = atoms.map { it.element.symbol }.toSet()

        val cCount = atoms.count { it.element.symbol == "C" }.coerceAtLeast(1)
        val fCount = atoms.count { it.element.symbol == "F" }
        val clCount = atoms.count { it.element.symbol == "Cl" }
        val nCount = atoms.count { it.element.symbol == "N" }
        val oCount = atoms.count { it.element.symbol == "O" }
        val hasDoubleBond = g.bonds.any { it.order == BondOrder.DOUBLE }
        val hasRing = g.bonds.size >= atoms.size // Euler criterion for >= 1 cycle

        val isFluoropolymer = fCount >= 2 && fCount >= cCount
        val isAramid = hasRing && nCount >= 1 && oCount >= 1

        val pClass = when {
            isFluoropolymer -> PolymerClass.FLUOROPOLYMER
            isAramid -> PolymerClass.ARAMID_HIGH_STRENGTH
            xLink >= 0.35 -> PolymerClass.THERMOSET
            xLink > 0.02 || (cCount >= 4 && hasDoubleBond && !hasRing && fCount == 0 && clCount == 0) -> PolymerClass.ELASTOMER
            else -> PolymerClass.THERMOPLASTIC
        }

        // Flory-Fox T_g_inf derived from chain rigidity (rings, polar groups, H-bonds, crosslinks)
        var tgInf = 190.0 // Flexible polyethylene baseline (~190 K)
        if (hasRing) tgInf += 160.0
        if (nCount > 0 && oCount > 0) tgInf += 130.0 // Amide H-bonding (Nylon / Kevlar)
        if (clCount > 0) tgInf += 150.0              // Polar C-Cl (PVC ~355 K)
        if (isFluoropolymer) tgInf += 120.0          // Stiff C-F helical backbone (PTFE)
        tgInf += xLink * 180.0                       // Crosslinking restricts segmental motion

        val repeatMass = monomer.molarMass().coerceAtLeast(14.0)
        val mn = repeatMass * n
        val tg = (tgInf - 1.2e5 / max(2000.0, mn)).coerceIn(150.0, 750.0)

        // Thermal degradation T_deg: C-F (485 kJ/mol) and aromatic amides resist heat far better than C-C/C-Cl
        val tDeg = when {
            isFluoropolymer -> 600.0 + 30.0 * min(1.0, fCount.toDouble() / (2.0 * cCount))
            isAramid -> 720.0
            clCount > 0 -> 450.0 // PVC dehydrochlorinates early
            else -> 540.0 + xLink * 90.0
        }

        // Tensile strength scales with ln(n), H-bonding/aromaticity, and optimal vulcanization
        val chainFactor = (ln(n.toDouble()) / ln(1000.0)).coerceIn(0.3, 2.0)
        val baseUts = when (pClass) {
            PolymerClass.ARAMID_HIGH_STRENGTH -> 2800.0 // Kevlar-class
            PolymerClass.THERMOSET -> 85.0
            PolymerClass.FLUOROPOLYMER -> 32.0
            PolymerClass.ELASTOMER -> 15.0 + 35.0 * min(1.0, xLink * 5.0) // Vulcanization peaks strength
            PolymerClass.THERMOPLASTIC -> 30.0 + (if (hasRing) 25.0 else 0.0) + (if (nCount > 0) 40.0 else 0.0)
        }

        val chemRes = when {
            isFluoropolymer -> 0.99
            symbols == setOf("C", "H") || symbols == setOf("C") -> 0.85
            isAramid -> 0.82
            else -> 0.65
        }

        return PolymerProperties(
            monomerFormula = monomer.formula(),
            polymerClass = pClass,
            degreeOfPolymerizationN = n,
            molarMassGPerMol = mn,
            glassTransitionTempK = tg,
            degradationTempK = tDeg,
            tensileStrengthMpa = baseUts * chainFactor,
            chemicalResistanceScore = chemRes,
            crosslinkDensity = xLink,
        )
    }
}
