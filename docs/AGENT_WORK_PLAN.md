# ChemMod Agent Work Plan

## Repository Status (as of 15.11.2026)
- Development branch: `arena/bb7eef66-chemmod`
- PRs #1–#3 merged into `main`; latest confirmed milestone: PR #3
- No tagged GitHub release yet
- Branch `4.7 Metal Oxidation`: successful Gradle build, 492 passing core tests, PR/merge into `main` NOT confirmed
- Core `core`: ~73 files, ~56 test files
- `M4` done: `WorldGasField` (sparse `4³`), `O2 < 19.5%` warning, `/chem gas release` / `/chem gas inspect` commands, `kinetic_gas_exhaust` on Create shaft

## What to Study Before Coding (mandatory)

### 1. Repository documents (read in full)
- `docs\ПЛАН-CHEMMOD-ПОЛНЫЙ-2026-11-01.md` — this master plan (Constitution, MASTER-TODO, point specifications, execution contract)
- `docs\architecture.md` — architectural boundary, World-Tech Manifesto
- `docs\adr\0003-physical-equipment-and-food-processing.md` — physical equipment placement, independent food chemistry
- `docs\adr\0001-canonical-material-authority.md` — molecular graph owns molecular identity
- `docs\adr\0004-gas-field-precedes-radiation.md` — gas field carries radiation sources
- `docs\adr\0005-geometry-derived-configuration-in-graph.md` — geometry derived, configuration in graph
- `docs\testing\apparatus-thermal-inertia.md` — laboratory apparatus thermal inertia

### 2. Core source code (study structure)
- `core\src\main\kotlin\io\github\antonovichkorp\chemmod\core\chemistry\FunctionalGroups.kt` — functional group derivation from molecular graph
- `core\src\main\kotlin\io\github\antonovichkorp\chemmod\core\gas\GasToxicity.kt` — base gas toxicity mechanism model
- `core\src\main\kotlin\io\github\antonovichkorp\chemmod\core\gas\GasExposure.kt` — dose accumulation model (C×t)
- Classes `WorldGasField`, `ClosedVessel`, `gas_tank` — gas field and vessels

### 3. Physical principles (from references, mandatory to implement)
- **Thermodynamics:** first law $Q = \Delta U + A_{\text{gas}}$; $\Delta U(T)$ for monatomic gas; work = area under $P(V)$; adiabat $Q=0$
- **Thermonuclear fusion:** tokamak, Lawson criterion, $Q$ balance, passive safety
- **DDR memory:** SDR→DDR, prefetch (2/4/8/16), area/power/circuitry tradeoffs

### 4. User's modpack (for environment understanding)
- Path: `C:\Users\Рич\AppData\Roaming\PrismLauncher\instances\1.21.1(1)\minecraft\mods`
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

### Phase 4 — complete M4 (gas system)
| Point | What to do | Acceptance criteria |
|---|---|---|
| 4.1 | Gas exposure + toxidromes + organoleptics | Cl₂ deals damage, N₂ doesn't; lung edema depends on mobility; smell from graph |
| 4.2 | Consumable gas mask filter | Capacity in moles, saturation = protection 0 |
| 4.3 | H₂ explosion | LEL/UEL, balance 2H₂+O₂→2H₂O |
| 4.4 | Graphical ClosedVessel identity | Isomers, save migration |
| 4.5 | Decompression + valve | Pressure threshold, release into field |
| 4.6 | Ventilation and scrubbers | Directed flow, absorption of specific substances |
| 4.7 | Metal oxidation | Fe/Al/Cu by cell environment + temperature, no fixed recipes |
| 4.8 | G3 profiling | 200 leaks < 2 ms/tick, Spark profile |

### Phase 5 — M5 (sidecar and bridges)
| Point | What to do |
|---|---|
| 5.1 | Go sidecar: retrosynthesis BFS/A*, protocol, failure isolation |
| 5.2 | Last-step heuristic (offline fallback) |
| 5.3 | "How to get X?" button (B2) |
| 5.4 | Mekanism bridge (E1) |
| 5.5 | GT bridge (E3) |
| 5.6 | KubeJS hooks (E2) |

### Phase 6 — M6 (radiation)
| Point | What to do |
|---|---|
| 6.1 | Nuclides (Z, A, mass, T½), Th-232 chain |
| 6.2 | Secular equilibrium |
| 6.3 | Dosimeter D1, radiation sickness |
| 6.4 | α/β/γ/n runs, shielding |
| 6.5 | Radon Rn-220 |
| 6.6 | Container matrix (HF vs glass/PE/PTFE) |
| 6.7 | Contaminated items and chunks, decontamination |

### Phase 7 — M7 (sensors, telemetry, designer)
| Point | What to do |
|---|---|
| 7.1 | Read-only field API (gasField, radField, thermalField) |
| 7.2 | TelemetryChannel publish/subscribe |
| 7.3 | Composition/temperature/radiation sensors |
| 7.4 | Molecule designer (B3) |
| 7.5 | Discovery registry and name generation |

### Phase 8 — world layers
| Point | What to do |
|---|---|
| 8.1 | Water (fresh/salty/dirty/contaminated), purification |
| 8.2 | Climate: body temperature, contact injuries, PPE, microbiology |
| 8.3 | Food: macros/micros, deficiencies, preservation, spoilage |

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
Repository initialized: `C:\Projects\chemmod/.git`. Remote origin: `https://github.com/antonovichkorp1985-maker/chemmod`. Development branch: `arena/bb7eef66-chemmod`. Agent commits and pushes per execution contract (section 6 of the plan).
