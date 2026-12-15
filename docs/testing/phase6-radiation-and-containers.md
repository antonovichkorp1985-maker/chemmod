# Phase 6 (M6) — Radiation, Radon, Structural Containers & Contamination

**Date:** 2026-12-15
**Branch:** `arena/bb7eef66-chemmod`

## Scope Covered (6.1–6.7)

1. **6.1 Nuclides & Th-232 Chain:**
   - `IsotopeData` (`chemmod/isotopes.json`) is the single data authority for nuclides `(Z, A, T½, branches)` and is resolved dynamically in `RadiationNuclides.java` (`IsotopeData.bundled()`).
   - Verified: 11 radioactive rules in the Th-232 chain, exact A/Z conservation on every branch, and half-lives read strictly from JSON data (custom JSON override halves activity when `T½` doubles).

2. **6.2 Analytical Secular Equilibrium:**
   - Implemented exact Bateman analytical path summation `DecayNetwork.chainActivitiesAt(root, initialNuclei, elapsedSeconds)` over arbitrary acyclic branching decay networks (zero step-by-step decay simulation).
   - Verified: at `t = 10 * T½(Th-232)`, all 11 radioactive chain members satisfy `A_daughter == A_parent * branchFraction` within `1e-6` relative error.

3. **6.3 Dosimeter (D1), ARS Thresholds & Gas Mask Linkage:**
   - Data-driven `chemmod/radiation/dose_model.json` + `RadiationDoseModel` defines external/inhalation weights, respirator inhalation attenuation (`98%`), biological recovery, and acute radiation sickness stages (`NONE`, `MILD`, `MODERATE`, `SEVERE`, `CRITICAL`, `LETHAL`).
   - World attachments: `ChemAttachments.RADIATION_FIELD` (`WorldRadiationField`) and `ChemAttachments.RADIATION_DOSE` (`EntityRadiationDose`).
   - Linkage with 4.2: wearing `GasMaskItem` with a non-saturated `RespiratorFilterItem` cuts airborne radon inhalation dose and consumes filter micromoles; saturated/missing filter gives zero attenuation.
   - Client HUD: `DosimeterHudOverlay` registered on `RegisterGuiLayersEvent` displays live shielded dose rate (`µSv/h`), accumulated dose (`mSv`), and ARS stage while holding `DosimeterItem`.

4. **6.4 Ranges & Shielding:**
   - Data-driven `chemmod/radiation/shielding_materials.json` + `ShieldingMaterialCatalog` (`air`, `paper`, `wood`, `polyethylene`, `water`, `graphite`, `glass`, `concrete`, `iron`, `lead`).
   - α stops completely in `0.01 cm` paper; β produces secondary bremsstrahlung γ in high-Z materials (`Z > 20`, e.g. lead) vs `0` in low-Z polyethylene; γ follows exact `I = I₀·exp(−μx)`; fast neutrons are moderated by water/graphite/polyethylene, boosting capture.
   - World raycast in `WorldRadiationField.collectShieldingLayers(...)` traverses blocks between source and target.

5. **6.5 Radon-220 (D2):**
   - `RadonEmanationModel` injects heavy monatomic `[Rn]` (`220 g/mol`) into `WorldGasField`, decays it using the `Rn-220` half-life from `IsotopeData` (`55.6 s`), and removes it via active ventilation extraction.
   - Verified: concentration rises in an unventilated mine shaft and stays cleared under ventilation.

6. **6.6 Structural Container Compatibility Matrix (8.1, A4):**
   - Replaced per-substance canonical-key lookup with structural `ContainerMaterial × SubstanceHazardClass × Temperature` evaluation in `ContainerCompatibilityCatalog` + `chemmod/materials/container_compatibility.json` (schema v2).
   - `classifyHazards(Molecule)` derives `FLUORINATED_ACID`, `STRONG_MINERAL_ACID`, `STRONG_ALKALI`, `ORGANIC_SOLVENT`, and `NEUTRAL_AQUEOUS` directly from the molecular graph (including implicit + explicit hydrogens).
   - Verified:
     - `HF` in `GLASS` → `DESTROY` in 30 s and leaks into `WorldGasField`.
     - `HF` in `PTFE` / `POLYETHYLENE` → `COMPATIBLE` indefinitely at room temperature.
     - Overheating `POLYETHYLENE` (`> 353.15 K`) → thermal `DESTROY`.
     - `H₂O` in `GLASS` → `COMPATIBLE`.
     - Novel fluoroacids (`O=S(=O)(O)F`, `FC(F)(F)C(=O)O`) etch `GLASS` by structure **without adding their IDs to any table**.

7. **6.7 Contamination & Decontamination:**
   - `SurfaceContamination` + `DecontaminationMethod` (`WATER_RINSE`, `CHELATING_WASH`, `DISASSEMBLY`) + `ChemComponents.SURFACE_CONTAMINATION`.
   - Contaminated items emit dose while carried and display localized `ru_ru`/`en_us` tooltips; decontamination strips activity and removes the component once clean.

## Verification Suites

- Core unit tests: `Phase6RadiationAndRadonTest` (7 tests) + `ContainerCompatibilityCatalogTest` (5 tests) — total `:core:test` **520/520 passed**.
- Mod unit tests: `:mod:test` **19/19 passed**.
- NeoForge GameTests: `Phase6RadiationAndContainersGameTests` (4 tests) — total **113/113 passed** on both standalone and Create 6.0.10 runtimes.
