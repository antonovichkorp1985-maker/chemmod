package io.github.antonovichkorp.chemmod.core.chemistry

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.ElementTable
import io.github.antonovichkorp.chemmod.core.periodic.ElementFamily
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityModel
import io.github.antonovichkorp.chemmod.core.radiation.PredictedNuclearStability
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FirstPrinciplesChemistryAndNuclearTest {

    @Test
    fun `unbounded Madelung periodic law handles Z=1 to 118 and Period 8 g-block superactinides`() {
        // Known elements across all 7 periods
        assertEquals(1, PeriodicLaw.periodOf(1))
        assertEquals(OrbitalBlock.S, PeriodicLaw.blockOf(1))
        assertEquals(1, PeriodicLaw.groupOf(1))

        assertEquals(1, PeriodicLaw.periodOf(2))
        assertEquals(18, PeriodicLaw.groupOf(2))

        assertEquals(3, PeriodicLaw.periodOf(11)) // Na
        assertEquals(1, PeriodicLaw.groupOf(11))
        assertEquals(ElementFamily.ALKALI_METAL, PeriodicLaw.familyOf(11))

        assertEquals(7, PeriodicLaw.periodOf(118)) // Og
        assertEquals(18, PeriodicLaw.groupOf(118))
        assertEquals(OrbitalBlock.P, PeriodicLaw.blockOf(118))

        // Unbounded Period 8: Z=119 (Ununennium, s-block, Group 1), Z=120 (Unbinilium, Group 2)
        assertEquals(8, PeriodicLaw.periodOf(119))
        assertEquals(OrbitalBlock.S, PeriodicLaw.blockOf(119))
        assertEquals(1, PeriodicLaw.groupOf(119))
        assertEquals("Uue", PeriodicLaw.systematicSymbol(119))
        assertEquals("Ununennium", PeriodicLaw.systematicName(119))

        assertEquals(8, PeriodicLaw.periodOf(120))
        assertEquals(OrbitalBlock.S, PeriodicLaw.blockOf(120))
        assertEquals(2, PeriodicLaw.groupOf(120))
        assertEquals("Ubn", PeriodicLaw.systematicSymbol(120))

        // Period 8 g-block Superactinides (Z = 121..138, e.g. Z = 126 Unbihexium)
        assertEquals(8, PeriodicLaw.periodOf(126))
        assertEquals(OrbitalBlock.G, PeriodicLaw.blockOf(126))
        assertEquals(ElementFamily.SUPERACTINIDE, PeriodicLaw.familyOf(126))
        assertEquals("Ubh", PeriodicLaw.systematicSymbol(126))
        assertEquals("Unbihexium", PeriodicLaw.systematicName(126))

        // All 118 bundled elements are exposed
        assertEquals(118, PeriodicInorganicEngine.periodicTableElements().size)
    }

    @Test
    fun `nuclear stability model captures valley of stability, doubly-magic Pb-208, and superheavy Island of Stability`() {
        // Fe-56 sits near the peak of binding energy per nucleon (~8.7 MeV/nucleon)
        val fe56 = NuclearStabilityModel.assess(26, 56)
        assertTrue(fe56.bindingEnergyPerNucleonMeV in 8.0..9.2, "Fe-56 B/A was ${fe56.bindingEnergyPerNucleonMeV}")
        assertEquals(PredictedNuclearStability.STABLE_VALLEY, fe56.stabilityClass)

        // Doubly-magic Pb-208 (Z=82, N=126) receives strong shell stabilization
        val pb208 = NuclearStabilityModel.assess(82, 208)
        assertTrue(pb208.shellStabilizationMeV > 9.0, "Pb-208 shell bonus was ${pb208.shellStabilizationMeV}")
        assertEquals(PredictedNuclearStability.STABLE_VALLEY, pb208.stabilityClass)

        // Superheavy Island of Stability: Fl-298 (Z=114, N=184) and Ubh-310 (Z=126, N=184)
        val fl298 = NuclearStabilityModel.assess(114, 298)
        assertTrue(fl298.inIslandOfStability)
        assertEquals(PredictedNuclearStability.ISLAND_OF_STABILITY_CANDIDATE, fl298.stabilityClass)
        assertTrue(fl298.shellStabilizationMeV > 9.0)

        val ubh310 = NuclearStabilityModel.assess(126, 310)
        assertTrue(ubh310.inIslandOfStability)
        assertEquals(PredictedNuclearStability.ISLAND_OF_STABILITY_CANDIDATE, ubh310.stabilityClass)

        // Far neutron-rich / proton-rich isotopes are flagged as unstable beta/drip
        val neutronRich = NuclearStabilityModel.assess(20, 70)
        assertTrue(
            neutronRich.stabilityClass == PredictedNuclearStability.BETA_MINUS_RICH ||
                neutronRich.stabilityClass == PredictedNuclearStability.NEUTRON_DRIP_UNBOUND,
        )
    }

    @Test
    fun `acid-base engine classifies acids, bases, amphoterics and computes aqueous pH`() {
        val hcl = Molecule.fromSMILESlike("Cl")
        val h2so4 = Molecule.fromSMILESlike("O=S(=O)(O)O")
        val hno3 = Molecule.fromSMILESlike("O=N(=O)O")
        val hf = Molecule.fromSMILESlike("F")
        val acetic = Molecule.fromSMILESlike("CC(=O)O")
        val trifluoroacetic = Molecule.fromSMILESlike("FC(F)(F)C(=O)O")
        val naoh = Molecule.fromSMILESlike("[Na]O")
        val nh3 = Molecule.fromSMILESlike("N")
        val water = Molecule.fromSMILESlike("O")

        assertEquals(AcidBaseCharacter.STRONG_ACID, AcidBaseEngine.classify(hcl).character)
        assertEquals(AcidBaseCharacter.STRONG_ACID, AcidBaseEngine.classify(h2so4).character)
        assertEquals(AcidBaseCharacter.STRONG_ACID, AcidBaseEngine.classify(hno3).character)
        assertEquals(AcidBaseCharacter.WEAK_ACID, AcidBaseEngine.classify(hf).character)
        assertEquals(AcidBaseCharacter.WEAK_ACID, AcidBaseEngine.classify(acetic).character)
        assertEquals(AcidBaseCharacter.STRONG_BASE, AcidBaseEngine.classify(naoh).character)
        assertEquals(AcidBaseCharacter.WEAK_BASE, AcidBaseEngine.classify(nh3).character)
        assertEquals(AcidBaseCharacter.AMPHOTERIC, AcidBaseEngine.classify(water).character)

        // Inductive fluorine effect makes CF3COOH significantly stronger (lower pKa) than CH3COOH
        val pkaAcetic = AcidBaseEngine.classify(acetic).estimatedPka!!
        val pkaTfa = AcidBaseEngine.classify(trifluoroacetic).estimatedPka!!
        assertTrue(pkaTfa < pkaAcetic - 1.5, "Expected CF3COOH pKa ($pkaTfa) < CH3COOH pKa ($pkaAcetic)")

        // Aqueous pH calculations
        val phAcid = AcidBaseEngine.computeSolutionPh(mapOf(hcl to 0.1))
        assertTrue(phAcid in 0.9..1.1, "0.1 M HCl pH was $phAcid")

        val phBase = AcidBaseEngine.computeSolutionPh(mapOf(naoh to 0.1))
        assertTrue(phBase in 12.9..13.1, "0.1 M NaOH pH was $phBase")

        val phNeutralized = AcidBaseEngine.computeSolutionPh(mapOf(hcl to 0.1, naoh to 0.1))
        assertTrue(phNeutralized in 6.8..7.2, "Equimolar HCl + NaOH pH was $phNeutralized")
    }

    @Test
    fun `redox engine derives oxidation states from Pauling EN and computes Daniell cell EMF and Nernst shift`() {
        val ch4 = Molecule.fromSMILESlike("C")
        val co2 = Molecule.fromSMILESlike("O=C=O")
        val h2so4 = Molecule.fromSMILESlike("O=S(=O)(O)O")

        assertEquals(-4, RedoxEngine.oxidationStatesByAtomId(ch4).values.single())
        assertEquals(+4, RedoxEngine.oxidationStatesByAtomId(co2).entries.first { co2.graph.atom(it.key).element.symbol == "C" }.value)
        assertEquals(+6, RedoxEngine.oxidationStatesByAtomId(h2so4).entries.first { h2so4.graph.atom(it.key).element.symbol == "S" }.value)

        val table = ElementTable.default()
        val emf = RedoxEngine.standardGalvanicCellPotentialVolts(table.require("Zn"), table.require("Cu"))
        assertNotNull(emf)
        assertTrue(emf > 0.5, "Expected Zn|Cu galvanic cell E° > 0.5 V, got $emf")

        // Nernst equation: higher product quotient Q lowers E
        val eHighQ = RedoxEngine.nernstPotentialVolts(emf, 2, 100.0)
        val eLowQ = RedoxEngine.nernstPotentialVolts(emf, 2, 0.01)
        assertTrue(eLowQ > emf && emf > eHighQ)
        assertTrue(RedoxEngine.gibbsFreeEnergyJoulesPerMole(2, emf) < 0.0)
        assertTrue(RedoxEngine.canDriveElectrolysis(2.0, 1.23))
        assertFalse(RedoxEngine.canDriveElectrolysis(1.0, 1.23))
    }

    @Test
    fun `thermodynamic equilibrium engine evaluates combustion enthalpy, spontaneity and Le Chatelier shift`() {
        val h2 = Molecule.fromSMILESlike("[H][H]")
        val o2 = Molecule.fromSMILESlike("O=O")
        val h2o = Molecule.fromSMILESlike("O")

        val combustion = ThermodynamicEquilibriumEngine.evaluateReaction(
            reactants = mapOf(h2 to 2.0, o2 to 1.0),
            products = mapOf(h2o to 2.0),
            deltaGasMoles = -1.0,
            temperatureKelvin = 298.15,
        )
        assertTrue(combustion.isExothermic, "2 H2 + O2 -> 2 H2O must be exothermic, ΔH=${combustion.enthalpyChangeKjPerMol}")
        assertTrue(combustion.isSpontaneousForward, "2 H2 + O2 -> 2 H2O must be spontaneous, ΔG=${combustion.gibbsFreeEnergyKjPerMol}")
        assertTrue(combustion.equilibriumConstantKeq > 1.0e10)

        // Le Chatelier pressure compression shifts toward fewer gas moles
        assertEquals(+1, ThermodynamicEquilibriumEngine.leChatelierPressureShiftOnCompression(-2.0)) // Haber-Bosch
        assertEquals(-1, ThermodynamicEquilibriumEngine.leChatelierPressureShiftOnCompression(+1.0)) // CaCO3 -> CaO + CO2
        assertEquals(0, ThermodynamicEquilibriumEngine.leChatelierPressureShiftOnCompression(0.0))
    }

    @Test
    fun `organic mechanism engine detects esterification, E2 dehydration, SN2 hydrolysis and alkene polymerization`() {
        val acetic = Molecule.fromSMILESlike("CC(=O)O")
        val ethanol = Molecule.fromSMILESlike("CCO")
        val chloroethane = Molecule.fromSMILESlike("CCCl")
        val naoh = Molecule.fromSMILESlike("[Na]O")
        val ptfeMonomer = Molecule.fromSMILESlike("FC(F)=C(F)F")

        val esterMechs = OrganicMechanismEngine.detectMechanisms(listOf(acetic, ethanol))
        assertTrue(esterMechs.any { it.type == OrganicMechanismEngine.OrganicMechanismType.FISCHER_ESTERIFICATION })
        assertTrue(esterMechs.any { it.type == OrganicMechanismEngine.OrganicMechanismType.ALCOHOL_DEHYDRATION_E2 })

        // Graph surgery produces ethyl acetate (C4H8O2) + H2O
        val synthesized = OrganicMechanismEngine.applyFischerEsterification(acetic, ethanol)
        assertNotNull(synthesized)
        val (ester, water) = synthesized
        assertTrue(OrganicMechanismEngine.hasEsterGroup(ester))
        assertEquals("C4H8O2", ester.formula())
        assertEquals("H2O", water.formula())

        val sn2Mechs = OrganicMechanismEngine.detectMechanisms(listOf(chloroethane, naoh))
        assertTrue(sn2Mechs.any { it.type == OrganicMechanismEngine.OrganicMechanismType.HALOALKANE_SN2_HYDROLYSIS })

        val polyMechs = OrganicMechanismEngine.detectMechanisms(listOf(ptfeMonomer))
        val poly = polyMechs.firstOrNull { it.type == OrganicMechanismEngine.OrganicMechanismType.ALKENE_ADDITION_POLYMERIZATION }
        assertNotNull(poly)
        assertEquals("(-C2F4-)n", poly.repeatUnitFormula)
    }
}
