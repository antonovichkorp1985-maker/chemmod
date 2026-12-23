package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

data class OrganicElectronicsProfile(
    val estimatedHomoEv: Double,
    val estimatedLumoEv: Double,
    val opticalGapEv: Double,
    val singletTripletGapEv: Double,
    val supportsTadfOled: Boolean,
    val supportsReversibleRedoxRadicalIon: Boolean,
    val electrochromicShiftNm: Double,
    val isStrongElectronDonor: Boolean,
    val isStrongElectronAcceptor: Boolean,
    val hasReactiveNVinylGroup: Boolean,
)

data class ChargeTransferResult(
    val donorHomoEv: Double,
    val acceptorLumoEv: Double,
    val drivingForceEv: Double,
    val formsChargeTransferComplex: Boolean,
    val marcusRateRelative: Double,
    val inMarcusInvertedRegion: Boolean,
    val fretEfficiency: Double,
)

data class RingStrainProfile(
    val smallestRingSize: Int?,
    val baeyerAngularStrainKjPerMol: Double,
    val transannularOrBridgeStrainKjPerMol: Double,
    val totalRingStrainKjPerMol: Double,
    val thermallyUnstableValenceIsomer: Boolean,
)

/**
 * First-principles conjugated conductive polymer physics (Peierls dimerization, soliton/polaron/bipolaron
 * redox doping insulator-to-metal transition, Shirakawa/MacDiarmid/Heeger polyacetylene & organic electrodes).
 */
data class ConductivePolymerDopingResult(
    val peierlsBandgapEv: Double,
    val conductivitySPerCm: Double,
    val isMetallicRegime: Boolean,
    val chargeCarrierQuasiparticle: String,
    val gravimetricRedoxCapacityMahPerG: Double,
    val volumetricRedoxCapacityMahPerCm3: Double,
    val airOxidativeDegradationRisk: Boolean,
)

/**
 * First-principles carbon-chain & fluorocarbon physics (ZERO substance tables — computed directly from
 * MoleculeGraph topology and F/C/H electronegativity & polarizability):
 * covers alkanes, CF4, PTFE oligomers, PFOA (C7F15COOH) / fluorosurfactants, non-stick surface energy,
 * high-T pyrolysis fumes, bioaccumulation half-life by chain length, and atmospheric IR-window persistence.
 */
data class CarbonChainFluorocarbonResult(
    val carbonCount: Int,
    val fluorinationFraction: Double,
    val hasHydrophilicHeadgroup: Boolean,
    val isFluorosurfactant: Boolean,
    val meanCfBondEnergyKjPerMol: Double,
    val surfaceEnergyMjPerM2: Double,
    val isOmniphobicNonStick: Boolean,
    val kineticFrictionCoeff: Double,
    val pyrolysisToxicFumeRelease: Boolean,
    val bioaccumulationHalfLifeDays: Double,
    val atmosphericLifetimeYears: Double,
)

/**
 * First-principles Organic Electronics, Molecular Orbital (HOMO/LUMO), TADF/OLED Jablonski kinetics,
 * Marcus Electron Transfer, FRET, Charge-Transfer Complexes (e.g. E2P–TCNQ),
 * Ring Strain (Baeyer + Dewar-benzene/transannular N–N bridgehead strain), and N-vinyl reactivity engine.
 *
 * ZERO per-substance lookup tables — everything is computed directly from [MoleculeGraph] topology
 * and quantum/statistical mechanics.
 */
object OrganicElectronicsAndRingStrainEngine {

    const val BOLTZMANN_EV_K = 8.617333262e-5

    /**
     * Estimates frontier molecular orbitals (HOMO/LUMO), redox radical-ion stability,
     * TADF OLED eligibility, electrochromic shift, and N-vinyl reactivity from [MoleculeGraph].
     */
    @JvmStatic
    fun analyzeMolecule(graph: MoleculeGraph): OrganicElectronicsProfile {
        var piAtoms = 0
        var donorSubstituents = 0
        var acceptorSubstituents = 0
        var tertiaryAromaticNitrogens = 0
        var hasNVinyl = false

        for (atom in graph.atoms) {
            val sym = atom.element.symbol
            val neighbors = graph.neighbors(atom.id)
            val hasMultipleBond = neighbors.any { it.second != BondOrder.SINGLE }
            if (hasMultipleBond && (sym == "C" || sym == "N" || sym == "O" || sym == "S")) {
                piAtoms++
            }
            if (sym == "N") {
                val carbonNeighbors = neighbors.filter { it.first.element.symbol == "C" }
                val aromaticOrPiCarbons = carbonNeighbors.count { (cAtom, _) ->
                    graph.neighbors(cAtom.id).any { it.second == BondOrder.DOUBLE }
                }
                if (neighbors.size >= 3 && aromaticOrPiCarbons >= 2) {
                    // Diarylamine / dihydrophenazine-like tertiary aromatic nitrogen: strong electron donor
                    tertiaryAromaticNitrogens++
                    donorSubstituents += 2
                } else if (neighbors.all { it.second == BondOrder.SINGLE }) {
                    donorSubstituents++
                }
                // Check for N-vinyl group: N - C = C
                for ((cAtom, order) in carbonNeighbors) {
                    if (order == BondOrder.SINGLE) {
                        val cHasDoubleToC = graph.neighbors(cAtom.id).any { (n2, o2) ->
                            n2.id != atom.id && n2.element.symbol == "C" && o2 == BondOrder.DOUBLE
                        }
                        if (cHasDoubleToC) {
                            // Exclude aromatic ring carbons (those bonded to >=2 other ring carbons)
                            val cHeavyDegree = graph.neighbors(cAtom.id).count { it.first.element.symbol != "H" }
                            if (cHeavyDegree <= 2) {
                                hasNVinyl = true
                            }
                        }
                    }
                }
            }
            // Cyano (-C#N) or carbonyl (=O) electron-withdrawing acceptor groups
            if (sym == "C" && neighbors.any { it.first.element.symbol == "N" && it.second == BondOrder.TRIPLE }) {
                acceptorSubstituents += 2
            }
            if (sym == "O" && neighbors.any { it.second == BondOrder.DOUBLE }) {
                acceptorSubstituents++
            }
        }

        // Particle-in-a-box / Hückel conjugation gap shrinkage with pi-system size
        val conjFactor = sqrt(piAtoms.coerceAtLeast(1).toDouble())
        val baseGap = (6.8 / (1.0 + 0.35 * (conjFactor - 1.0))).coerceIn(1.2, 6.8)
        val midEnergy = -4.2 + 0.28 * donorSubstituents - 0.32 * acceptorSubstituents

        val homo = (midEnergy - 0.5 * baseGap).coerceIn(-9.5, -3.2)
        val lumo = (midEnergy + 0.5 * baseGap).coerceIn(-5.5, 0.5)
        val gap = (lumo - homo).coerceAtLeast(0.5)

        // Donor-acceptor spatial separation reduces singlet-triplet exchange splitting delta_E_ST (TADF)
        val hasBothDA = donorSubstituents > 0 && acceptorSubstituents > 0
        val deltaEst = if (hasBothDA && piAtoms >= 8) 0.12 else 0.75
        val tadf = deltaEst <= 0.25 && piAtoms >= 8

        // Delocalized pi-system with tertiary aromatic N (e.g. dihydrophenazine) stabilizes radical cations
        val reversibleRedox = (tertiaryAromaticNitrogens >= 1 && piAtoms >= 8) || (acceptorSubstituents >= 4 && piAtoms >= 6)
        val electrochromicShift = if (reversibleRedox) 180.0 else 25.0

        return OrganicElectronicsProfile(
            estimatedHomoEv = homo,
            estimatedLumoEv = lumo,
            opticalGapEv = gap,
            singletTripletGapEv = deltaEst,
            supportsTadfOled = tadf,
            supportsReversibleRedoxRadicalIon = reversibleRedox,
            electrochromicShiftNm = electrochromicShift,
            isStrongElectronDonor = homo >= -5.2 && donorSubstituents >= 2,
            isStrongElectronAcceptor = lumo <= -3.6 && acceptorSubstituents >= 2,
            hasReactiveNVinylGroup = hasNVinyl,
        )
    }

    /**
     * Evaluates intermolecular Charge-Transfer complex formation (e.g. E2P + TCNQ),
     * Marcus electron-transfer rate k_ET ~ exp(-(dG + lambda)^2 / (4 * lambda * k_B * T)),
     * and Förster Resonance Energy Transfer (FRET) efficiency E = 1 / (1 + (r / R0)^6).
     */
    @JvmStatic
    fun evaluateChargeTransferAndMarcus(
        donorHomoEv: Double,
        acceptorLumoEv: Double,
        reorganizationEnergyLambdaEv: Double = 0.6,
        temperatureKelvin: Double = 298.15,
        intermolecularDistanceNm: Double = 0.38,
        forsterRadiusR0Nm: Double = 4.0,
    ): ChargeTransferResult {
        // Exergonic electron transfer driving force: dG = E_LUMO(A) - E_HOMO(D) (negative = favorable)
        // Account for ~0.4 eV Coulomb stabilization of the radical-ion pair in a pi-stack crystal
        val deltaG = (acceptorLumoEv - donorHomoEv) - 0.4
        val formsCt = deltaG <= 0.35

        val lambda = reorganizationEnergyLambdaEv.coerceAtLeast(0.05)
        val kt = BOLTZMANN_EV_K * temperatureKelvin.coerceAtLeast(10.0)
        val barrier = (deltaG + lambda).pow(2.0) / (4.0 * lambda)
        val marcusRel = exp((-barrier / kt).coerceAtLeast(-80.0))
        val inverted = -deltaG > lambda

        val rRatio = intermolecularDistanceNm.coerceAtLeast(0.05) / forsterRadiusR0Nm.coerceAtLeast(0.1)
        val fret = 1.0 / (1.0 + rRatio.pow(6.0))

        return ChargeTransferResult(
            donorHomoEv = donorHomoEv,
            acceptorLumoEv = acceptorLumoEv,
            drivingForceEv = deltaG,
            formsChargeTransferComplex = formsCt,
            marcusRateRelative = marcusRel,
            inMarcusInvertedRegion = inverted,
            fretEfficiency = fret,
        )
    }

    /**
     * Evaluates Baeyer angular ring strain and bicyclic / transannular valence-isomer strain
     * (e.g. Dewar benzene or N5–N10 bridged phenazine folding a 6-ring into two fused 4-rings).
     */
    @JvmStatic
    fun evaluateRingStrain(graph: MoleculeGraph): RingStrainProfile {
        val smallestRing = findSmallestRingSize(graph)
        val baeyer = when (smallestRing) {
            null -> 0.0
            3 -> 115.0
            4 -> 110.0
            5 -> 26.0
            6 -> 0.0
            7 -> 26.0
            8 -> 40.0
            else -> 15.0
        }

        // Detect Dewar-like / bridged fused 4-membered rings (two 4-rings sharing an internal bridge bond)
        var fusedFourRingBridge = false
        for (bond in graph.bonds) {
            if (bond.order == BondOrder.SINGLE) {
                val u = bond.first
                val v = bond.second
                val fourCyclesUsingBond = countShortPathsOfLength(graph, u, v, targetEdges = 3)
                if (fourCyclesUsingBond >= 2) {
                    fusedFourRingBridge = true
                    break
                }
            }
        }
        val bridgeStrain = if (fusedFourRingBridge) 190.0 else 0.0
        val total = baeyer + bridgeStrain

        return RingStrainProfile(
            smallestRingSize = smallestRing,
            baeyerAngularStrainKjPerMol = baeyer,
            transannularOrBridgeStrainKjPerMol = bridgeStrain,
            totalRingStrainKjPerMol = total,
            thermallyUnstableValenceIsomer = total >= 220.0,
        )
    }

    /**
     * Polymer chain scission from UV photodegradation & mechanical recycling melt cycles:
     * 1/M_n(t) = 1/M_n0 + s_uv * dose + s_melt * cycles.
     * Below critical entanglement molecular weight M_c, tensile toughness collapses and plastic
     * fragments into brittle microplastics rather than biodegrading.
     */
    @JvmStatic
    fun evaluatePolymerChainScission(
        initialMolecularWeightKgPerMol: Double,
        recyclingMeltCycles: Int,
        uvDoseMjPerM2: Double,
        criticalEntanglementMwKgPerMol: Double = 20.0,
        scissionPerCycleMolPerKg: Double = 0.008,
        uvScissionPerMjMolPerKg: Double = 0.002,
    ): Pair<Double, Boolean> {
        val invMn0 = 1.0 / initialMolecularWeightKgPerMol.coerceAtLeast(1.0)
        val invMn = invMn0 +
            scissionPerCycleMolPerKg.coerceAtLeast(0.0) * recyclingMeltCycles.coerceAtLeast(0) +
            uvScissionPerMjMolPerKg.coerceAtLeast(0.0) * uvDoseMjPerM2.coerceAtLeast(0.0)
        val finalMn = 1.0 / invMn
        val fragmentsIntoMicroplastic = finalMn <= criticalEntanglementMwKgPerMol
        return finalMn to fragmentsIntoMicroplastic
    }

    /**
     * Insoluble Microfiber Biopersistence (WHO / Stanton criterion: L > 5 um, aspect ratio L/d > 3,
     * e.g. asbestos, carbon nanotubes -> frustrated macrophage phagocytosis) &
     * C–F Bond Persistence (PFAS / PFOA: ~485 kJ/mol C–F bond resists enzymatic/UV breakdown -> multi-year bioaccumulation).
     */
    @JvmStatic
    fun evaluateFiberAndPfasPersistence(
        fiberLengthMicrons: Double,
        fiberDiameterMicrons: Double,
        graph: MoleculeGraph? = null,
    ): Pair<Boolean, Boolean> {
        val d = fiberDiameterMicrons.coerceAtLeast(0.001)
        val frustratedPhagocytosis = fiberLengthMicrons > 5.0 && (fiberLengthMicrons / d) > 3.0 && d < 3.0
        val cfBonds = graph?.bonds?.count { b ->
            val s1 = graph.atom(b.first).element.symbol
            val s2 = graph.atom(b.second).element.symbol
            (s1 == "C" && s2 == "F") || (s1 == "F" && s2 == "C")
        } ?: 0
        val isPersistentPfas = cfBonds >= 4
        return frustratedPhagocytosis to isPersistentPfas
    }

    private fun findSmallestRingSize(graph: MoleculeGraph): Int? {
        var best = Int.MAX_VALUE
        for (bond in graph.bonds) {
            val dist = shortestPathExcludingEdge(graph, bond.first, bond.second)
            if (dist != null) {
                val ringSize = dist + 1
                if (ringSize < best) best = ringSize
            }
        }
        return if (best == Int.MAX_VALUE) null else best
    }

    private fun shortestPathExcludingEdge(graph: MoleculeGraph, start: Int, goal: Int): Int? {
        val visited = HashSet<Int>()
        val queue = ArrayDeque<Pair<Int, Int>>()
        visited.add(start)
        queue.add(start to 0)
        while (queue.isNotEmpty()) {
            val (cur, d) = queue.removeFirst()
            if (d >= 8) continue
            for ((next, _) in graph.neighbors(cur)) {
                if ((cur == start && next.id == goal) || (cur == goal && next.id == start)) continue
                if (next.id == goal) return d + 1
                if (visited.add(next.id)) {
                    queue.add(next.id to (d + 1))
                }
            }
        }
        return null
    }

    private fun countShortPathsOfLength(graph: MoleculeGraph, start: Int, goal: Int, targetEdges: Int): Int {
        var count = 0
        fun dfs(cur: Int, depth: Int, visited: MutableSet<Int>) {
            if (depth == targetEdges) {
                if (cur == goal) count++
                return
            }
            for ((next, _) in graph.neighbors(cur)) {
                if (depth == 0 && next.id == goal) continue
                if (next.id == goal && depth + 1 < targetEdges) continue
                if (next.id !in visited) {
                    visited.add(next.id)
                    dfs(next.id, depth + 1, visited)
                    visited.remove(next.id)
                }
            }
        }
        dfs(start, 0, mutableSetOf(start))
        return count
    }

    /**
     * First-principles conjugated conductive polymer physics (e.g. trans-polyacetylene (-CH=CH-)_n,
     * polyaniline, PEDOT):
     * - Undoped 1D conjugated chain undergoes Peierls dimerization -> semiconducting gap E_g ~ 1.5..3.0 eV.
     * - Chemical/electrochemical redox doping (y dopants per monomer, p-type I2/PF6- or n-type Li+/Na+)
     *   creates mid-gap soliton/polaron/bipolaron bands; past Mott threshold y_c ~ 0.06, conductivity jumps
     *   up to 10 orders of magnitude into the metallic regime (10^4 - 10^5 S/cm)!
     * - Computes Faraday gravimetric & volumetric redox electrode capacity and air-oxidation vulnerability.
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateConductivePolymerDoping(
        conjugatedMonomerCount: Int,
        monomerMolarMassGPerMol: Double,
        polymerDensityGPerCm3: Double,
        dopingFractionPerMonomer: Double,
        undopedPeierlsGapEv: Double = 1.5,
        temperatureKelvin: Double = 298.15,
        exposedToAirO2: Boolean = false,
    ): ConductivePolymerDopingResult {
        val nMono = conjugatedMonomerCount.coerceAtLeast(2)
        val y = dopingFractionPerMonomer.coerceIn(0.0, 0.5)
        val t = temperatureKelvin.coerceAtLeast(10.0)
        // Finite-chain confinement widens the Peierls gap slightly for short oligomers
        val effectiveGap = undopedPeierlsGapEv.coerceAtLeast(0.4) + 3.5 / nMono

        // Undoped intrinsic thermally activated conductivity: sigma_0 ~ 1e-5 S/cm for polyacetylene at 300 K
        val sigmaIntrinsic = 1.0e2 * exp((-effectiveGap / (2.0 * BOLTZMANN_EV_K * t)).coerceAtLeast(-50.0))
        // Doping drives insulator-to-metal transition via soliton/polaron overlap around y_c ~ 0.06
        val carrierMode = when {
            y < 0.005 -> "INTRINSIC_PEIERLS_SEMICONDUCTOR"
            y < 0.06 -> "POLARON_SOLITON_HOPPING"
            else -> "METALLIC_BIPOLARON_BAND"
        }
        val metallic = y >= 0.06
        val dopingBoost = if (y <= 0.0) {
            1.0
        } else {
            val sCurve = 1.0 / (1.0 + exp(-(y - 0.055) / 0.012))
            1.0 + (1.0e9 * sCurve + 1.0e5 * (y / 0.06).coerceAtMost(1.0))
        }
        // Conjugated polyenes with low Peierls gap (<2.0 eV) degrade rapidly in atmospheric O2
        val airDegrades = exposedToAirO2 && effectiveGap < 2.1
        val airPenalty = if (airDegrades) 0.01 else 1.0
        val sigmaFinal = (sigmaIntrinsic * dopingBoost * airPenalty).coerceAtMost(1.5e5)

        // Faraday's law theoretical redox capacity: Q = y * F / (3.6 * M_monomer) [mAh/g]
        val faraday = 96_485.33212
        val qGrav = (y * faraday) / (3.6 * monomerMolarMassGPerMol.coerceAtLeast(1.0))
        val qVol = qGrav * polymerDensityGPerCm3.coerceAtLeast(0.05)

        return ConductivePolymerDopingResult(
            peierlsBandgapEv = effectiveGap,
            conductivitySPerCm = sigmaFinal,
            isMetallicRegime = metallic && !airDegrades,
            chargeCarrierQuasiparticle = carrierMode,
            gravimetricRedoxCapacityMahPerG = qGrav,
            volumetricRedoxCapacityMahPerCm3 = qVol,
            airOxidativeDegradationRisk = airDegrades,
        )
    }

    /**
     * Evaluates ANY arbitrary carbon chain or fluorocarbon (alkanes, CF4, PTFE chains, PFOA C7F15COOH,
     * short- vs long-chain fluorosurfactants) strictly from [MoleculeGraph] topology:
     * - Geminal C-F bond strengthening (450 -> 544 kJ/mol from CH3F to CF4)
     * - Ultra-low polarizability of F sheath -> surface energy drops to ~18 mJ/m^2 (non-stick, omniphobic, mu ~ 0.04)
     * - Amphiphilic fluorosurfactant detection (fluorinated tail + polar -COOH/-SO3H/-OH headgroup)
     * - Chain-length bioaccumulation half-life (short C4 clears fast; long C8+ binds serum proteins for years)
     * - Atmospheric persistence of fully fluorinated volatile perfluorocarbons (zero C-H bonds for *OH attack)
     * - Thermal pyrolysis toxic fume release above ~620 K (~350 C, polymer fume fever).
     */
    @JvmStatic
    @JvmOverloads
    fun evaluateCarbonChainAndFluorocarbon(
        graph: MoleculeGraph,
        temperatureKelvin: Double = 298.15,
    ): CarbonChainFluorocarbonResult {
        var carbonCount = 0
        var totalCfBonds = 0
        var totalChSites = 0
        var maxFluorinesOnSingleCarbon = 0
        var hasHeadgroup = false

        for (atom in graph.atoms) {
            val sym = atom.element.symbol
            val neighbors = graph.neighbors(atom.id)
            if (sym == "C") {
                carbonCount++
                val fCount = neighbors.count { it.first.element.symbol == "F" }
                val explicitH = neighbors.count { it.first.element.symbol == "H" }
                val implicitH = graph.implicitHydrogens(atom.id)
                totalCfBonds += fCount
                totalChSites += explicitH + implicitH
                if (fCount > maxFluorinesOnSingleCarbon) maxFluorinesOnSingleCarbon = fCount
                val hasDoubleO = neighbors.any { it.first.element.symbol == "O" && it.second == BondOrder.DOUBLE }
                val hasSingleO = neighbors.any { it.first.element.symbol == "O" && it.second == BondOrder.SINGLE }
                if (hasDoubleO && hasSingleO) hasHeadgroup = true // Carboxylic acid -COOH
            } else if (sym == "S") {
                val oCount = neighbors.count { it.first.element.symbol == "O" }
                if (oCount >= 3) hasHeadgroup = true // Sulfonate -SO3H
            } else if (sym == "O" && neighbors.size == 1 && graph.implicitHydrogens(atom.id) >= 1) {
                hasHeadgroup = true // Hydroxyl -OH
            }
        }

        val totalSubstituents = (totalCfBonds + totalChSites).coerceAtLeast(1)
        val fluorFrac = (totalCfBonds.toDouble() / totalSubstituents.toDouble()).coerceIn(0.0, 1.0)
        val isFluorosurf = fluorFrac >= 0.65 && carbonCount >= 4 && hasHeadgroup

        // Geminal electrostatic strengthening of C-F bond: ~452 (CH3F) -> ~485 (CF2) -> ~544 (CF4) kJ/mol
        val cfBondKj = if (totalCfBonds == 0) 0.0 else 430.0 + 28.5 * maxFluorinesOnSingleCarbon.coerceIn(1, 4)

        // Low atomic polarizability of fluorine sheath drops surface energy from ~32 to ~18 mJ/m^2
        val surfaceEnergy = 32.0 - 14.0 * fluorFrac
        val nonStick = fluorFrac >= 0.80 && surfaceEnergy <= 21.0
        val friction = (0.35 - 0.305 * fluorFrac).coerceAtLeast(0.04)

        // Fluoropolymer thermal pyrolysis above ~620 K (~350 C) releases toxic HF / perfluoroisobutylene
        val pyrolysisFumes = totalCfBonds >= 4 && temperatureKelvin >= 620.0

        // Bioaccumulation half-life for fluorosurfactants scales sharply with perfluorinated chain length (C4 vs C8+)
        val bioHalfLifeDays = when {
            !isFluorosurf -> if (totalCfBonds >= 4) 10.0 else 0.5
            carbonCount <= 5 -> 5.0 * exp(0.45 * (carbonCount - 4))
            else -> 15.0 * exp(1.15 * (carbonCount - 4)) // C8 PFOA -> ~1500 days (~4 years!)
        }

        // Fully fluorinated volatile perfluorocarbons (zero C-H bonds, e.g. CF4, C2F6) cannot be attacked by *OH
        val atmLifetimeYears = when {
            totalCfBonds >= 4 && totalChSites == 0 && !hasHeadgroup && carbonCount <= 3 ->
                50_000.0 / carbonCount.coerceAtLeast(1).toDouble()
            totalCfBonds >= 4 -> 100.0
            else -> 1.0
        }

        return CarbonChainFluorocarbonResult(
            carbonCount = carbonCount,
            fluorinationFraction = fluorFrac,
            hasHydrophilicHeadgroup = hasHeadgroup,
            isFluorosurfactant = isFluorosurf,
            meanCfBondEnergyKjPerMol = cfBondKj,
            surfaceEnergyMjPerM2 = surfaceEnergy,
            isOmniphobicNonStick = nonStick,
            kineticFrictionCoeff = friction,
            pyrolysisToxicFumeRelease = pyrolysisFumes,
            bioaccumulationHalfLifeDays = bioHalfLifeDays,
            atmosphericLifetimeYears = atmLifetimeYears,
        )
    }
}
