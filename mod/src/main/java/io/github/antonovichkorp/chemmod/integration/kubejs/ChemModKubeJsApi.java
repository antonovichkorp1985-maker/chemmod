package io.github.antonovichkorp.chemmod.integration.kubejs;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.bridge.PropertyModification;
import io.github.antonovichkorp.chemmod.core.bridge.ScriptedChemistryRegistry;
import io.github.antonovichkorp.chemmod.core.bridge.ScriptedSubstance;
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRule;
import net.neoforged.fml.ModList;

import java.util.List;

/**
 * 5.6 (E2) Optional KubeJS bridge API targeting KubeJS 2101.7.1-build.181 (Minecraft 1.21.1).
 *
 * <p>Exposed directly to Rhino server_scripts via:
 * {@code const ChemMod = Java.loadClass('io.github.antonovichkorp.chemmod.integration.kubejs.ChemModKubeJsApi')}
 * Zero compile-time dependency on KubeJS: ChemMod compiles and runs completely standalone.
 */
public final class ChemModKubeJsApi {
    public static final String KUBEJS_MOD_ID = "kubejs";

    public static boolean isKubeJsLoaded() {
        return ModList.get().isLoaded(KUBEJS_MOD_ID);
    }

    /** Register a custom molecular substance validated by ChemMod's molecular graph engine. */
    public static ScriptedSubstance registerSubstance(String id, String smiles, String nameEn, String nameRu) {
        return ScriptedChemistryRegistry.registerSubstance(id, smiles, nameEn, nameRu);
    }

    /** Register a custom bond-order reaction rule (e.g. hydrogenation / dehydrogenation). */
    public static ReactionRule registerBondOrderReaction(
        String id,
        String firstElement,
        String secondElement,
        int fromOrder,
        int toOrder,
        List<String> coReactantSmiles,
        List<String> productSmiles,
        Double minTempKelvin
    ) {
        return ScriptedChemistryRegistry.registerBondOrderReaction(
            id, firstElement, secondElement, fromOrder, toOrder,
            coReactantSmiles, productSmiles, minTempKelvin,
            "reaction.chemmod.unnamed", "reaction.chemmod.unnamed.description"
        );
    }

    /** Register a custom bond-addition reaction rule (e.g. HBr addition across C=C). */
    public static ReactionRule registerBondAdditionReaction(
        String id,
        String firstElement,
        String secondElement,
        int fromOrder,
        int toOrder,
        String attachElement,
        String coReactantSmiles,
        Double minTempKelvin
    ) {
        return ScriptedChemistryRegistry.registerBondAdditionReaction(
            id, firstElement, secondElement, fromOrder, toOrder,
            attachElement, coReactantSmiles, minTempKelvin,
            "reaction.chemmod.unnamed", "reaction.chemmod.unnamed.description"
        );
    }

    /** Modify a numeric physical or material-barrier property for a molecule or registered ID. */
    public static PropertyModification modifyProperty(String smilesOrId, String propertyName, double value) {
        return ScriptedChemistryRegistry.modifyProperty(smilesOrId, propertyName, value);
    }

    /** Query a script-modified property override for a molecule, or null if unmodified. */
    public static Double getPropertyOverride(Molecule molecule, String propertyName) {
        return ScriptedChemistryRegistry.propertyOverride(molecule, propertyName);
    }

    /** Clear all scripted overlays (invoked automatically on datapack / server_scripts reload). */
    public static void clearOverrides() {
        ScriptedChemistryRegistry.clear();
    }

    private ChemModKubeJsApi() {}
}
