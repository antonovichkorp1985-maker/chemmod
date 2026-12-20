package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.bond.AromaticityModel
import io.github.antonovichkorp.chemmod.core.chemistry.FunctionalGroups
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph
import io.github.antonovichkorp.chemmod.core.properties.PropertyEngine
import io.github.antonovichkorp.chemmod.core.properties.PropertyRuleSet
import kotlin.math.exp

/**
 * Procedural organoleptics derived from molecular graph structure and volatility P_vap(T).
 *
 * Strictly obeys the no-tabulation constitution: no "substance -> smell" table exists. Odor
 * descriptors emerge from functional groups ([FunctionalGroups]), bond motifs, carbon skeleton
 * length, and vapor pressure estimated at the cell temperature via Clausius-Clapeyron + Trouton's
 * rule from the predicted boiling point. Heavy polycyclic/macrocyclic skeletons are odorless at
 * room temperature due to negligible P_vap, yet emit pungent amine/phosphine notes when heated.
 *
 * Olfactory fatigue (receptor paralysis) is modeled for sulfur-hydride / thiol motifs at dangerous
 * concentrations, where the perceived smell suddenly vanishes.
 */
object GasOrganoleptics {
    private val PROPERTY_ENGINE = PropertyEngine(PropertyRuleSet.bundled())
    private val HALOGENS = setOf("F", "Cl", "Br", "I")
    private const val STANDARD_PRESSURE_PA = 101_325.0
    private const val TROUTON_ENTROPY_J_PER_MOL_K = 88.0
    /** Minimum effective vapor pressure (Pa) for airborne olfactory detection. */
    const val DETECTION_VAPOR_PRESSURE_PA = 0.05
    /** Concentration (ppm) at which sulfur-hydride / thiol receptors suffer olfactory paralysis. */
    const val OLFACTORY_FATIGUE_PPM = 100.0

    enum class OdorDescriptor(val translationKey: String) {
        ODORLESS_LOW_VOLATILITY("sensation.chemmod.odor.none"),
        BITTER_ALMOND("sensation.chemmod.odor.bitter_almond"),
        SULFUROUS_ROTTEN("sensation.chemmod.odor.sulfurous_rotten"),
        OLFACTORY_FATIGUE("sensation.chemmod.odor.olfactory_fatigue"),
        PUNGENT_HALOGEN("sensation.chemmod.odor.pungent_halogen"),
        AMMONIACAL_FISHY("sensation.chemmod.odor.ammoniacal_fishy"),
        PHOSPHINE_GARLIC("sensation.chemmod.odor.phosphine_garlic"),
        PETROL_SOLVENT("sensation.chemmod.odor.petrol_solvent"),
        FRUITY_ESTER("sensation.chemmod.odor.fruity_ester"),
        SHARP_ACIDIC("sensation.chemmod.odor.sharp_acidic"),
        SWEET_ETHER("sensation.chemmod.odor.sweet_ether"),
        ALCOHOLIC("sensation.chemmod.odor.alcoholic"),
    }

    data class OrganolepticAssessment(
        val descriptor: OdorDescriptor,
        val vaporPressurePascals: Double?,
        val olfactoryFatigue: Boolean,
        val causesCough: Boolean,
        val causesTearing: Boolean,
        val causesNausea: Boolean,
    )

    /**
     * Estimate saturation vapor pressure P_vap(T) in Pascals via Clausius-Clapeyron and Trouton's
     * rule from the structure-derived boiling point, or from molecular weight / ring complexity
     * when the boiling point predictor has no calibrated family (e.g. heavy polycyclic cages).
     */
    fun estimateVaporPressurePascals(molecule: Molecule, temperatureKelvin: Double): Double {
        require(temperatureKelvin > 0.0) { "Temperature must be positive" }
        val rings = cycleRank(molecule.graph)
        val predicted = PROPERTY_ENGINE.predict(molecule.graph)
        val structuralFloorK = estimateEffectiveBoilingPointKelvin(molecule)
        val predictedK = predicted.boilingPointC?.let { it + 273.15 }
        // Multi-ring rigid polycycles / macrocycles pack into crystalline lattices whose sublimation
        // entropy (~115 J/(mol·K)) and effective vaporization point exceed linear liquid-amine fits.
        val boilingPointK = if (rings >= 3) {
            maxOf(predictedK ?: structuralFloorK, structuralFloorK)
        } else {
            predictedK ?: structuralFloorK
        }
        if (temperatureKelvin >= boilingPointK) return STANDARD_PRESSURE_PA
        val entropy = if (rings >= 3) 115.0 else TROUTON_ENTROPY_J_PER_MOL_K
        val deltaHvap = entropy * boilingPointK
        val exponent = -(deltaHvap / GasPhase.UNIVERSAL_GAS_CONSTANT) *
            (1.0 / temperatureKelvin - 1.0 / boilingPointK)
        return (STANDARD_PRESSURE_PA * exp(exponent.coerceIn(-700.0, 0.0)))
    }

    /**
     * Fallback physical scale when a heavy polycyclic/heteroatom graph sits outside the calibrated
     * boiling-point families: dispersion scales with heavy-atom mass and ring count.
     */
    private fun estimateEffectiveBoilingPointKelvin(molecule: Molecule): Double {
        val heavyAtoms = molecule.graph.atoms.count { it.element.symbol != "H" }
        if (heavyAtoms <= 2) return 180.0
        val rings = cycleRank(molecule.graph)
        val mass = molecule.molarMass()
        // Empirical physical scaling: small gases < 250 K, heavy polycycles (M > 200, >= 3 rings) > 650 K
        return (120.0 + 1.9 * mass + 45.0 * rings).coerceIn(100.0, 1400.0)
    }

    /**
     * Assess the perceived odor and reflex sensations of a single molecule at [temperatureKelvin]
     * and [concentrationPpm]. Returns null when the molecule has no odor-active structural motif
     * (e.g., N2, O2, H2, CO, CO2, CH4, noble gases).
     */
    fun assess(
        molecule: Molecule,
        temperatureKelvin: Double = 293.15,
        concentrationPpm: Double = 10.0,
    ): OrganolepticAssessment? {
        if (concentrationPpm <= 0.0) return null
        val graph = molecule.graph
        val groups = FunctionalGroups.groups(graph).map { it.kind }.toSet()
        val classes = FunctionalGroups.classes(graph)
        val elements = graph.atoms.map { it.element.symbol }.toSet()
        val carbonCount = graph.atoms.count { it.element.symbol == "C" }
        val pVap = estimateVaporPressurePascals(molecule, temperatureKelvin)

        // Identify intrinsic odor-active structural motif (independent of volatility).
        val motif = deriveIntrinsicMotif(graph, groups, classes, elements, carbonCount) ?: return null

        // Low-volatility guard: if the pure vapor pressure at cell T is negligible (e.g. heavy
        // polycyclic / macrocyclic amines/phosphines at room T), it cannot reach olfactory receptors.
        if (pVap < DETECTION_VAPOR_PRESSURE_PA) {
            return OrganolepticAssessment(
                descriptor = OdorDescriptor.ODORLESS_LOW_VOLATILITY,
                vaporPressurePascals = pVap,
                olfactoryFatigue = false,
                causesCough = false,
                causesTearing = false,
                causesNausea = false,
            )
        }

        // Olfactory fatigue: sulfurous hydrides / thiols paralyze olfactory nerve above threshold.
        val isSulfurHydrideOrThiol = motif == OdorDescriptor.SULFUROUS_ROTTEN
        if (isSulfurHydrideOrThiol && concentrationPpm >= OLFACTORY_FATIGUE_PPM) {
            return OrganolepticAssessment(
                descriptor = OdorDescriptor.OLFACTORY_FATIGUE,
                vaporPressurePascals = pVap,
                olfactoryFatigue = true,
                causesCough = false,
                causesTearing = true,
                causesNausea = false,
            )
        }

        val cough = motif == OdorDescriptor.PUNGENT_HALOGEN ||
            motif == OdorDescriptor.AMMONIACAL_FISHY ||
            motif == OdorDescriptor.SHARP_ACIDIC
        val tearing = motif == OdorDescriptor.PUNGENT_HALOGEN ||
            motif == OdorDescriptor.AMMONIACAL_FISHY ||
            (motif == OdorDescriptor.SHARP_ACIDIC && concentrationPpm >= 5.0)
        val nausea = motif == OdorDescriptor.SULFUROUS_ROTTEN ||
            motif == OdorDescriptor.PHOSPHINE_GARLIC ||
            (motif == OdorDescriptor.AMMONIACAL_FISHY && carbonCount >= 2)

        return OrganolepticAssessment(
            descriptor = motif,
            vaporPressurePascals = pVap,
            olfactoryFatigue = false,
            causesCough = cough,
            causesTearing = tearing,
            causesNausea = nausea,
        )
    }

    /**
     * Assess a multi-component mixture (e.g. petrol = aromatics + alkenes + trace thiols/thioethers)
     * and return the dominant organoleptic perception.
     */
    fun assessMixture(
        molesByMolecule: Map<Molecule, Double>,
        temperatureKelvin: Double = 293.15,
    ): OrganolepticAssessment? {
        val total = molesByMolecule.values.sum()
        if (total <= 0.0) return null

        val assessments = molesByMolecule.entries.mapNotNull { (mol, moles) ->
            if (moles <= 0.0) return@mapNotNull null
            val ppm = (moles / total) * 1_000_000.0
            val a = assess(mol, temperatureKelvin, ppm) ?: return@mapNotNull null
            if (a.descriptor == OdorDescriptor.ODORLESS_LOW_VOLATILITY) return@mapNotNull null
            Triple(mol, ppm, a)
        }
        if (assessments.isEmpty()) return null

        // Priority order: olfactory fatigue / acute toxic alerts dominate, then highest concentration.
        assessments.firstOrNull { it.third.olfactoryFatigue }?.let { return it.third }
        assessments.firstOrNull { it.third.descriptor == OdorDescriptor.BITTER_ALMOND }?.let { return it.third }
        assessments.firstOrNull { it.third.descriptor == OdorDescriptor.PUNGENT_HALOGEN }?.let { return it.third }

        // Blend rule: volatile aromatics + alkenes or thioethers read as petrol/solvent blend.
        val hasAromatic = assessments.any { AromaticityModel.aromaticRings(it.first.graph).isNotEmpty() }
        val hasAlkeneOrSulfur = assessments.any {
            val cls = FunctionalGroups.classes(it.first.graph)
            FunctionalGroups.ALKENE in cls || FunctionalGroups.THIOETHER_CLASS in cls
        }
        if (hasAromatic && hasAlkeneOrSulfur) {
            val lead = assessments.maxBy { it.second }.third
            return lead.copy(descriptor = OdorDescriptor.PETROL_SOLVENT)
        }

        return assessments.maxBy { it.second }.third
    }

    private fun deriveIntrinsicMotif(
        graph: MoleculeGraph,
        groups: Set<String>,
        classes: Set<String>,
        elements: Set<String>,
        carbonCount: Int,
    ): OdorDescriptor? {
        // 1. Hydrogen cyanide / volatile nitrile motif
        if (FunctionalGroups.NITRILE in groups && carbonCount <= 2) {
            return OdorDescriptor.BITTER_ALMOND
        }
        // 2. Thiols and hydrogen sulfide (S-H bond, explicit or implicit H on divalent S)
        val hasSH = FunctionalGroups.THIOL in groups || graph.atoms.any { atom ->
            if (atom.element.symbol != "S") return@any false
            val neighbors = graph.neighbors(atom.id)
            val explicitH = neighbors.any { (n, _) -> n.element.symbol == "H" }
            val implicitH = graph.implicitHydrogens(atom.id) + atom.explicitHydrogens > 0
            explicitH || implicitH
        }
        if (hasSH) return OdorDescriptor.SULFUROUS_ROTTEN

        // 3. Phosphine / trivalent phosphorus hydrides & organophosphines
        val hasPhosphine = graph.atoms.any { atom ->
            atom.element.symbol == "P" && graph.bondsOf(atom.id).all { it.order == BondOrder.SINGLE }
        }
        if (hasPhosphine) return OdorDescriptor.PHOSPHINE_GARLIC

        // 4. Reactive halogens, hydrogen halides, acyl halides, hydrolyzing halides
        val hasHalogen = elements.any { it in HALOGENS }
        val isHalogenReactive = hasHalogen && (
            elements.size == 1 || // X2
                elements == setOf("H", elements.first { it in HALOGENS }) || // HX
                FunctionalGroups.CARBONYL in groups || // acyl/carbonyl halide
                elements.any { it in setOf("P", "S", "Si", "Ti", "B") }
            )
        if (isHalogenReactive) return OdorDescriptor.PUNGENT_HALOGEN

        // 5. Acidic oxides (SO2, NO2) and volatile carboxylic acids
        val isAcidicOxide = elements.all { it in setOf("S", "N", "O") } && "O" in elements &&
            ("S" in elements || "N" in elements) && graph.atoms.count { it.element.symbol == "O" } >= 2
        if (isAcidicOxide || (FunctionalGroups.CARBOXYLIC_ACID in classes && carbonCount <= 5)) {
            return OdorDescriptor.SHARP_ACIDIC
        }

        // 6. Amines and ammonia (N bonded only to H/C by single bonds, including implicit-H NH3)
        val hasAmineOrNH3 = FunctionalGroups.AMINE in groups || graph.atoms.any { atom ->
            atom.element.symbol == "N" &&
                graph.neighbors(atom.id).all { (n, ord) ->
                    ord == BondOrder.SINGLE && (n.element.symbol == "H" || n.element.symbol == "C")
                }
        }
        if (hasAmineOrNH3) return OdorDescriptor.AMMONIACAL_FISHY

        // 7. Esters -> fruity
        if (FunctionalGroups.ESTER_CLASS in classes && carbonCount <= 10) {
            return OdorDescriptor.FRUITY_ESTER
        }

        // 8. Volatile aromatics (BTEX), alkenes (C4-C8), or thioethers -> petrol/solvent
        val isVolatileAromatic = FunctionalGroups.ARENE in classes && carbonCount <= 10
        val isVolatileAlkene = FunctionalGroups.ALKENE in classes && carbonCount in 4..8
        val isThioether = FunctionalGroups.THIOETHER_CLASS in classes && carbonCount <= 8
        if (isVolatileAromatic || isVolatileAlkene || isThioether) {
            return OdorDescriptor.PETROL_SOLVENT
        }

        // 9. Volatile ethers
        if (FunctionalGroups.ETHER_CLASS in classes && carbonCount <= 6) {
            return OdorDescriptor.SWEET_ETHER
        }

        // 10. Volatile alcohols
        if (FunctionalGroups.ALCOHOL in classes && carbonCount in 1..6) {
            return OdorDescriptor.ALCOHOLIC
        }

        return null
    }

    private fun cycleRank(graph: MoleculeGraph): Int {
        if (graph.atoms.isEmpty()) return 0
        val visited = mutableSetOf<Int>()
        var components = 0
        for (atom in graph.atoms) {
            if (!visited.add(atom.id)) continue
            components++
            val queue = ArrayDeque<Int>()
            queue.add(atom.id)
            while (queue.isNotEmpty()) {
                val id = queue.removeFirst()
                graph.neighbors(id).forEach { (n, _) -> if (visited.add(n.id)) queue.add(n.id) }
            }
        }
        return (graph.bonds.size - graph.atoms.size + components).coerceAtLeast(0)
    }
}
