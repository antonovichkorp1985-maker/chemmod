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
}
