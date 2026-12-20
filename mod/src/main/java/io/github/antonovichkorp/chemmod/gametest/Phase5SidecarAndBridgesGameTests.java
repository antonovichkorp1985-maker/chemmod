package io.github.antonovichkorp.chemmod.gametest;

import io.github.antonovichkorp.chemmod.ChemMod;
import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.bridge.BridgeRejectionReason;
import io.github.antonovichkorp.chemmod.core.bridge.MekanismConversionResult;
import io.github.antonovichkorp.chemmod.core.bridge.ScriptedChemistryRegistry;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisSidecarClient;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisSidecarServer;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisSolver;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RouteSource;
import io.github.antonovichkorp.chemmod.integration.bridge.OptionalModBridges;
import io.github.antonovichkorp.chemmod.integration.kubejs.ChemModKubeJsApi;
import io.github.antonovichkorp.chemmod.retrosynthesis.RetrosynthesisService;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;

/**
 * World-side GameTests for Phase 5 (M5): retrosynthesis sidecar + offline fallback + anti-spoiler,
 * optional Mekanism/GregTech bridges without external mods, and KubeJS hooks.
 */
@GameTestHolder(ChemMod.MOD_ID)
@PrefixGameTestTemplate(false)
public class Phase5SidecarAndBridgesGameTests {

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void retrosynthesisServiceFallsBackCleanlyWhenSidecarIsDeadAndRespectsCache(GameTestHelper helper) {
        RetrosynthesisService service = RetrosynthesisService.getInstance();
        Molecule acetaldehyde = Molecule.Companion.fromSMILESlike("CC=O");
        Molecule oxygen = Molecule.Companion.fromSMILESlike("O=O");
        Molecule aceticAcid = Molecule.Companion.fromSMILESlike("CC(=O)O");

        // Start a sidecar on an ephemeral port, then kill it to simulate sidecar crash
        RetrosynthesisSolver solver = new RetrosynthesisSolver();
        int deadPort;
        try (RetrosynthesisSidecarServer server = new RetrosynthesisSidecarServer(solver, 0)) {
            deadPort = server.getLocalPort();
        }
        service.setAntiSpoilerEnabled(true);
        service.configureClient(new RetrosynthesisSidecarClient("127.0.0.1", deadPort, 100, 500, solver));

        long t0 = System.nanoTime();
        var fallback = service.query(aceticAcid, List.of(acetaldehyde, oxygen));
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        helper.assertTrue(fallback.getHasRoute(), "offline fallback did not find 1-step route to acetic acid");
        helper.assertTrue(fallback.getSimplified(), "offline fallback route was not marked simplified");
        helper.assertTrue(fallback.getSource() == RouteSource.OFFLINE_FALLBACK, "expected OFFLINE_FALLBACK source");
        helper.assertTrue(elapsedMs < 2000L, "fallback response exceeded 2 seconds: " + elapsedMs + " ms");

        // Second call must hit the cache instantaneously
        var cached = service.query(aceticAcid, List.of(acetaldehyde, oxygen));
        helper.assertTrue(cached.getSource() == RouteSource.CACHE, "second query did not come from cache");
        helper.assertTrue(!service.formatTooltip(aceticAcid, cached).isEmpty(), "formatted tooltip was empty");

        service.clearCache();
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void optionalMekanismAndGregTechBridgesWorkWithoutExternalModsInstalled(GameTestHelper helper) {
        Molecule nh3 = Molecule.Companion.fromSMILESlike("N");
        Molecule h2o = Molecule.Companion.fromSMILESlike("O");
        Molecule ethanol = Molecule.Companion.fromSMILESlike("CCO");

        // 5.4 Mekanism: 99.9% accepted, 95% rejected, mixture rejected
        var ok = OptionalModBridges.convertToMekanism(nh3, 1.0, 0.999, null);
        helper.assertTrue(ok instanceof MekanismConversionResult.Accepted, "99.9% NH3 should convert");
        var impure = OptionalModBridges.convertToMekanism(nh3, 1.0, 0.95, null);
        helper.assertTrue(impure instanceof MekanismConversionResult.Rejected r
                && r.getReason() == BridgeRejectionReason.PURITY_TOO_LOW,
            "95% NH3 must be rejected by Mekanism bridge");
        var mix = OptionalModBridges.convertMixtureToMekanism(Map.of(h2o, 1.0, ethanol, 1.0), null);
        helper.assertTrue(mix instanceof MekanismConversionResult.Rejected r
                && r.getReason() == BridgeRejectionReason.MIXTURE_NOT_SUPPORTED,
            "mixture must be rejected by Mekanism bridge");

        // 5.5 GregTech: 1 mol NH3 = 1 mol NH3 both directions
        var fromGt = OptionalModBridges.fromGregTech(nh3, 1.0);
        var toGt = OptionalModBridges.toGregTech(fromGt.getMolecule(), fromGt.getMoles());
        helper.assertTrue(Math.abs(toGt.getMoles() - 1.0) < 1e-12, "GT bridge did not preserve 1 mol NH3");
        helper.succeed();
    }

    @GameTest(template = "chemical_reactor_batch", timeoutTicks = 60)
    public static void kubeJsBridgeRegistersSubstanceReactionAndPropertyWithoutErrors(GameTestHelper helper) {
        ChemModKubeJsApi.clearOverrides();
        var sub = ChemModKubeJsApi.registerSubstance("kubejs:bromoethane", "CCBr", "Bromoethane", "Бромэтан");
        ChemModKubeJsApi.registerBondAdditionReaction(
            "kubejs:alkene_hydrobromination", "C", "C", 2, 1, "Br", "Br", 293.15);
        ChemModKubeJsApi.modifyProperty("kubejs:bromoethane", "boilingPointC", 38.4);

        helper.assertTrue("C2H5Br".equals(sub.getFormula()), "registered substance formula mismatch");
        helper.assertTrue(Double.valueOf(38.4).equals(ChemModKubeJsApi.getPropertyOverride(sub.getMolecule(), "boilingPointC")),
            "property override not stored");
        helper.assertTrue(ScriptedChemistryRegistry.activeRuleSet().getRules().size() > 0,
            "active rule set missing scripted reaction");

        ChemModKubeJsApi.clearOverrides();
        helper.succeed();
    }
}
