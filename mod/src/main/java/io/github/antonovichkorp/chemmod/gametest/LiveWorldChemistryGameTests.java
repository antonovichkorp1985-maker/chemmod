package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.chemistry.AcidBaseEngine;
import io.github.antonovichkorp.chemmod.core.chemistry.CompatibilitySeverity;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterial;
import io.github.antonovichkorp.chemmod.core.chemistry.VesselMaterialCompatibilityEngine;
import io.github.antonovichkorp.chemmod.core.physics.HeatTransferEngine;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceEngine;
import io.github.antonovichkorp.chemmod.core.physics.LuminescenceMechanism;
import io.github.antonovichkorp.chemmod.core.periodic.LiveInorganicReaction;
import io.github.antonovichkorp.chemmod.core.periodic.OrbitalBlock;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicInorganicEngine;
import io.github.antonovichkorp.chemmod.core.periodic.PeriodicLaw;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityAssessment;
import io.github.antonovichkorp.chemmod.core.radiation.NuclearStabilityModel;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.world.WorldChemistryEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.Map;

/**
 * Live world chemistry GameTests: alkali metal + water (Na -> H2 + blast) and live H2 + O2
 * gas-cloud detonation (2 H2 + O2 -> 2 H2O).
 */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LiveWorldChemistryGameTests {

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void sodiumInWaterReactsExothermicallyAndEvolvesHydrogen(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(new BlockPos(2, 2, 2));

        Molecule sodium = Molecule.Companion.fromSMILESlike("[Na]");
        LiveInorganicReaction reaction = PeriodicInorganicEngine.reactWithWater(sodium, 2.0, 298.15);
        if (reaction == null || reaction.getExplosionPower() <= 0.0F) {
            helper.fail("Expected sodium + water to produce an exothermic explosive reaction");
            return;
        }

        WorldChemistryEvents.executeLiveWaterReaction(
            helper.getLevel(), pos, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, reaction
        );

        Molecule h2 = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule h2o = Molecule.Companion.fromSMILESlike("O");
        double h2Moles = gas.molesAt(pos, h2);
        double h2oMoles = gas.molesAt(pos, h2o);
        gas.field().removeMoles(gas.cellOf(pos), h2, h2Moles);
        gas.field().removeMoles(gas.cellOf(pos), h2o, h2oMoles);
        if (h2Moles <= 0.0 && h2oMoles <= 0.0) {
            helper.fail("Expected sodium + water to evolve H2 (or burn it to H2O steam) in WorldGasField");
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void hydrogenAndOxygenCloudDetonatesLiveIntoWaterVapor(GameTestHelper helper) {
        WorldGasField gas = helper.getLevel().getData(ChemAttachments.GAS_FIELD.get());
        BlockPos pos = helper.absolutePos(new BlockPos(3, 2, 3)).above(24);

        Molecule h2 = Molecule.Companion.fromSMILESlike("[H][H]");
        Molecule o2 = Molecule.Companion.fromSMILESlike("O=O");
        Molecule h2o = Molecule.Companion.fromSMILESlike("O");

        gas.releaseMolecules(pos, Map.of(h2, 4.0, o2, 2.0));
        boolean exploded = WorldChemistryEvents.checkAndExplodeCell(helper.getLevel(), gas, pos);
        double steamAfter = gas.molesAt(pos, h2o);
        gas.field().removeMoles(gas.cellOf(pos), h2o, steamAfter);

        if (!exploded) {
            helper.fail("Expected ignitable H2 + O2 cloud to detonate live");
            return;
        }
        if (steamAfter < 3.9) {
            helper.fail("Expected 2 H2 + O2 -> 2 H2O stoichiometry (~4.0 mol H2O), got " + steamAfter);
            return;
        }
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 40)
    public static void unboundedPeriodicLawAndIslandOfStabilityAndPhWorkInModRuntime(GameTestHelper helper) {
        if (PeriodicInorganicEngine.periodicTableElements().size() < 118) {
            helper.fail("Expected all 118 elements exposed in periodicTableElements()");
            return;
        }
        if (PeriodicLaw.periodOf(126) != 8 || PeriodicLaw.blockOf(126) != OrbitalBlock.G) {
            helper.fail("Expected Z=126 (Unbihexium) in Period 8 g-block");
            return;
        }
        NuclearStabilityAssessment fl298 = NuclearStabilityModel.assess(114, 298);
        if (!fl298.getInIslandOfStability()) {
            helper.fail("Expected Fl-298 (Z=114, N=184) to be inside the Island of Stability");
            return;
        }
        Molecule hcl = Molecule.Companion.fromSMILESlike("Cl");
        double ph = AcidBaseEngine.computeSolutionPh(Map.of(hcl, 0.1));
        if (ph < 0.8 || ph > 1.2) {
            helper.fail("Expected 0.1 M HCl pH ~ 1.0, got " + ph);
            return;
        }
        Molecule hf = Molecule.Companion.fromSMILESlike("F");
        if (VesselMaterialCompatibilityEngine.evaluate(VesselMaterial.BOROSILICATE_GLASS, hf, 298.15).getSeverity() != CompatibilitySeverity.SEVERE_CORROSION) {
            helper.fail("Expected HF to severely etch borosilicate glass");
            return;
        }
        if (LuminescenceEngine.evaluate(Molecule.Companion.fromSMILESlike("[Ra]"), 293.15).getMechanism() != LuminescenceMechanism.RADIOLUMINESCENCE) {
            helper.fail("Expected Radium to exhibit radioluminescence");
            return;
        }
        if (HeatTransferEngine.stepThermalState(293.15, 293.15, 120.0, 0.008, 12.0, 0.88, 0.0, 6000.0, 1.0).getFinalTempK() <= 330.0) {
            helper.fail("Expected exothermic heat to raise vial temperature");
            return;
        }
        helper.succeed();
    }
}
