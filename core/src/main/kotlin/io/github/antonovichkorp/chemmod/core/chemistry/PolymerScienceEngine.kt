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

    data class VesselPolymerizationResult(
        val occurred: Boolean,
        val monomerFormula: String,
        val polymerMassGrams: Double,
        val remainingGasMoles: Double,
        val gasPressureDropFraction: Double,
        val polymerProperties: PolymerProperties?,
    )

    /**
     * Evaluates spontaneous free-radical addition polymerization of a pressurized unsaturated monomer
     * inside a sealed metal cylinder (the 1938 Roy Plunkett / Teflon effect: gas pressure drops to ~0
     * while total cylinder mass stays 100% conserved because the gas turned into solid polymer powder!).
     *
     * Derived strictly from molecular graph (C=C double bond + fluorination/strain activation + pressure).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateSpontaneousVesselPolymerization(
        monomer: Molecule,
        molesInVessel: Double,
        pressurePascals: Double,
        temperatureKelvin: Double = 298.15,
        ironWallCatalyst: Boolean = true,
    ): VesselPolymerizationResult {
        if (molesInVessel <= 0.0) {
            return VesselPolymerizationResult(false, monomer.formula(), 0.0, 0.0, 0.0, null)
        }
        val g = monomer.graph
        val hasAlkene = g.bonds.any { b ->
            b.order == BondOrder.DOUBLE &&
                g.atom(b.first).element.symbol == "C" &&
                g.atom(b.second).element.symbol == "C"
        }
        if (!hasAlkene) {
            return VesselPolymerizationResult(false, monomer.formula(), 0.0, molesInVessel, 0.0, null)
        }
        val fCount = g.atoms.count { it.element.symbol == "F" }
        // Tetrafluoroethylene & fluorinated alkenes have very low activation energy on Fe/oxide cylinder walls
        val thresholdPa = when {
            fCount >= 2 && ironWallCatalyst -> 150_000.0
            ironWallCatalyst -> 300_000.0
            else -> 600_000.0
        }
        if (pressurePascals < thresholdPa && temperatureKelvin < 340.0) {
            return VesselPolymerizationResult(false, monomer.formula(), 0.0, molesInVessel, 0.0, null)
        }
        val massGrams = molesInVessel * monomer.molarMass()
        val props = synthesizePolymer(monomer, degreeOfPolymerizationN = 5_000, crosslinkDensity = 0.0)
        return VesselPolymerizationResult(
            occurred = true,
            monomerFormula = monomer.formula(),
            polymerMassGrams = massGrams,
            remainingGasMoles = 0.0,
            gasPressureDropFraction = 1.0,
            polymerProperties = props,
        )
    }

    /**
     * Moisture-initiated anionic chain polymerization (e.g. cyanoacrylates / superglue) derived strictly
     * from [MoleculeGraph]: an alkene bearing >= 2 geminal electron-withdrawing groups (-C#N, -C(=O)O-, -NO2)
     * is electrophilic enough that trace surface OH- / H2O initiates rapid exothermic anionic curing;
     * high-surface-area cellulose (-OH fibers, e.g. cotton) causes runaway exothermic smoking/ignition!
     */
    data class AnionicMoistureCureResult(
        val supportsAnionicMoistureCure: Boolean,
        val curesInstantly: Boolean,
        val cureTimeSeconds: Double,
        val polymerizationExothermKjPerMol: Double,
        val celluloseThermalIgnitionRisk: Boolean,
    )

    @JvmStatic
    @JvmOverloads
    fun evaluateAnionicMoisturePolymerization(
        monomer: Molecule,
        surfaceRelativeHumidity: Double = 0.45,
        acidicStabilizerPresent: Boolean = false,
        highSurfaceAreaHydroxylSubstrate: Boolean = false,
    ): AnionicMoistureCureResult {
        val g = monomer.graph
        var hasDoublyEwgAlkene = false
        for (bond in g.bonds) {
            if (bond.order != BondOrder.DOUBLE) continue
            val a = g.atom(bond.first)
            val b = g.atom(bond.second)
            if (a.element.symbol != "C" || b.element.symbol != "C") continue
            for (cAtom in listOf(a, b)) {
                var ewgCount = 0
                for ((nb, ord) in g.neighbors(cAtom.id)) {
                    if (ord != BondOrder.SINGLE) continue
                    val sym = nb.element.symbol
                    if (sym == "C") {
                        val nbBonds = g.neighbors(nb.id)
                        val isCyano = nbBonds.any { it.first.element.symbol == "N" && it.second == BondOrder.TRIPLE }
                        val isCarbonyl = nbBonds.any { it.first.element.symbol == "O" && it.second == BondOrder.DOUBLE }
                        if (isCyano || isCarbonyl) ewgCount++
                    } else if (sym == "N" && g.neighbors(nb.id).count { it.first.element.symbol == "O" } >= 2) {
                        ewgCount++ // Nitro group -NO2
                    }
                }
                if (ewgCount >= 2) {
                    hasDoublyEwgAlkene = true
                    break
                }
            }
            if (hasDoublyEwgAlkene) break
        }

        if (!hasDoublyEwgAlkene) {
            return AnionicMoistureCureResult(false, false, Double.POSITIVE_INFINITY, 0.0, false)
        }
        val rh = surfaceRelativeHumidity.coerceIn(0.0, 1.0)
        // Acidic stabilizer (e.g. SO2 / sulfonic acid in sealed tube) quenches OH- nucleophiles -> stays liquid!
        if (acidicStabilizerPresent || (rh < 0.01 && !highSurfaceAreaHydroxylSubstrate)) {
            return AnionicMoistureCureResult(true, false, Double.POSITIVE_INFINITY, 85.0, false)
        }
        val speedBoost = if (highSurfaceAreaHydroxylSubstrate) 25.0 else 1.0
        val cureSec = (4.0 / (rh.coerceAtLeast(0.05) * speedBoost)).coerceIn(0.15, 120.0)
        return AnionicMoistureCureResult(
            supportsAnionicMoistureCure = true,
            curesInstantly = cureSec <= 15.0,
            cureTimeSeconds = cureSec,
            polymerizationExothermKjPerMol = 85.0,
            celluloseThermalIgnitionRisk = highSurfaceAreaHydroxylSubstrate,
        )
    }
}
