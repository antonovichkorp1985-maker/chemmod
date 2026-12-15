# ChemMod Agent Work Plan

## Repository Status (as of 15.12.2026)
- Development branch: `arena/bb7eef66-chemmod`
- PRs #1–#3 merged into `main`; latest confirmed milestone: PR #3
- **Phase 4 (`M4`, 4.1–4.8) — DONE** (commit `432d3e4`): gas exposure + toxidromes + organoleptics, molar gas mask filter, H₂ explosion (LEL/UEL), graph `ClosedVessel` / `gas_tank` + migration, valve/decompression, directed exhaust & selective scrubber, metal oxidation (`Fe`/`Al`/`Cu`), G3 profiling (`docs/profiling/g3-200-leaks-profile.md`).
- **Phase 5 (`M5`, 5.1–5.6) — DONE** (commit `b8fecc7`): Go-sidecar spec + 1:1 Kotlin TCP/Protobuf solver with fault isolation, last-step offline fallback, Reactor "How get?" button (B2) with anti-spoiler, optional Mekanism (≥99.9%) & GregTech (1:1 mol) bridges, KubeJS hooks + example for KubeJS 181.
- **Phase 6 (`M6`, 6.1–6.7) — DONE** (commit `68f40a9`): data-driven nuclides (Th-232 11 rules), analytical Bateman secular equilibrium, dosimetry + ARS stages + gas-mask linkage + Dosimeter HUD, tabular α/β/γ/n shielding (bremsstrahlung + neutron moderation + world block raycast), Rn-220 emanation/ventilation in `WorldGasField`, structural container matrix (`Material × HazardClass × T`, zero ID tables), surface contamination & decontamination.
- **Phase 7 (`M7`, 7.1–7.5) & Phase 8 (8.1–8.3) — DONE** (release candidate `v1.0.2-test.9`, author `ChemistryCat`): read-only `ChemFieldApi` + `docs/API-FIELDS.md`, `TelemetryChannel` with swappable transport, direct field sensors, 2D `MoleculeDesigner` (B3), procedural IUPAC `SystematicNameGenerator`, water quality/purification/brine electrolysis, climate/PPE/contact-burn/tetanus/autoclave model, food chemical composition + scurvy + spoilage kinetics.
- Verified suite: `528` core unit tests, `19` mod unit tests, `116` standalone GameTests, `116` Create 6.0.10 GameTests (all passing).

## What to Study Before Coding (mandatory)

### 1. Repository documents (read in full)
- `docs/ПЛАН-CHEMMOD-ПОЛНЫЙ-2026-11-01.md` — this master plan (Constitution, MASTER-TODO, point specifications, execution contract)
- `docs/architecture.md` — architectural boundary, World-Tech Manifesto
- `docs/adr/0003-physical-equipment-and-food-processing.md` — physical equipment placement, independent food chemistry
- `docs/adr/0001-canonical-material-authority.md` — molecular graph owns molecular identity
- `docs/adr/0004-gas-field-precedes-radiation.md` — gas field carries radiation sources
- `docs/adr/0005-geometry-derived-configuration-in-graph.md` — geometry derived, configuration in graph
- `docs/testing/apparatus-thermal-inertia.md` — laboratory apparatus thermal inertia

### 2. Core source code (study structure)
- `core/src/main/kotlin/io/github/antonovichkorp/chemmod/core/chemistry/FunctionalGroups.kt` — functional group derivation from molecular graph
- `core/src/main/kotlin/io/github/antonovichkorp/chemmod/core/gas/GasToxicity.kt` — base gas toxicity mechanism model
- `core/src/main/kotlin/io/github/antonovichkorp/chemmod/core/gas/GasExposure.kt` — dose accumulation model (C×t)
- Classes `WorldGasField`, `ClosedVessel`, `gas_tank` — gas field and vessels

### 3. Physical principles (from references, mandatory to implement)
- **Thermodynamics:** first law $Q = \Delta U + A_{\text{gas}}$; $\Delta U(T)$ for monatomic gas; work = area under $P(V)$; adiabat $Q=0$
- **Thermonuclear fusion:** tokamak, Lawson criterion, $Q$ balance, passive safety
- **DDR memory:** SDR→DDR, prefetch (2/4/8/16), area/power/circuitry tradeoffs

### 4. User's modpack (for environment understanding)
- Installed: TFC, Create, Aeronautics Plus, GTCEu, PneumaticCraft, HBM, TACZ, KineticEarsTails (KET), Not Enough Animations (NEA), Emotecraft, FirstPerson
- KET — custom ears/tails mod; NEA — action animations, does not bend joints while walking/running

## Work Order (execution contract, section 6)

```
1. Understand the acceptance criterion of the point (section 5 of the plan).
2. Code. No more than 5 files per iteration without agreement.
3. Unit test in core. If the point is visible in-game — GameTest.
4. Build: .\gradlew.bat build
5. Tests: .\gradlew.bat :core:test → "N tested, M failed"
6. Visual check: client via mc-start.ps1 -Headless, mc-ctl.ps1, screenshot,
   COMPRESSION (≤800 px, JPEG q≈70), review, mc-stop.ps1.
7. Commit via explicit paths. Push to arena/bb7eef66-chemmod.
8. In todo: [x] <point> commit <hash>.
9. EVIDENCE (format 6.2) — only if HEAD changed.
10. Immediately proceed to the next point. Do not ask for permission.
```

## Priority points for implementation (from MASTER-TODO)

### Phase 4 — complete M4 (gas system) — DONE (`432d3e4`)
| Point | Status | What to do | Acceptance criteria |
|---|---|---|---|
| 4.1 | [x] | Gas exposure + toxidromes + organoleptics | Cl₂ deals damage, N₂ doesn't; lung edema depends on mobility; smell from graph |
| 4.2 | [x] | Consumable gas mask filter | Capacity in moles, saturation = protection 0 |
| 4.3 | [x] | H₂ explosion | LEL/UEL, balance 2H₂+O₂→2H₂O |
| 4.4 | [x] | Graphical ClosedVessel identity | Isomers, save migration |
| 4.5 | [x] | Decompression + valve | Pressure threshold, release into field |
| 4.6 | [x] | Ventilation and scrubbers | Directed flow, absorption of specific substances |
| 4.7 | [x] | Metal oxidation | Fe/Al/Cu by cell environment + temperature, no fixed recipes |
| 4.8 | [x] | G3 profiling | 200 leaks < 2 ms/tick, profile saved in `docs/profiling/` |

### Phase 5 — M5 (sidecar and bridges) — DONE (`b8fecc7`)
| Point | Status | What to do |
|---|---|---|
| 5.1 | [x] | Go sidecar: retrosynthesis BFS/A*, protocol, failure isolation |
| 5.2 | [x] | Last-step heuristic (offline fallback) |
| 5.3 | [x] | "How to get X?" button (B2) |
| 5.4 | [x] | Mekanism bridge (E1) |
| 5.5 | [x] | GT bridge (E3) |
| 5.6 | [x] | KubeJS hooks (E2) |

### Phase 6 — M6 (radiation & containers) — DONE
| Point | Status | What to do |
|---|---|---|
| 6.1 | [x] | Nuclides (Z, A, mass, T½), Th-232 chain (11 rules from `isotopes.json`) |
| 6.2 | [x] | Analytical secular equilibrium (Bateman equations) |
| 6.3 | [x] | Dosimeter D1, radiation sickness thresholds, respirator linkage, HUD |
| 6.4 | [x] | α/β/γ/n ranges, shielding (`shielding_materials.json`), bremsstrahlung, moderation |
| 6.5 | [x] | Radon Rn-220 emanation & ventilation in `WorldGasField` |
| 6.6 | [x] | Structural container matrix (`Material × HazardClass × T`, HF/fluoroacids vs glass/PE/PTFE) |
| 6.7 | [x] | Contaminated items and chunks, decontamination |

### Phase 7 — M7 (sensors, telemetry, designer) — DONE
| Point | Status | What to do |
|---|---|---|
| 7.1 | [x] | Read-only field API (`gasField`, `radField`, `thermalField`) + `docs/API-FIELDS.md` |
| 7.2 | [x] | `TelemetryChannel` publish/subscribe with swappable transport |
| 7.3 | [x] | Composition/temperature/radiation direct field sensors |
| 7.4 | [x] | 2D Molecule designer (B3) with validation and theoretical property prediction |
| 7.5 | [x] | Immutable discovery registry and procedural IUPAC-lite name generator |

### Phase 8 — world layers — DONE
| Point | Status | What to do |
|---|---|---|
| 8.1 | [x] | Water (fresh/salty/dirty/contaminated), purification, brine electrolysis |
| 8.2 | [x] | Climate: body temperature, contact burns (>60°C), PPE, tetanus/H2O2, autoclave |
| 8.3 | [x] | Food: macros/micros data component, scurvy deficiency, preservation & spoilage |

## Forbidden (section 6.6)
- `git add -A`, `git commit -am`, `git tag`, merge into `main`, push outside `arena/bb7eef66-chemmod`
- Creation of redstone mechanics
- Own "substance → property" tables
- Guesses instead of `NO_MODEL`
- Running client directly via `runClient`
- Deleting other people's assets
- PR #3 into `main`

## Report format to owner (section 7)
- End of phase — summary: points closed, tests before/after, what remains, one screen
- `BLOCKED` — immediately, without attempts to bypass, only allowed formulations (section 6.5)
- `owner decision needed` — one question, 2–3 options, recommendation
- Intermediate "I did X, continue?" not needed

## Important GitHub note
Repository initialized locally. Remote origin: [ChemMod](https://github.com/antonovichkorp1985-maker/chemmod). Development branch: `arena/bb7eef66-chemmod`. Agent commits and pushes per execution contract (section 6 of the plan). No local PC paths disclosed.
