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

    @Test
    fun `lewis acid-base, HSAB, superacids and superbases derive from electronic structure`() {
        val bf3 = Molecule.fromSMILESlike("FB(F)F")
        val alcl3 = Molecule.fromSMILESlike("Cl[Al](Cl)Cl")
        val sbf5 = Molecule.fromSMILESlike("F[Sb](F)(F)(F)F")
        val nh3 = Molecule.fromSMILESlike("N")
        val hf = Molecule.fromSMILESlike("F")
        val hso3f = Molecule.fromSMILESlike("O=S(=O)(F)O")
        val nah = Molecule.fromSMILESlike("[Na][H]")

        val bf3Prof = LewisAndSuperacidEngine.classify(bf3)
        val alcl3Prof = LewisAndSuperacidEngine.classify(alcl3)
        val sbf5Prof = LewisAndSuperacidEngine.classify(sbf5)
        val nh3Prof = LewisAndSuperacidEngine.classify(nh3)

        assertEquals(LewisRole.LEWIS_ACID, bf3Prof.role)
        assertEquals(LewisRole.LEWIS_ACID, alcl3Prof.role)
        assertEquals(LewisRole.LEWIS_ACID, sbf5Prof.role)
        assertEquals(SuperStrengthClass.SUPERACID, sbf5Prof.superStrength)
        assertEquals(LewisRole.LEWIS_BASE, nh3Prof.role)
        assertTrue(LewisAndSuperacidEngine.hsabAdductCompatibility(bf3Prof, nh3Prof) > 6.0)

        // Brønsted superacid HSO3F (H0 < -12) and conjugate superacid HF + SbF5 (fluoroantimonic acid)
        assertEquals(SuperStrengthClass.SUPERACID, LewisAndSuperacidEngine.classify(hso3f).superStrength)
        val fluoroantimonic = LewisAndSuperacidEngine.evaluateBronstedLewisSuperacid(hf, sbf5)
        assertTrue(fluoroantimonic.isSuperacid, "HF + SbF5 must form a conjugate superacid")
        assertTrue(fluoroantimonic.estimatedHammettH0 < -20.0, "Expected H0 < -20, got ${fluoroantimonic.estimatedHammettH0}")

        // Superbase: NaH
        assertEquals(SuperStrengthClass.SUPERBASE, LewisAndSuperacidEngine.classify(nah).superStrength)
    }

    @Test
    fun `radical vs ionic cleavage, reversibility solver and catalysis with poisoning follow physical laws`() {
        val cl2 = Molecule.fromSMILESlike("ClCl")
        val nacl = Molecule.fromSMILESlike("[Na]Cl")
        val pt = Molecule.fromSMILESlike("[Pt]")
        val h2s = Molecule.fromSMILESlike("S")

        // Cl-Cl under UV -> homolytic radical; Na-Cl -> heterolytic ionic
        val cl2Path = ReactionMechanismAndCatalysisEngine.classifyBondCleavage(cl2, hasUvLight = true)
        assertEquals(ReactionPathwayType.RADICAL_HOMOLYTIC, cl2Path.pathway)
        assertTrue(cl2Path.canInitiateRadicalChain)

        val naclPath = ReactionMechanismAndCatalysisEngine.classifyBondCleavage(nacl, solventDielectricConstant = 78.4)
        assertEquals(ReactionPathwayType.IONIC_HETEROLYTIC, naclPath.pathway)

        // Catalysis: Pt accelerates reaction exponentially without shifting equilibrium; H2S poisons Pt
        val cleanPt = ReactionMechanismAndCatalysisEngine.evaluateCatalysis(pt, uncatalyzedEaKjPerMol = 100.0, temperatureKelvin = 400.0)
        assertEquals(CatalystType.HETEROGENEOUS_D_METAL, cleanPt.catalystType)
        assertFalse(cleanPt.shiftsEquilibrium)
        assertTrue(cleanPt.rateAccelerationFactor > 1.0e4, "Expected huge Arrhenius speedup, got ${cleanPt.rateAccelerationFactor}")

        val poisonedPt = ReactionMechanismAndCatalysisEngine.evaluateCatalysis(
            pt, uncatalyzedEaKjPerMol = 100.0, temperatureKelvin = 400.0, presentPoisons = listOf(h2s)
        )
        assertTrue(poisonedPt.activeSurfaceFraction < 0.3)
        assertTrue(poisonedPt.rateAccelerationFactor < cleanPt.rateAccelerationFactor * 0.01)

        // Reversible reaction equilibrium solver: esterification K_eq = 4.0, [A]0 = [B]0 = 1.0 M => x/(1-x) = 2 => x = 2/3
        val eq = ThermodynamicEquilibriumEngine.solveReversibleEquilibrium(keq = 4.0, initialA = 1.0, initialB = 1.0)
        assertEquals(+1, eq.netDirection)
        assertTrue(eq.equilibriumConversionFraction in 0.66..0.675, "Expected α_eq = 2/3, got ${eq.equilibriumConversionFraction}")
        assertTrue(kotlin.math.abs((eq.finalC * eq.finalD) / (eq.finalA * eq.finalB) - 4.0) < 1.0e-6)

        // Reversibility explanation: moderate ΔG° is reversible, phase escape makes it irreversible
        val esterThermo = ThermodynamicEquilibriumEngine.ThermodynamicAssessment(
            enthalpyChangeKjPerMol = -4.0,
            entropyChangeKjPerMolK = 0.0,
            gibbsFreeEnergyKjPerMol = -3.4,
            equilibriumConstantKeq = 4.0,
            isSpontaneousForward = true,
            isExothermic = true,
        )
        assertEquals(
            ThermodynamicEquilibriumEngine.ReversibilityClass.REVERSIBLE_EQUILIBRIUM,
            ThermodynamicEquilibriumEngine.classifyReversibility(esterThermo, productEscapesPhase = false).reversibility,
        )
        assertEquals(
            ThermodynamicEquilibriumEngine.ReversibilityClass.IRREVERSIBLE_PHASE_DRIVEN,
            ThermodynamicEquilibriumEngine.classifyReversibility(esterThermo, productEscapesPhase = true).reversibility,
        )

        // Distinct spectral flame colors for Na (yellow) vs K (lilac) vs Li (crimson) vs Cs (sky-blue)
        assertTrue(PeriodicLaw.flameEmissionRgb(11) != PeriodicLaw.flameEmissionRgb(19))
        assertTrue(PeriodicLaw.flameEmissionRgb(3) != PeriodicLaw.flameEmissionRgb(55))
    }

    @Test
    fun `ideal gas law, isoprocesses, confinement blast scaling, vessel corrosion and colored gases work`() {
        val he = Molecule.fromSMILESlike("[He]")
        val h2 = Molecule.fromSMILESlike("[H][H]")
        val ch4 = Molecule.fromSMILESlike("C")
        val hf = Molecule.fromSMILESlike("F")
        val hcl = Molecule.fromSMILESlike("Cl")
        val cl2 = Molecule.fromSMILESlike("ClCl")
        val br2 = Molecule.fromSMILESlike("BrBr")
        val i2 = Molecule.fromSMILESlike("II")
        val cucl2 = Molecule.fromSMILESlike("Cl[Cu]Cl")

        // Mendeleev-Clapeyron PV = nRT and adiabatic index gamma from degrees of freedom
        val p = io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.pressurePa(1.0, 273.15, 0.022414)
        assertTrue(p in 101_000.0..101_600.0, "1 mol STP should be ~101.325 kPa, got $p")
        assertTrue(io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.adiabaticIndexGamma(he) in 1.66..1.67)
        assertTrue(io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.adiabaticIndexGamma(h2) in 1.39..1.41)
        assertTrue(io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.adiabaticIndexGamma(ch4) in 1.33..1.34)

        // Isochoric vs Isobaric heating of 1 mol H2 from 300 K to 600 K
        val state1 = io.github.antonovichkorp.chemmod.core.gas.GasThermodynamicState(101_325.0, 0.0246, 1.0, 300.0)
        val isochoric = io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.evaluateProcess(
            state1, io.github.antonovichkorp.chemmod.core.gas.IsoProcessType.ISOCHORIC, 600.0, h2
        )
        assertEquals(0.0, isochoric.workDoneByGasJoules)
        assertTrue(kotlin.math.abs(isochoric.finalState.pressurePa - 202_650.0) < 1.0)

        val isobaric = io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.evaluateProcess(
            state1, io.github.antonovichkorp.chemmod.core.gas.IsoProcessType.ISOBARIC, 600.0, h2
        )
        assertTrue(isobaric.workDoneByGasJoules > 2000.0)
        assertTrue(kotlin.math.abs(isobaric.finalState.volumeM3 - 0.0492) < 1.0e-5)

        // Confined box detonation produces much higher overpressure & blast power than open air
        val outdoor = io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.evaluateConfinedDetonation(2.5F, 0.0)
        val boxed = io.github.antonovichkorp.chemmod.core.gas.IdealGasThermodynamicsEngine.evaluateConfinedDetonation(2.5F, 1.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.gas.IsoProcessType.ISOBARIC, outdoor.regime)
        assertEquals(io.github.antonovichkorp.chemmod.core.gas.IsoProcessType.ISOCHORIC, boxed.regime)
        assertTrue(boxed.peakOverpressureKpa > outdoor.peakOverpressureKpa * 5.0)
        assertTrue(boxed.effectiveBlastPower > outdoor.effectiveBlastPower * 2.0F)

        // Vessel compatibility: HF etches borosilicate glass (SiF4↑) but is safe in PTFE; HCl corrodes carbon steel
        val hfGlass = VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.BOROSILICATE_GLASS, hf)
        assertEquals(CompatibilitySeverity.SEVERE_CORROSION, hfGlass.severity)
        assertEquals("F[Si](F)(F)F", hfGlass.evolvedGasSmiles)

        val hfPtfe = VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.PTFE_FLUOROPOLYMER, hf)
        assertEquals(CompatibilitySeverity.COMPATIBLE, hfPtfe.severity)

        val hclSteel = VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.CARBON_STEEL, hcl)
        assertEquals(CompatibilitySeverity.SEVERE_CORROSION, hclSteel.severity)

        // Colored gas plumes & precipitate colors
        assertEquals(0xBEF264, PrecipitateAndGasColorModel.gasPlumeRgb(cl2))
        assertEquals(0x991B1B, PrecipitateAndGasColorModel.gasPlumeRgb(br2))
        assertEquals(0x9333EA, PrecipitateAndGasColorModel.gasPlumeRgb(i2))
        assertEquals(0x38BDF8, PrecipitateAndGasColorModel.precipitateRgb(cucl2))
    }

    @Test
    fun `crystal-lattice tensile strength, pressure vessel burst, 3-mode heat transfer and luminescence work`() {
        val table = ElementTable.default()
        val feCold = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine.deriveForElement(table.require("Fe"), 293.15)
        val feHot = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine.deriveForElement(table.require("Fe"), 1400.0)
        val naCold = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine.deriveForElement(table.require("Na"), 293.15)

        // Iron is dramatically stronger than soft alkali sodium, and thermal softening weakens hot iron
        assertTrue(feCold.ultimateTensileStrengthMpa > naCold.ultimateTensileStrengthMpa * 10.0)
        assertTrue(feHot.ultimateTensileStrengthMpa < feCold.ultimateTensileStrengthMpa * 0.5)

        // Thin-walled glass vessel bursts when hoop stress σ_θ = ΔP*r/t exceeds glass UTS
        val glass = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine.deriveMechanicalProperties(
            io.github.antonovichkorp.chemmod.core.physics.LatticePackingType.AMORPHOUS_NETWORK,
            452.0, 27.3, 1090.0, 293.15, 0.010,
        )
        val safe = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine.evaluatePressureVesselBurst(
            internalPressurePa = 200_000.0, radiusMeters = 0.012, wallThicknessMeters = 0.002, properties = glass,
        )
        val ruptured = io.github.antonovichkorp.chemmod.core.physics.MaterialMechanicsEngine.evaluatePressureVesselBurst(
            internalPressurePa = 25_000_000.0, radiusMeters = 0.012, wallThicknessMeters = 0.002, properties = glass,
        )
        assertFalse(safe.willBurst)
        assertTrue(ruptured.willBurst && ruptured.safetyFactor < 1.0 && ruptured.burstEnergyJoules > 10_000.0)

        // Heat transfer: conduction + convection + Stefan-Boltzmann T^4 radiation + exothermic heating
        val qCond = io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine.conductionWatts(50.0, 0.01, 400.0, 300.0, 0.005)
        assertTrue(kotlin.math.abs(qCond - 10_000.0) < 1.0)
        val qRad = io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine.radiationWatts(1.0, 1.0, 1000.0, 300.0)
        assertTrue(qRad > 55_000.0, "Stefan-Boltzmann 1000 K blackbody should radiate > 55 kW/m^2, got $qRad")

        val heated = io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine.stepThermalState(
            currentTempK = 293.15, reactionHeatJoules = 6000.0, heatCapacityJPerK = 120.0, dtSeconds = 1.0,
        )
        assertTrue(heated.finalTempK > 340.0, "Exothermic reaction must heat the vial, got ${heated.finalTempK}")
        val cooled = io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine.stepThermalState(
            currentTempK = 500.0, ambientTempK = 293.15, dtSeconds = 10.0,
        )
        assertTrue(cooled.finalTempK < 500.0 && cooled.convectionWatts > 0.0 && cooled.radiationWatts > 0.0)

        // Luminescence: Radium radioluminescence, Europium red phosphorescence, benzene/anthracene fluorescence, incandescent iron
        val ra = Molecule.fromSMILESlike("[Ra]")
        val eu = Molecule.fromSMILESlike("[Eu]")
        val benzene = Molecule.fromSMILESlike("C1=CC=CC=C1")
        val fe = Molecule.fromSMILESlike("[Fe]")

        assertEquals(io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism.RADIOLUMINESCENCE,
            io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine.evaluate(ra).mechanism)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism.PHOSPHORESCENCE_LANTHANIDE_OR_D10,
            io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine.evaluate(eu).mechanism)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism.FLUORESCENCE_PI_CONJUGATED,
            io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine.evaluate(benzene).mechanism)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism.THERMAL_INCANDESCENCE,
            io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine.evaluate(fe, 1200.0).mechanism)

        // Phase diagram from intermolecular forces (H-bonding + Clausius-Clapeyron)
        val h2o = Molecule.fromSMILESlike("O")
        val h2o2 = Molecule.fromSMILESlike("OO")
        val ch4 = Molecule.fromSMILESlike("C")
        val h2oRoom = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(h2o, 293.15, 101_325.0)
        val h2o2Room = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(h2o2, 293.15, 101_325.0)
        val ch4Room = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(ch4, 293.15, 101_325.0)
        val h2oLowP = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(h2o, 320.0, 2_000.0)

        assertEquals(io.github.antonovichkorp.chemmod.core.physics.AggregateState.LIQUID, h2oRoom.state)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.DominantCohesionForce.HYDROGEN_BONDING, h2oRoom.dominantForce)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.AggregateState.LIQUID, h2o2Room.state)
        assertTrue(h2o2Room.normalBoilingPointK > h2oRoom.normalBoilingPointK, "H2O2 must boil higher than H2O")
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.AggregateState.GAS, ch4Room.state)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.AggregateState.GAS, h2oLowP.state, "Water boils at lower T under vacuum")
    }

    @Test
    fun `photochemistry, phosphor light storage, solution and vapor supersaturation and electromagnetism work`() {
        val ch4 = Molecule.fromSMILESlike("C")
        val cl2 = Molecule.fromSMILESlike("ClCl")
        val nacl = Molecule.fromSMILESlike("[Na]Cl")
        val h2o = Molecule.fromSMILESlike("O")
        val fe = Molecule.fromSMILESlike("[Fe]")
        val si = Molecule.fromSMILESlike("[Si]")
        val cu = Molecule.fromSMILESlike("[Cu]")

        // Photochemistry: CH4 + Cl2 requires UV sunlight; dark does not proceed
        val dark = io.github.antonovichkorp.chemmod.core.physics.PhotochemistryAndPhosphorEngine
            .evaluatePhotochemicalReaction(listOf(ch4, cl2), uvIntensity = 0.05)
        val sunlit = io.github.antonovichkorp.chemmod.core.physics.PhotochemistryAndPhosphorEngine
            .evaluatePhotochemicalReaction(listOf(ch4, cl2), uvIntensity = 0.85)
        assertNotNull(dark)
        assertNotNull(sunlit)
        assertFalse(dark.proceeds)
        assertTrue(sunlit.proceeds)

        // Phosphor energy storage: charges in light, decays slowly in dark
        val charged = io.github.antonovichkorp.chemmod.core.physics.PhotochemistryAndPhosphorEngine
            .stepPhosphorCharge(0.0, lightIntensity = 1.0, dtSeconds = 20.0)
        assertTrue(charged.storedEnergyFraction > 0.75)
        val glowingInDark = io.github.antonovichkorp.chemmod.core.physics.PhotochemistryAndPhosphorEngine
            .stepPhosphorCharge(charged.storedEnergyFraction, lightIntensity = 0.0, dtSeconds = 10.0)
        assertTrue(glowingInDark.afterglowBrightness > 0.60 && glowingInDark.storedEnergyFraction < charged.storedEnergyFraction)

        // Solution supersaturation: undisturbed stays METASTABLE; seed crystal triggers crystallization!
        val hotUnsat = SolutionConcentrationAndSaturationEngine.evaluateSolution(nacl, 6.0, 1.0, temperatureK = 360.0)
        val coldMetastable = SolutionConcentrationAndSaturationEngine.evaluateSolution(nacl, 6.0, 1.0, temperatureK = 275.0, trigger = NucleationTrigger.NONE)
        val coldSeeded = SolutionConcentrationAndSaturationEngine.evaluateSolution(nacl, 6.0, 1.0, temperatureK = 275.0, trigger = NucleationTrigger.SEED_CRYSTAL)
        assertEquals(SolutionSaturationState.UNSATURATED, hotUnsat.state)
        assertEquals(SolutionSaturationState.SUPERSATURATED, coldMetastable.state)
        assertTrue(coldMetastable.isMetastable && !coldMetastable.crystallizesNow, "Undisturbed supersaturated solution must stay metastable!")
        assertTrue(coldSeeded.crystallizesNow && coldSeeded.excessMolesToCrystallize > 0.5)

        val pVap293 = io.github.antonovichkorp.chemmod.core.physics.PhaseDiagramEngine.evaluatePhase(h2o, 293.15, 101_325.0).vaporPressurePa
        val supersatSteamCalm = SolutionConcentrationAndSaturationEngine.evaluateVaporSaturation(
            h2o, partialPressurePa = pVap293 * 1.5, temperatureK = 293.15, trigger = NucleationTrigger.NONE
        )
        val supersatSteamDust = SolutionConcentrationAndSaturationEngine.evaluateVaporSaturation(
            h2o, partialPressurePa = pVap293 * 1.5, temperatureK = 293.15, trigger = NucleationTrigger.DUST_NUCLEATION_SITE
        )
        assertTrue(supersatSteamCalm.isMetastable && !supersatSteamCalm.condensesToLiquid)
        assertTrue(supersatSteamDust.condensesToLiquid)

        // Electromagnetism: Fe ferromagnetic below Curie T_C=1043 K, paramagnetic above T_C; Si semiconductor rises with T; Cu metal drops with T
        val feCold = io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine.evaluate(fe, 293.15)
        val feHot = io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine.evaluate(fe, 1200.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.MagneticClass.FERROMAGNETIC, feCold.magneticClass)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.MagneticClass.PARAMAGNETIC, feHot.magneticClass)

        val siCold = io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine.evaluate(si, 293.15)
        val siHot = io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine.evaluate(si, 600.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.ConductivityClass.SEMICONDUCTOR, siCold.conductivityClass)
        assertTrue(siHot.conductivitySiemensPerMeter > siCold.conductivitySiemensPerMeter * 100.0)

        val cuCold = io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine.evaluate(cu, 293.15)
        val cuHot = io.github.antonovichkorp.chemmod.core.physics.ElectromagnetismMaterialEngine.evaluate(cu, 800.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.MagneticClass.DIAMAGNETIC, cuCold.magneticClass)
        assertTrue(cuCold.conductivitySiemensPerMeter > cuHot.conductivitySiemensPerMeter)

        // Solar irradiance: sunny noon >> overcast >> night
        val sunnyNoon = io.github.antonovichkorp.chemmod.core.physics.SolarIrradianceEngine.evaluate(0.0, cloudCoverFraction = 0.0)
        val cloudyNoon = io.github.antonovichkorp.chemmod.core.physics.SolarIrradianceEngine.evaluate(0.0, cloudCoverFraction = 0.9)
        val night = io.github.antonovichkorp.chemmod.core.physics.SolarIrradianceEngine.evaluate(0.5, cloudCoverFraction = 0.0)
        assertTrue(sunnyNoon.irradianceWattsPerM2 > 900.0)
        assertTrue(cloudyNoon.irradianceWattsPerM2 < sunnyNoon.irradianceWattsPerM2 * 0.45)
        assertEquals(0.0, night.irradianceWattsPerM2)

        // Electrical laws: Ohm, Kirchhoff, Faraday electrolysis & induction
        val wire = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.evaluateConductor(cu, 1.0, 1.0e-6, 1.0)
        assertTrue(wire.resistanceOhms in 0.01..0.03 && wire.currentAmps > 30.0 && wire.jouleHeatJoules > 30.0)
        assertEquals(15.0, io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.seriesResistanceOhms(listOf(5.0, 10.0)))
        assertTrue(kotlin.math.abs(io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.parallelResistanceOhms(listOf(10.0, 10.0)) - 5.0) < 1.0e-9)
        val cuPlatedGrams = io.github.antonovichkorp.chemmod.core.physics.ElectricalLawsEngine.faradayElectrolysisMassGrams(63.546, 2.0, 3600.0, 2)
        assertTrue(cuPlatedGrams in 2.3..2.45, "Expected ~2.37 g Cu plated at 2 A for 1 h, got $cuPlatedGrams")

        // Mass-scaled blast: 1 g Cs (~0.0075 mol) vs 1 kg Cs (~7.5 mol)
        val cs = Molecule.fromSMILESlike("[Cs]")
        val oneGramCs = PeriodicInorganicEngine.reactWithWater(cs, 0.0075)!!
        val oneKgCs = PeriodicInorganicEngine.reactWithWater(cs, 7.5)!!
        assertTrue(oneKgCs.explosionPower > oneGramCs.explosionPower * 4.0F, "1 kg Cs (${oneKgCs.explosionPower}) must dwarf 1 g Cs (${oneGramCs.explosionPower})")

        // Regioselectivity: 1,3-butadiene kinetic 1,2-addition (cold) vs thermodynamic 1,4-addition (warm)
        val butadiene = Molecule.fromSMILESlike("C=CC=C")
        val coldAdd = OrganicMechanismEngine.evaluateConjugatedDieneAddition(butadiene, 240.0)!!
        val hotAdd = OrganicMechanismEngine.evaluateConjugatedDieneAddition(butadiene, 340.0)!!
        assertEquals("KINETIC_1_2", coldAdd.dominantControl)
        assertEquals("THERMODYNAMIC_1_4", hotAdd.dominantControl)

        // Magnetic field laws: right-hand screw rule, solenoid with Fe core (Curie T_C), Lorentz & Ampère, generator EMF
        val vI = io.github.antonovichkorp.chemmod.core.physics.Vec3d(0.0, 1.0, 0.0)
        val vR = io.github.antonovichkorp.chemmod.core.physics.Vec3d(1.0, 0.0, 0.0)
        val bWire = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.straightWireMagneticFieldTesla(10.0, vI, vR)
        // Right-hand screw rule: +Y × +X = -Z
        assertTrue(bWire.z < 0.0 && kotlin.math.abs(bWire.z + 2.0e-6) < 1.0e-9)

        val bAir = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.solenoidMagneticFieldTesla(500, 2.0, 0.5)
        val bIronCold = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.solenoidMagneticFieldTesla(500, 2.0, 0.5, fe, 293.15)
        val bIronHot = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.solenoidMagneticFieldTesla(500, 2.0, 0.5, fe, 1200.0)
        assertTrue(bIronCold > bAir * 500.0, "Cold Fe core must massively amplify solenoid B")
        assertTrue(bIronHot < bAir * 1.1, "Above Curie Tc, Fe core loses ferromagnetism")

        // Lorentz force F = q(v × B) & Ampère force F = I(L × B) & Motional EMF ε = (v × B)·L
        val vVel = io.github.antonovichkorp.chemmod.core.physics.Vec3d(10.0, 0.0, 0.0)
        val vB = io.github.antonovichkorp.chemmod.core.physics.Vec3d(0.0, 0.0, 2.0)
        val vL = io.github.antonovichkorp.chemmod.core.physics.Vec3d(0.0, -0.5, 0.0)
        val emfGen = io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.motionalEmfVolts(vVel, vB, vL)
        assertTrue(kotlin.math.abs(emfGen - 10.0) < 1.0e-9, "Expected 10 V motional EMF, got $emfGen")
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.parallelWiresForcePerMeter(5.0, 5.0, 0.1) > 0.0)
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.MagneticFieldLawsEngine.parallelWiresForcePerMeter(5.0, -5.0, 0.1) < 0.0)
    }

    @Test
    fun `bracketed periodic elements stay pure, P4O10 dehydrates water, alkalis resolve, and F2 vs HF glass equations differ`() {
        // Pure bracketed elements must NEVER receive implicit hydrogens (P != H3P, S != H2S, C != CH4, Na != HNa)
        for ((smiles, expectedFormula) in listOf(
            "[P]" to "P",
            "[S]" to "S",
            "[C]" to "C",
            "[Si]" to "Si",
            "[Na]" to "Na",
            "[Fe]" to "Fe",
            "[B]" to "B",
        )) {
            val m = Molecule.fromSMILESlike(smiles)
            assertTrue(m.validate().isEmpty(), "$smiles should validate cleanly")
            assertEquals(expectedFormula, m.formula(), "$smiles must be pure $expectedFormula, not a hydride")
            val roundTrip = Molecule.fromSMILESlike(m.structuralWitness())
            assertEquals(expectedFormula, roundTrip.formula(), "$smiles structural witness must round-trip cleanly")
        }

        // Dehydrating oxide P4O10 validates, resolves via CommonSubstances, and reacts exothermically with water
        val p4o10 = Molecule.fromSMILESlike("O=P12OP3(=O)OP(=O)(O1)OP(=O)(O2)O3")
        assertTrue(p4o10.validate().isEmpty(), "P4O10 must validate cleanly")
        assertEquals("O10P4", p4o10.formula())
        assertEquals("phosphorus_pentoxide", io.github.antonovichkorp.chemmod.core.CommonSubstances.findByCanonicalKey(p4o10.canonicalKey())?.canonicalName)
        val p4o10Water = PeriodicInorganicEngine.reactWithWater(p4o10, 1.0)
        assertNotNull(p4o10Water)
        assertTrue(p4o10Water!!.equation.contains("H3PO4") && p4o10Water.heatKilojoulesPerMole > 200.0)

        // Alkalis NaOH & KOH validate, resolve trivial names, and classify as STRONG_BASE
        for ((smiles, expectedName) in listOf(
            "[Na+].[OH-]" to "sodium_hydroxide",
            "[K+].[OH-]" to "potassium_hydroxide",
            "[Li+].[OH-]" to "lithium_hydroxide",
        )) {
            val base = Molecule.fromSMILESlike(smiles)
            assertTrue(base.validate().isEmpty(), "$smiles must validate")
            assertEquals(AcidBaseCharacter.STRONG_BASE, AcidBaseEngine.classify(base).character)
            assertEquals(expectedName, io.github.antonovichkorp.chemmod.core.CommonSubstances.findByCanonicalKey(base.canonicalKey())?.canonicalName)
        }

        // F2 and HF must show distinct glass-etching equations (SiO2 + 2 F2 -> SiF4 + O2 vs SiO2 + 4 HF -> SiF4 + 2 H2O)
        val f2Glass = VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.BOROSILICATE_GLASS, Molecule.fromSMILESlike("F-F"))
        val hfGlass = VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.BOROSILICATE_GLASS, Molecule.fromSMILESlike("F"))
        assertEquals(CompatibilitySeverity.SEVERE_CORROSION, f2Glass.severity)
        assertEquals(CompatibilitySeverity.SEVERE_CORROSION, hfGlass.severity)
        assertTrue(f2Glass.reactionEquation!!.contains("2 F2") && f2Glass.reactionEquation!!.contains("O2"))
        assertTrue(hfGlass.reactionEquation!!.contains("4 HF") && hfGlass.reactionEquation!!.contains("2 H2O"))
        assertTrue(f2Glass.reactionEquation != hfGlass.reactionEquation)
    }

    @Test
    fun `multiscale nanoscale conductors and full petroleum refining chain work from first principles`() {
        val table = ElementTable.default()
        val cu = table.require("Cu")
        val w = table.require("W")

        // Pixel-level (62.5 mm) vs 3 nm GAAFET interconnect
        val cuPixel = io.github.antonovichkorp.chemmod.core.physics.MicroNanoscaleCircuitEngine.evaluateTrace(
            cu, io.github.antonovichkorp.chemmod.core.physics.ConductorScale.VOXEL_PIXEL,
        )
        val cu3nm = io.github.antonovichkorp.chemmod.core.physics.MicroNanoscaleCircuitEngine.evaluateTrace(
            cu, io.github.antonovichkorp.chemmod.core.physics.ConductorScale.NODE_3NM,
        )
        val w3nm = io.github.antonovichkorp.chemmod.core.physics.MicroNanoscaleCircuitEngine.evaluateTrace(
            w, io.github.antonovichkorp.chemmod.core.physics.ConductorScale.NODE_3NM,
        )

        assertEquals(io.github.antonovichkorp.chemmod.core.physics.TransportRegime.CLASSICAL_OHMIC, cuPixel.regime)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.TransportRegime.QUASI_BALLISTIC_QUANTUM, cu3nm.regime)
        // Fuchs-Sondheimer + Mayadas-Shatzkes: 3 nm Cu resistivity increases dramatically over bulk Cu
        assertTrue(cu3nm.effectiveResistivityOhmM > cu3nm.bulkResistivityOhmM * 5.0)
        // Shorter mean-free-path refractory metal W has lower relative size-effect penalty than Cu at 3 nm
        val cuPenalty = cu3nm.effectiveResistivityOhmM / cu3nm.bulkResistivityOhmM
        val wPenalty = w3nm.effectiveResistivityOhmM / w3nm.bulkResistivityOhmM
        assertTrue(wPenalty < cuPenalty, "W size-effect penalty ($wPenalty) should be smaller than Cu ($cuPenalty)")
        assertTrue(cu3nm.resistanceOhms > cuPixel.resistanceOhms * 1000.0)

        // Petroleum refining: fractional distillation + steam cracking + FCC + catalytic reforming + HDS + PTFE monomer
        val crude = PetroleumRefiningEngine.defaultCrudeOilComposition()
        val cuts = PetroleumRefiningEngine.distillCrude(crude)
        assertTrue(PetroleumCut.REFINERY_GAS_LPG in cuts)
        assertTrue(PetroleumCut.LIGHT_NAPHTHA in cuts)
        assertTrue(PetroleumCut.HEAVY_NAPHTHA_GASOLINE in cuts)
        assertTrue(PetroleumCut.KEROSENE_JET in cuts)
        assertTrue(PetroleumCut.DIESEL_GASOIL in cuts)
        assertTrue(PetroleumCut.VACUUM_GASOIL_LUBE in cuts)

        val steam = PetroleumRefiningEngine.steamCrack(Molecule.fromSMILESlike("CCCCCC"), 1.0, 1100.0)
        assertNotNull(steam)
        assertTrue(steam!!.equation.contains("C2H4"))

        val fcc = PetroleumRefiningEngine.catalyticCrack(Molecule.fromSMILESlike("CCCCCCCCCCCCCCCC"), 1.0, 780.0)
        assertNotNull(fcc)
        assertTrue(fcc!!.products.size == 2)

        val reform = PetroleumRefiningEngine.catalyticReform(Molecule.fromSMILESlike("CCCCCC"), 1.0, 770.0)
        assertNotNull(reform)
        assertTrue(reform!!.equation.contains("C6H6") && reform.equation.contains("4 H2"))

        val hds = PetroleumRefiningEngine.hydrodesulfurize(Molecule.fromSMILESlike("CCS"), 1.0, 620.0)
        assertNotNull(hds)
        assertTrue(hds!!.equation.contains("H2S"))

        assertTrue(PetroleumRefiningEngine.isPolymerizableMonomer(Molecule.fromSMILESlike("FC(F)=C(F)F")))
    }

    @Test
    fun `nuclear physics, quantum physics, and real-gas thermo hydro aero engines work from first principles`() {
        // 1. Nuclear physics: U-235 vs U-238 fissility, reactor kinetics, D-T fusion ignition, collider kinematics
        val u235 = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateFission(92, 235)
        val u238 = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateFission(92, 238)
        assertTrue(u235.isThermallyFissile && u235.energyReleasedMeV > 160.0 && u235.bareCriticalMassKg != null)
        assertFalse(u238.isThermallyFissile)

        val delayed = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateReactorKinetics(1.002, 12)
        val prompt = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateReactorKinetics(1.02, 12)
        assertEquals("DELAYED_SUPERCRITICAL", delayed.regime)
        assertEquals("PROMPT_SUPERCRITICAL", prompt.regime)
        assertTrue(delayed.collisionsToThermalize > 50)

        val dtIgnite = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateFusion(1, 2, 1, 3, 15.0, 2.0e20, 3.0)
        assertTrue(dtIgnite.qValueMeV > 17.0 && dtIgnite.achievesIgnition && dtIgnite.gamowTunnelingProbability > 0.0)

        val lhc = io.github.antonovichkorp.chemmod.core.physics.NuclearPhysicsEngine.evaluateColliderBeam(0.93827, 1, 6500.0, 4240.0)
        assertTrue(lhc.lorentzGamma > 6900.0 && lhc.betaVelocityOverC > 0.99999 && lhc.centerOfMassEnergyGeV == 13_000.0)

        // 2. Quantum physics: de Broglie, Heisenberg, photoelectric, Compton, Moseley, WKB tunneling, quantum well, Shockley
        val table = ElementTable.default()
        val peCsBlue = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.evaluatePhotoelectric(table.require("Cs"), 450.0)
        val peAuRed = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.evaluatePhotoelectric(table.require("Au"), 700.0)
        assertTrue(peCsBlue.emitsElectrons && peCsBlue.maxKineticEnergyEv > 0.2)
        assertFalse(peAuRed.emitsElectrons)

        val compton90 = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.comptonShiftPicometers(kotlin.math.PI / 2.0)
        assertTrue(kotlin.math.abs(compton90 - 2.426) < 0.05)
        val cuKAlpha = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.moseleyKAlphaEnergyEv(29)
        assertTrue(cuKAlpha in 7800.0..8300.0, "Cu K-alpha should be ~8.0 keV, got $cuKAlpha")

        val tunThin = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.evaluateTunneling(3.0, 1.0, 0.5)
        val tunThick = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.evaluateTunneling(3.0, 1.0, 2.0)
        assertTrue(tunThin.transmissionProbability > tunThick.transmissionProbability * 1000.0)

        val iFwd = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.shockleyDiodeCurrentAmps(0.7, 300.0)
        val iRev = io.github.antonovichkorp.chemmod.core.physics.QuantumPhysicsEngine.shockleyDiodeCurrentAmps(-5.0, 300.0)
        assertTrue(iFwd > 0.0 && iRev < 0.0 && kotlin.math.abs(iFwd) > kotlin.math.abs(iRev) * 1.0e6)

        // 3. Real-gas thermodynamics, hydrodynamics, aerodynamics
        val vdwN2 = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluateVanDerWaals(
            Molecule.fromSMILESlike("N#N"), 1.0, 300.0, 0.001,
        )
        assertTrue(vdwN2.coolsOnThrottling && vdwN2.realPressurePa > 0.0)
        assertTrue(kotlin.math.abs(io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.carnotEfficiency(900.0, 300.0) - (2.0 / 3.0)) < 1.0e-6)

        val lam = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluatePipeFlow(998.0, 0.01, 0.02, 5.0, 0.001)
        val turb = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluatePipeFlow(998.0, 3.0, 0.05, 5.0, 0.001)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.FlowRegime.LAMINAR, lam.regime)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.FlowRegime.TURBULENT, turb.regime)

        val bern = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluateBernoulli(101_325.0, 1.0, 0.0, 16.0, 0.0, 998.0)
        assertTrue(bern.cavitates, "High-speed throat acceleration should trigger cavitation")

        val sub = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluateAerodynamics(100.0)
        val sup = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.evaluateAerodynamics(700.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.MachRegime.SUBSONIC, sub.regime)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.MachRegime.SUPERSONIC, sup.regime)
        assertTrue(sup.stagnationTemperatureK > sub.stagnationTemperatureK + 150.0)

        val sea = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.isaAtmosphereAtAltitude(0.0)
        val cruise = io.github.antonovichkorp.chemmod.core.physics.FluidAeroThermodynamicsEngine.isaAtmosphereAtAltitude(10_000.0)
        assertTrue(cruise.pressurePa < sea.pressurePa * 0.35 && cruise.temperatureKelvin < sea.temperatureKelvin - 50.0)

        // 4. Photolithography: Rayleigh CD = k1 * lambda / NA (visible/g-line -> ArFi -> EUV 13.5 nm)
        val gLine = io.github.antonovichkorp.chemmod.core.physics.PhotolithographyEngine.evaluateExposure(436.0, 0.45, 0.40, 1)
        val arfiSaqp = io.github.antonovichkorp.chemmod.core.physics.PhotolithographyEngine.evaluateExposure(193.0, 1.35, 0.32, 4)
        val euvHighNa = io.github.antonovichkorp.chemmod.core.physics.PhotolithographyEngine.evaluateExposure(13.5, 0.55, 0.30, 2)
        assertFalse(gLine.requiresVacuumReflectiveOptics)
        assertFalse(io.github.antonovichkorp.chemmod.core.physics.PhotolithographyEngine.canFabricateScale(gLine, io.github.antonovichkorp.chemmod.core.physics.ConductorScale.NODE_7NM))
        assertTrue(io.github.antonovichkorp.chemmod.core.physics.PhotolithographyEngine.canFabricateScale(arfiSaqp, io.github.antonovichkorp.chemmod.core.physics.ConductorScale.NODE_14NM))
        assertTrue(euvHighNa.requiresVacuumReflectiveOptics)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.ConductorScale.NODE_3NM, euvHighNa.achievableScale)

        // 5. Realistic GregTech-grade mineral catalog (51+ minerals) + HBM-grade refinery + Biology & Virology
        val catalog = io.github.antonovichkorp.chemmod.core.material.MaterialCatalog.bundled()
        assertTrue(catalog.minerals.size >= 50, "Expected >= 50 realistic minerals, got ${catalog.minerals.size}")

        val vac = PetroleumRefiningEngine.vacuumDistill(Molecule.fromSMILESlike("CCCCCCCCCCCCCCCCCCCCCC"))
        val hc = PetroleumRefiningEngine.hydrocrack(Molecule.fromSMILESlike("CCCCCCCCCCCCCCCC"))
        val coke = PetroleumRefiningEngine.delayedCoke(Molecule.fromSMILESlike("CCCCCCCCCCCCCCCCCCCC"))
        val claus = PetroleumRefiningEngine.clausProcess(2.0, 1.0)
        assertNotNull(vac)
        assertNotNull(hc)
        assertNotNull(coke)
        assertNotNull(claus)
        assertTrue(claus!!.equation.contains("3 S"))

        // Virology & sterilization: ethanol kills enveloped virus, fails on spores; 121 C autoclave kills spores
        val ethanol = Molecule.fromSMILESlike("CCO")
        val ethVirus = io.github.antonovichkorp.chemmod.core.physics.BiologyAndVirologyEngine.evaluateChemicalDisinfection(
            io.github.antonovichkorp.chemmod.core.physics.PathogenClass.ENVELOPED_VIRUS, ethanol, 5.0,
        )
        val ethSpore = io.github.antonovichkorp.chemmod.core.physics.BiologyAndVirologyEngine.evaluateChemicalDisinfection(
            io.github.antonovichkorp.chemmod.core.physics.PathogenClass.BACTERIAL_SPORE, ethanol, 5.0,
        )
        val autoclaveSpore = io.github.antonovichkorp.chemmod.core.physics.BiologyAndVirologyEngine.evaluatePhysicalSterilization(
            io.github.antonovichkorp.chemmod.core.physics.PathogenClass.BACTERIAL_SPORE, 394.15, 900.0,
        )
        assertTrue(ethVirus.isSterilized)
        assertFalse(ethSpore.isSterilized)
        assertTrue(autoclaveSpore.isSterilized)

        // 6. Polymer science (VMS), Electrochemistry, Wave Optics/Lasers, Superconductivity/Plasma/Isotopes, Ozone & Mechanics
        val ptfe = PolymerScienceEngine.synthesizePolymer(Molecule.fromSMILESlike("FC(F)=C(F)F"), 5000)
        assertEquals(PolymerClass.FLUOROPOLYMER, ptfe.polymerClass)
        assertTrue(ptfe.chemicalResistanceScore >= 0.98 && ptfe.degradationTempK > 590.0)

        val naEl = ElectrochemistryEngine.evaluateElectrolysis(ElementTable.default().require("Na"), 5.0, 100.0, 964.85, 1.36)
        assertTrue(naEl.proceeds && kotlin.math.abs(naEl.molesDeposited - 1.0) < 0.01)

        val tir = io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine.evaluateRefraction(1.5, 1.0, 1.0)
        assertTrue(tir.totalInternalReflection)
        val laser = io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine.evaluateLaserCavity(193.0, 0.5, 1.0)
        assertTrue(laser.achievesLasing && laser.outputPowerWatts > 0.0)

        val sc = io.github.antonovichkorp.chemmod.core.physics.SuperconductivityAndPlasmaEngine.evaluateSuperconductor(4.2, 5.0, 9.3, 15.0)
        assertTrue(sc.isSuperconducting && sc.meissnerExclusion)
        val plasma = io.github.antonovichkorp.chemmod.core.physics.SuperconductivityAndPlasmaEngine.evaluatePlasmaConfinement(12.0, 1.0e20, 15.0)
        assertTrue(plasma.isMagneticallyConfined && plasma.plasmaBeta < 0.10)
        val uEnrich = io.github.antonovichkorp.chemmod.core.physics.SuperconductivityAndPlasmaEngine.evaluateIsotopeEnrichment(0.349, 0.352, 0.0072, 0.05, 500.0)
        assertTrue(uEnrich.singleStageAlpha > 1.05 && uEnrich.stagesRequired in 5..40)

        val healthyO3 = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine.evaluateAtmosphere(0.6, 5.0, 280.0)
        val cfcHole = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine.evaluateAtmosphere(4.0, 5.0, 420.0)
        assertFalse(healthyO3.isOzoneHole)
        assertTrue(cfcHole.isOzoneHole && cfcHole.surfaceUvbMultiplier > 1.5 && cfcHole.radiativeForcingWPerM2 > 2.0)

        val iceBreak = io.github.antonovichkorp.chemmod.core.physics.AtmosphericOzoneAndMechanicsEngine.evaluateBeamAndFracture(
            bendingMomentNm = 5.0e6, widthMeters = 2.0, thicknessMeters = 1.0,
            youngsModulusPa = 9.0e9, surfaceEnergyJPerM2 = 0.11, crackHalfLengthMeters = 0.05,
        )
        assertTrue(iceBreak.failsInBendingOrFracture)

        // 7. Acoustics & Waves + Food Nutrition & Basic Genome Integrity
        val cSteel = io.github.antonovichkorp.chemmod.core.physics.AcousticsAndWaveEngine.longitudinalWaveSpeedMps(200.0e9, 7850.0)
        assertTrue(cSteel in 4900.0..5200.0, "Steel longitudinal wave speed should be ~5050 m/s, got $cSteel")
        val zWater = io.github.antonovichkorp.chemmod.core.physics.AcousticsAndWaveEngine.acousticImpedanceRayl(1000.0, 1480.0)
        val zSteel = io.github.antonovichkorp.chemmod.core.physics.AcousticsAndWaveEngine.acousticImpedanceRayl(7850.0, cSteel)
        val boundary = io.github.antonovichkorp.chemmod.core.physics.AcousticsAndWaveEngine.evaluateBoundary(zWater, zSteel)
        assertTrue(boundary.intensityReflectionCoeff > 0.85, "Water-steel hull boundary must strongly reflect SONAR")
        val doppler = io.github.antonovichkorp.chemmod.core.physics.AcousticsAndWaveEngine.dopplerObservedFrequencyHz(1000.0, 343.0, 0.0, 34.3)
        assertTrue(doppler > 1100.0)
        val sonar = io.github.antonovichkorp.chemmod.core.physics.AcousticsAndWaveEngine.evaluateSonarEcho(500.0)
        assertTrue(sonar.isDetectable && kotlin.math.abs(sonar.roundTripTimeSeconds - 1000.0 / 1480.0) < 0.01)

        val goodMeal = io.github.antonovichkorp.chemmod.core.physics.FoodNutritionProfile(50.0, 25.0, 20.0, 0.9, 0.8, 0.85, 0.0)
        val badDiet = io.github.antonovichkorp.chemmod.core.physics.NutritionAndGeneticsEngine.evaluateFoodAndDiet(goodMeal, 0.1, 0.8, 0.8)
        assertTrue(badDiet.energyKcal == 480.0 && "scurvy_risk" in badDiet.deficiencyWarnings)
        val cleanDna = io.github.antonovichkorp.chemmod.core.physics.NutritionAndGeneticsEngine.evaluateGenomeIntegrity(0.01, 1.0)
        val radDna = io.github.antonovichkorp.chemmod.core.physics.NutritionAndGeneticsEngine.evaluateGenomeIntegrity(5.0, 2.0)
        assertTrue(cleanDna.cloneViabilityFraction > 0.95 && radDna.mutationProbability > cleanDna.mutationProbability * 10.0)

        // 8. Structural load-bearing, carry-weight ergonomics, tribology & capillarity
        val stoneShort = io.github.antonovichkorp.chemmod.core.physics.StructuralAndErgonomicsEngine.evaluateStructuralSupport(
            2600.0, 50.0e6, 5.0e6, spanMeters = 1.0, loadAboveKg = 500.0,
        )
        val stoneTooLong = io.github.antonovichkorp.chemmod.core.physics.StructuralAndErgonomicsEngine.evaluateStructuralSupport(
            2600.0, 50.0e6, 5.0e6, spanMeters = 15.0, loadAboveKg = 500.0,
        )
        assertTrue(stoneShort.isStable && !stoneTooLong.isStable)

        val lightCarry = io.github.antonovichkorp.chemmod.core.physics.StructuralAndErgonomicsEngine.evaluateCarryLoad(15.0)
        val heavyCarry = io.github.antonovichkorp.chemmod.core.physics.StructuralAndErgonomicsEngine.evaluateCarryLoad(70.0)
        assertFalse(lightCarry.isOverloaded)
        assertTrue(heavyCarry.isOverloaded && heavyCarry.movementSpeedMultiplier < 0.5)

        val dryFric = io.github.antonovichkorp.chemmod.core.physics.SurfaceAndTribologyEngine.evaluateFrictionAndWear(1000.0, 600.0, 2.0, 0.5, 0.4, false)
        val lubFric = io.github.antonovichkorp.chemmod.core.physics.SurfaceAndTribologyEngine.evaluateFrictionAndWear(1000.0, 600.0, 2.0, 0.5, 0.4, true)
        assertTrue(lubFric.frictionalHeatWatts < dryFric.frictionalHeatWatts * 0.2 && lubFric.wearVolumeM3 < dryFric.wearVolumeM3 * 0.01)

        val glassCap = io.github.antonovichkorp.chemmod.core.physics.SurfaceAndTribologyEngine.evaluateCapillarity(0.0728, 0.0, 998.0, 0.0005)
        val ptfeCap = io.github.antonovichkorp.chemmod.core.physics.SurfaceAndTribologyEngine.evaluateCapillarity(0.0728, 2.0, 998.0, 0.0005)
        assertTrue(glassCap.wetsSurface && glassCap.capillaryRiseMeters > 0.02 && !ptfeCap.wetsSurface && ptfeCap.capillaryRiseMeters < 0.0)

        // 9. Procedural Goldschmidt Mineralogy: GregTech-style 3x3-chunk paragenetic provinces + geothermal gradient (ZERO table!)
        val distinctMinerals = mutableSetOf<String>()
        for (x in 0 until 45) {
            for (y in listOf(-32, 10, 40)) {
                val sample = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine.synthesizeAt(x * 48, y, x * 96, 42L)
                assertTrue(sample.molecule.validate().isEmpty(), "Procedural mineral ${sample.molecule.formula()} must validate")
                distinctMinerals += sample.molecule.formula()
            }
        }
        assertTrue(distinctMinerals.size >= 35, "Expected >= 35 distinct procedural minerals, got ${distinctMinerals.size}: $distinctMinerals")

        val provA = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine.veinProvinceAt(10, -20, 12, 42L)
        val provB = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine.veinProvinceAt(35, -18, 40, 42L)
        assertEquals(provA.primary.molecule.canonicalKey(), provB.primary.molecule.canonicalKey(), "Same 3x3-chunk province must share primary ore")
        assertEquals(provA.secondary.molecule.canonicalKey(), provB.secondary.molecule.canonicalKey(), "Same 3x3-chunk province must share secondary ore")
        assertEquals(provA.between.molecule.canonicalKey(), provB.between.molecule.canonicalKey(), "Same 3x3-chunk province must share gangue")
        assertEquals(provA.sporadic.molecule.canonicalKey(), provB.sporadic.molecule.canonicalKey(), "Same 3x3-chunk province must share sporadic trace")
        assertTrue(provA.primary.primaryElement.atomicNumber != provA.secondary.primaryElement.atomicNumber)

        val geoShallow = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine.geothermalAt(40)
        val geoDeep = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine.geothermalAt(-48)
        assertTrue(geoDeep.rockTemperatureK > geoShallow.rockTemperatureK + 20.0)
        assertTrue(geoDeep.lithostaticPressureMPa > geoShallow.lithostaticPressureMPa * 3.0)

        // 10. Musculoskeletal biomechanics (leg/arm/spine sprains & fractures) + tetanus tremor & opisthotonus
        val mildFall = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateFallImpact(1.5, 75.0, 0.85)
        val mediumFall = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateFallImpact(4.0, 85.0, 0.85)
        val highFall = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateFallImpact(10.0, 85.0, 0.85)
        val ricketsFall = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateFallImpact(4.0, 85.0, 0.1)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.HEALTHY, mildFall.legInjury)
        assertTrue(mediumFall.legInjury != io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.HEALTHY)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.FRACTURED, highFall.legInjury)
        assertTrue(ricketsFall.legInjury.ordinal >= mediumFall.legInjury.ordinal)

        val healthyNeuro = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateNeuromuscularState(
            0.0, io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.HEALTHY,
            io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.HEALTHY, 4.5,
        )
        val tetanusSpasm = io.github.antonovichkorp.chemmod.core.physics.TraumaAndBiomechanicsEngine.evaluateNeuromuscularState(
            0.85, io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.HEALTHY,
            io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade.HEALTHY, 4.5,
        )
        assertEquals(0.0, healthyNeuro.handTremorDegrees)
        assertTrue(tetanusSpasm.activeSpasm && tetanusSpasm.handTremorDegrees > 1.0 && tetanusSpasm.spinalArchDegrees > 10.0)

        // 11. Thermoregulation (bare skin = 0 clo -> hypothermia & frostbite), thermal/chemical burns, clothing acid corrosion, 3D specular reflection
        val nakedCold = io.github.antonovichkorp.chemmod.core.physics.ThermoregulationAndBurnsEngine.stepThermoregulation(
            36.6, -20.0, 0.0, isWet = true, windSpeedMps = 6.0, metabolicWatts = 100.0, dtSeconds = 60.0,
        )
        val clothedCold = io.github.antonovichkorp.chemmod.core.physics.ThermoregulationAndBurnsEngine.stepThermoregulation(
            36.6, -20.0, 2.5, isWet = false, windSpeedMps = 6.0, metabolicWatts = 100.0, dtSeconds = 60.0,
        )
        assertTrue(nakedCold.isBareSkin && !clothedCold.isBareSkin)
        assertTrue(nakedCold.nextCoreTempC < clothedCold.nextCoreTempC)
        assertTrue(nakedCold.frostbiteDegree.level >= 2)

        val lavaBurn = io.github.antonovichkorp.chemmod.core.physics.ThermoregulationAndBurnsEngine.evaluateThermalBurn(1000.0, 1.0, 0.0)
        assertEquals(io.github.antonovichkorp.chemmod.core.physics.BurnDegree.THIRD_DEGREE, lavaBurn)

        val h2so4 = Molecule.fromSMILESlike("O=S(=O)(O)O")
        val jacketCorrosion = io.github.antonovichkorp.chemmod.core.physics.ThermoregulationAndBurnsEngine.evaluateChemicalBurnAndCorrosion(
            h2so4, 1.5, io.github.antonovichkorp.chemmod.core.physics.ClothingMaterialKind.CLOTH_OR_WOOL, 50,
        )
        assertTrue(jacketCorrosion.clothingDamagePoints > 0 && jacketCorrosion.penetratedClothing && jacketCorrosion.skinBurnDegree.level >= 2)

        // 3D specular reflection: ray at 45° onto Y-normal mirror reflects cleanly with r = (0.707, +0.707, 0)
        val mirrorHit = io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine.evaluateSpecularReflection(
            1.0, -1.0, 0.0, 0.0, 1.0, 0.0, 0.95, 1.0,
        )
        assertTrue(mirrorHit.reflectedY > 0.65 && mirrorHit.incidenceAngleDeg in 44.0..46.0 && mirrorHit.fresnelReflectance > 0.94)
        val glassNormal = io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine.evaluateSpecularReflection(
            0.0, -1.0, 0.0, 0.0, 1.0, 0.0, 0.04, 1.0,
        )
        val glassGrazing = io.github.antonovichkorp.chemmod.core.physics.WaveOpticsAndLaserEngine.evaluateSpecularReflection(
            10.0, -0.5, 0.0, 0.0, 1.0, 0.0, 0.04, 1.0,
        )
        assertTrue(glassGrazing.fresnelReflectance > glassNormal.fresnelReflectance * 10.0)

        // 12. Full Strunz mineral classes (silicates, phosphates, borates, tungstates, double sulfides, etc.)
        val strunzFamilies = mutableSetOf<String>()
        val strunzFormulas = mutableSetOf<String>()
        for (px in 0 until 80) {
            for (y in listOf(-32, 8, 40)) {
                val p = io.github.antonovichkorp.chemmod.core.periodic.ProceduralMineralogyEngine.veinProvinceAt(px * 48, y, px * 96, 1337L)
                listOf(p.primary, p.secondary, p.between, p.sporadic).forEach { s ->
                    assertTrue(s.molecule.validate().isEmpty(), "Strunz mineral ${s.molecule.formula()} must validate")
                    strunzFamilies += s.mineralFamily
                    strunzFormulas += s.molecule.formula()
                }
            }
        }
        assertTrue(strunzFamilies.size >= 10, "Expected >= 10 Strunz mineral families, got $strunzFamilies")
        assertTrue(strunzFormulas.size >= 70, "Expected >= 70 distinct Strunz mineral formulas, got ${strunzFormulas.size}")

        // 13. Roy Plunkett 1938 Teflon effect: pressurized C2F4 monomer in steel cylinder polymerizes into solid PTFE (gas vanishes, mass conserved!)
        val tfe = Molecule.fromSMILESlike("FC(F)=C(F)F")
        val n2 = Molecule.fromSMILESlike("N#N")
        val ptfeTank = io.github.antonovichkorp.chemmod.core.chemistry.PolymerScienceEngine.evaluateSpontaneousVesselPolymerization(
            tfe, molesInVessel = 5.0, pressurePascals = 250_000.0, temperatureKelvin = 298.15, ironWallCatalyst = true,
        )
        val n2Tank = io.github.antonovichkorp.chemmod.core.chemistry.PolymerScienceEngine.evaluateSpontaneousVesselPolymerization(
            n2, molesInVessel = 5.0, pressurePascals = 250_000.0, temperatureKelvin = 298.15, ironWallCatalyst = true,
        )
        assertTrue(ptfeTank.occurred && ptfeTank.remainingGasMoles == 0.0 && ptfeTank.gasPressureDropFraction == 1.0)
        assertTrue(ptfeTank.polymerMassGrams > 495.0 && ptfeTank.polymerProperties?.polymerClass == io.github.antonovichkorp.chemmod.core.chemistry.PolymerClass.FLUOROPOLYMER)
        assertFalse(n2Tank.occurred)

        // 14. Aqueous ionic exchange (metathesis precipitation) + Coordination complexes (Ligand Field Theory)
        val agno3 = Molecule.fromSMILESlike("[Ag+].[O-][N+](=O)[O-]")
        val nacl = Molecule.fromSMILESlike("[Na+].[Cl-]")
        val kno3 = Molecule.fromSMILESlike("[K+].[O-][N+](=O)[O-]")
        val agclMeta = io.github.antonovichkorp.chemmod.core.chemistry.IonicMetathesisAndComplexEngine.evaluateIonicMetathesis(agno3, nacl)
        val noMeta = io.github.antonovichkorp.chemmod.core.chemistry.IonicMetathesisAndComplexEngine.evaluateIonicMetathesis(nacl, kno3)
        assertNotNull(agclMeta)
        assertTrue(agclMeta.occurs && agclMeta.precipitateFormula == "AgCl")
        assertEquals(null, noMeta)

        val cuso4 = Molecule.fromSMILESlike("[Cu+2].[O-]S(=O)(=O)[O-]")
        val nh3 = Molecule.fromSMILESlike("N")
        val schweizer = io.github.antonovichkorp.chemmod.core.chemistry.IonicMetathesisAndComplexEngine.evaluateComplexFormation(cuso4, nh3)
        assertNotNull(schweizer)
        assertTrue(schweizer.forms && schweizer.coordinationNumber == 4 && schweizer.complexFormula == "[Cu(NH3)4]")

        // 15. Glassblowing VFT viscosity & thermal shock resistance (soda-lime vs borosilicate vs fused quartz)
        val coldGlass = io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine.evaluateGlassblowing(
            io.github.antonovichkorp.chemmod.core.physics.GlassType.BOROSILICATE, 650.0,
        )
        val workableBoro = io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine.evaluateGlassblowing(
            io.github.antonovichkorp.chemmod.core.physics.GlassType.BOROSILICATE, 1380.0,
        )
        val workableSoda = io.github.antonovichkorp.chemmod.core.physics.GlassblowingEngine.evaluateGlassblowing(
            io.github.antonovichkorp.chemmod.core.physics.GlassType.SODA_LIME, 1180.0,
        )
        assertFalse(coldGlass.isWorkable)
        assertTrue(workableBoro.isWorkable && workableSoda.isWorkable)
        assertTrue(workableBoro.maxThermalShockDeltaK > workableSoda.maxThermalShockDeltaK * 2.5)
    }
}
