// ChemMod KubeJS 2101.7.1-build.181 (MC 1.21.1 / NeoForge) server_scripts example (plan 5.6 / E2)
// Place in: kubejs/server_scripts/chemmod_example.js
// Run `/kubejs reload server_scripts` — reloads cleanly with zero ERRORs.

const ChemMod = Java.loadClass('io.github.antonovichkorp.chemmod.integration.kubejs.ChemModKubeJsApi')

ServerEvents.loaded(() => {
    ChemMod.clearOverrides()

    // 1. registerSubstance(id, smiles, nameEn, nameRu)
    // Validates molecular graph (valence, bonds, canonical key).
    ChemMod.registerSubstance(
        'kubejs:bromoethane',
        'CCBr',
        'Bromoethane',
        'Бромэтан'
    )

    // 2. registerReaction (bond addition: alkene + HBr -> bromoalkane)
    // Atom balance is enforced automatically by ChemMod's ReactionEngine.
    ChemMod.registerBondAdditionReaction(
        'kubejs:alkene_hydrobromination',
        'C', 'C',
        2, 1,
        'Br',
        'Br',
        293.15
    )

    // 3. modifyProperty(smilesOrId, propertyName, value)
    // Auditable override by canonical key (works for physical and PPE material properties).
    ChemMod.modifyProperty('kubejs:bromoethane', 'boilingPointC', 38.4)
    ChemMod.modifyProperty('CC', 'materialBarrier.maxTempK', 380.0)
})
