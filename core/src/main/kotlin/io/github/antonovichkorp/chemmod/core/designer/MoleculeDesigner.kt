package io.github.antonovichkorp.chemmod.core.designer

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.ValidationIssue
import io.github.antonovichkorp.chemmod.core.discovery.DiscoveryRegistry
import io.github.antonovichkorp.chemmod.core.material.ContainerCompatibilityCatalog
import io.github.antonovichkorp.chemmod.core.material.SubstanceHazardClass
import io.github.antonovichkorp.chemmod.core.model.Atom
import io.github.antonovichkorp.chemmod.core.model.Bond
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.ElementTable
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph
import io.github.antonovichkorp.chemmod.core.naming.SystematicNameGenerator
import io.github.antonovichkorp.chemmod.core.properties.PropertyPredictor

/** Status of a molecule designed in the 2D Molecule Designer (plan 7.4). */
enum class MoleculeDesignStatus {
    /** Rejected by physical valence/connectivity rules or locked element restriction. */
    INVALID,
    /** Valid molecule not yet synthesized in this world — properties are predicted. */
    THEORETICAL,
    /** Valid molecule already synthesized and recorded in [DiscoveryRegistry]. */
    DISCOVERED,
}

/** 2D canvas node representing an atom placed by the player. */
data class DesignerAtom(
    val id: Int,
    val symbol: String,
    val x: Double,
    val y: Double,
    val formalCharge: Int = 0,
    val explicitHydrogens: Int = 0,
)

/** Result of evaluating a 2D molecular sketch (plan 7.4). */
data class MoleculeDesignEvaluation(
    val status: MoleculeDesignStatus,
    val molecule: Molecule?,
    val systematicName: String?,
    val formula: String?,
    val molarMassGramsPerMole: Double?,
    val estimatedBoilingPointKelvin: Double?,
    val hazardClasses: Set<SubstanceHazardClass>,
    val validationErrors: List<String>,
) {
    val isValid: Boolean get() = status != MoleculeDesignStatus.INVALID
}

/**
 * 2D Molecule Designer (B3, plan 7.4).
 * Lets the player assemble molecular graphs from discovered elements, validates them via the
 * canonical valence/graph rules (e.g. rejecting CH5 with the exact rule reason), predicts
 * physical properties, and marks unsynthesized valid molecules as [MoleculeDesignStatus.THEORETICAL].
 */
class MoleculeDesigner @JvmOverloads constructor(
    private val unlockedElements: Set<String> = ElementTable.default().all().map { it.symbol }.toSet(),
    private val elementTable: ElementTable = ElementTable.default(),
) {
    private val atoms = linkedMapOf<Int, DesignerAtom>()
    private val bonds = mutableListOf<Bond>()
    private var nextAtomId = 0

    fun addAtom(
        symbol: String,
        x: Double = 0.0,
        y: Double = 0.0,
        formalCharge: Int = 0,
        explicitHydrogens: Int = 0,
    ): Int {
        val id = nextAtomId++
        atoms[id] = DesignerAtom(id, symbol, x, y, formalCharge, explicitHydrogens)
        return id
    }

    fun addBond(firstAtomId: Int, secondAtomId: Int, order: BondOrder = BondOrder.SINGLE) {
        require(firstAtomId in atoms && secondAtomId in atoms) { "Bond endpoints must exist on canvas" }
        bonds.removeAll { (it.first == firstAtomId && it.second == secondAtomId) || (it.first == secondAtomId && it.second == firstAtomId) }
        bonds += Bond(firstAtomId, secondAtomId, order)
    }

    fun clear() {
        atoms.clear()
        bonds.clear()
        nextAtomId = 0
    }

    fun evaluate(discoveryRegistry: DiscoveryRegistry? = null): MoleculeDesignEvaluation {
        if (atoms.isEmpty()) {
            return invalid("Canvas is empty: place at least one atom")
        }

        val errors = mutableListOf<String>()
        val graphAtoms = mutableListOf<Atom>()
        for (node in atoms.values) {
            if (node.symbol !in unlockedElements) {
                errors += "Element '${node.symbol}' is not yet discovered/unlocked"
                continue
            }
            val element = elementTable.find(node.symbol)
            if (element == null) {
                errors += "Unknown chemical element '${node.symbol}'"
                continue
            }
            graphAtoms += Atom(
                id = node.id,
                element = element,
                formalCharge = node.formalCharge,
                explicitHydrogens = node.explicitHydrogens,
            )
        }
        if (errors.isNotEmpty()) {
            return invalid(errors)
        }

        val graph = runCatching { MoleculeGraph(graphAtoms, bonds.toList()) }.getOrElse { ex ->
            return invalid(ex.message ?: "Invalid molecular graph structure")
        }
        val molecule = Molecule.fromGraph(graph)
        val issues: List<ValidationIssue> = molecule.validate()
        if (issues.isNotEmpty()) {
            return invalid(issues.map { "${it.code}: ${it.message}" })
        }

        val prediction = molecule.properties()
        val boilingK = prediction.boilingPointC?.plus(273.15)
        val hazards = ContainerCompatibilityCatalog.classifyHazards(molecule)
        val name = SystematicNameGenerator.generate(molecule)
        val status = if (discoveryRegistry?.find(molecule.canonicalKey()) != null) {
            MoleculeDesignStatus.DISCOVERED
        } else {
            MoleculeDesignStatus.THEORETICAL
        }

        return MoleculeDesignEvaluation(
            status = status,
            molecule = molecule,
            systematicName = name,
            formula = molecule.formula(),
            molarMassGramsPerMole = molecule.molarMass(),
            estimatedBoilingPointKelvin = boilingK,
            hazardClasses = hazards,
            validationErrors = emptyList(),
        )
    }

    private fun invalid(error: String): MoleculeDesignEvaluation = invalid(listOf(error))

    private fun invalid(errors: List<String>): MoleculeDesignEvaluation = MoleculeDesignEvaluation(
        status = MoleculeDesignStatus.INVALID,
        molecule = null,
        systematicName = null,
        formula = null,
        molarMassGramsPerMole = null,
        estimatedBoilingPointKelvin = null,
        hazardClasses = emptySet(),
        validationErrors = errors,
    )
}
