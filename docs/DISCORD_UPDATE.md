# ChemMod — Plan of Development (Update 15.11.2026)

## Current Status
- **Branch:** `arena/bb7eef66-chemmod`
- **PRs #1–#3** merged into `main`; latest confirmed milestone: **PR #3**
- No tagged GitHub release yet; project still in development (not a stable release)
- **Branch `4.7 Metal Oxidation`**: successful Gradle build + 492 passing core tests, but PR/merge into `main` is **not confirmed** — not part of current main
- Core: ~73 files, ~56 test files

## What's Already in `main`
- Foundational chemistry core: molecular graphs, formula/structure handling, reaction rules
- Data-driven material and substance catalog
- Graph-based gas reactions integrated with world gas system
- Minecraft-side reactor and gas-equipment features built around chemistry systems

## Next Up — Environmental Metal Oxidation
- Iron rusts in suitable conditions; aluminum forms protective oxide layer; copper develops patina
- Reactions depend on **cell environment and temperature**, not fixed crafting recipes
- Goal: cell environment/temperature-driven reactions, not hardcoded recipes

## Master Plan — Key Horizons
- **M4** (gas system): completed `WorldGasField` sparse 4³, diffusion, buoyancy, cell reactions, `O2 < 19.5%` warning, `/chem gas release/inspect`, kinetic gas exhaust on Create shaft
- **M4 tail**: gas toxicity from structural features, consumable gas mask filters (molar capacity), H₂ explosion LEL/UEL, vessel/graph identity, decompression + pressure relief valve, ventilation + scrubbers, metal oxidation from cell environment, profiling (200 leaks < 2 ms/tick)
- **M5**: Go sidecar (retrosynthesis BFS/A*), "How to get X?" button, Mekanism/GT/KubeJS bridges
- **M6**: Radiation (nuclides Z/A/T½, equilibrium, dosimeter D1, α/β/γ/n shielding, radon Rn-220, container matrix, decontamination)
- **M7**: Sensors, telemetry, molecule designer, discovery registry
- **Phase 8**: World layers (water, climate/body temp, food macros/micros)
- **Z.1**: Silicon semiconductor chain (quartz → MG-Si → trichlorosilane → 9N polysilicon → Czochralski → wafers → doping → PV cells/ISA logic chips), TFC seasonal solar physics
- **Z.2**: §7 (optics, Lawson fusion, He-3, collider) — after M7 and world layers

## Core Principles (Constitution)
1. **No redstone** — drives are pressure/temperature differentials, Create shafts, manual valves
2. **Substance = molecular graph** — no "substance → property" tables; unknown = `NO_MODEL`, never a guess
3. **Properties computed** additively (Joback-lite, bond energies, structural flags); isomers differ by structure, not name
4. **Content = datapack**, not hardcode
5. **Two languages from day one** (`ru_ru` + `en_us`)
6. **Saves via Codecs with version**; old milestone saves open without loss
7. **Pure iron and machine code** — no built-in high-level scripting for in-game computers; only ISA, physical input (punch cards, buses, pins); player writes all software in machine code
8. **ChemMod = engine of fundamental laws and properties, not a content pack** — no hardcoded armor/PPE/food recipes; player synthesizes materials; pack maker binds properties via KubeJS/datapacks

## Referenced Physics Principles (from video refs)
- **Fusion:** tokamak D+T at 100–150M °C, Lawson criterion, neutron heat blanket, passive safety (loss of confinement = instant quench), Q balance
- **Thermodynamics:** first law Q = ΔU + A_gas; internal energy ΔU(T); work = area under P(V); adiabatic Q=0
- **DDR memory:** SDR→DDR, prefetch depth (2/4/8/16), engineering tradeoffs (die area, power, circuitry)

## Repository
- GitHub repo: [ChemMod](https://github.com/antonovichkorp1985-maker/chemmod)
- Branch: `arena/bb7eef66-chemmod`

> GitHub commit/push performed on branch `arena/bb7eef66-chemmod` by the architect agent. No local PC paths disclosed.
