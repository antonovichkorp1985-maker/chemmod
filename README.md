<div align="center">

# 🧪 Fundamental Science

**First-principles physics, chemistry, and materials simulation for Minecraft 1.21.1 (NeoForge)**

[![Language: English](https://img.shields.io/badge/Language-English-2ea44f?style=for-the-badge)](README.md)
[![Язык: Русский](https://img.shields.io/badge/Язык-Русский-0969da?style=for-the-badge)](README.ru.md)

[![CurseForge](https://img.shields.io/badge/CurseForge-Fundamental%20Science-f16436?style=flat-square&logo=curseforge)](https://www.curseforge.com/minecraft/mc-mods/fundamental-science)
[![GitHub Release](https://img.shields.io/github/v/release/antonovichkorp1985-maker/chemmod?style=flat-square&color=blue)](https://github.com/antonovichkorp1985-maker/chemmod/releases/latest)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1%20NeoForge-orange?style=flat-square)](https://neoforged.net/)
[![Discord](https://img.shields.io/badge/Discord-Join%20Community-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/8aaGuc8gt8)
[![X](https://img.shields.io/badge/X-@leonid__vol32981-000000?style=flat-square&logo=x&logoColor=white)](https://x.com/leonid_vol32981)
[![YouTube](https://img.shields.io/badge/YouTube-ChemistryCat-FF0000?style=flat-square&logo=youtube&logoColor=white)](https://www.youtube.com/@chemistrycat08414)

*Author: **ChemistryCat** · Mod ID: `chemmod` · Current Release: **v2.0.0***

</div>

---

## What Is Fundamental Science?

**Fundamental Science** (formerly *ChemMod*) replaces hardcoded Minecraft tech-mod recipes and magic "reactor boxes" with **real physical and chemical laws**.

- **No substance lookup tables** — substances are represented as **molecular graphs** (`MoleculeGraph`), and their properties (boiling/melting points, density, toxicity, optical color, redox potential, HOMO/LUMO, ring strain, acid/base strength, crystal lattice) are computed from elemental and structural properties.
- **No pre-made machines or crafting-table shortcuts** — reactions happen **live in the world**: throw alkali metals into water and watch incandescent molten sparks fly, release volumetric colored gases (`Cl₂`, `NO₂` fox-tail, `Br₂`, `F₂`, `P₄O₁₀`) that drift with real wind (`PMWeather`), etch glass with `F₂`/`HF`, or mix aqueous solutions directly in glass vials for live ionic precipitation and coordination complexes.
- **Pure laws, open engineering** — Fundamental Science provides the physical universe and natural resources (GregTech-style concentrated ore veins, anticlinal oil/gas domes, Strunz crystal-chemistry minerals); the player builds the rest.

---

## Core Simulation Domains (`v2.0.0`)

### 🧬 Chemistry, Materials & Electrochemistry
- **Molecular Graph Engine:** SMILES-like parser, canonicalization, valency & aromaticity (Hückel), stereochemistry, Lewis acids/superacids, reversible equilibria, Arrhenius/Eyring kinetics, catalysis, and exact reaction balancing.
- **Live World Chemistry:** Volumetric translucent gas clouds synced with wind, alkali metal + water explosions with flying incandescent sparks, gas–block reactions (glass etching, metal oxidation, pyrophoric white phosphorus `P₄ → P₄O₁₀`, hypergolic `F₂`), live in-vial aqueous metathesis (`AgCl↓`, `BaSO₄↓`, `PbI₂↓`) and Ligand Field complexes (`[Cu(NH₃)₄]²⁺`, `[Fe(CN)₆]⁴⁻`).
- **Organic Electronics & Polymers:** Graph-derived HOMO/LUMO, radical ions, electrochromism, TADF (OLED), Marcus electron transfer, FRET, charge-transfer complexes, Baeyer & Dewar ring strain, N-vinyl reactivity, pressurized monomer polymerization, and UV/recycling polymer chain scission.
- **Interfacial & Combustion Chemistry:** Young–Laplace capillarity & Jurin rise, Langmuir/BET adsorption, surfactant CMC & emulsions, equivalence ratio, adiabatic flame temperature, Damköhler/Karlovitz blowout, soot inception, thermal Zeldovich NOx, 18.2 MΩ·cm ultrapure water (UPW) Nernst metal leaching, Debye/DLVO coagulation, and Semenov–Hinshelwood chemiluminescence.
- **Solid-State Batteries:** Arrhenius solid ionic conductivity, Butler–Volmer overpotential, Sand's time, Monroe–Newman dendrite growth, electrode volume breathing & stack-pressure contact mechanics, and parabolic SEI growth.

### ⚡ Electrodynamics, Radar, Optics & Quantum
- **Electromagnetism & High Voltage:** Ohm/Kirchhoff networks, eddy currents & Arago magnetic braking, skin depth, Paschen gas breakdown, Ayrton electric arcs (6 kV+), Peek corona discharge, short-circuit busbar forces, dielectric polarization/ESD, and **vacuum electronics** (Richardson–Dushman thermionic emission & Child–Langmuir 3/2-power law).
- **Radar, RF & Photonics:** Radio horizon, radar range equation ($1/R^4$), stealth Mie-resonance (L-band), PESA/AESA/MESA beam steering, Doppler MTI, LPI spread-spectrum & Shannon–Hartley capacity, atmospheric H₂O/O₂ attenuation, ionospheric cutoff, passive TDOA, photonic waveguides, Pockels/Kerr nonlinear optics, SHG, Mach–Zehnder modulators, 2/3/4-level laser population inversion & gain saturation, Gaussian beam propagation, CMOS overclocking (Black electromigration), and **space radiation hardening (SEU/SEL/TID/TMR)**.
- **Nuclear, Particle Detectors & Cryo/Vacuum:** Nuclide decay chains, radiation exposure & shielding, dual-phase TPC scintillation/ionization (S1/S2, ER/NR discrimination), muon overburden shielding, solar neutrino fog, Cowan 5σ discovery statistics, 3rd Law cryogenics, Joule–Thomson inversion, BEC / He-4 superfluidity, Doppler laser cooling, Knudsen rarefied gas flow, and multi-stage vacuum pumping.

### 🔥 Aerothermodynamics, Mechanics, Geology & Biology
- **Supersonic, Hypersonic & Thermal:** ISA stratosphere (0–50 km), Mach 3+ stagnation heating & creep, Rankine–Hugoniot shocks, de Laval nozzles, ramjet/Tsiolkovsky propulsion, Sutton–Graves blunt-body heating, porous ceramic TPS, plasma radio blackout, Vieille solid-propellant burn law, elastomer $T_g$ embrittlement, and Seebeck/Peltier/Thomson thermoelectrics ($ZT$).
- **Mechanics, Engines & Porous/Granular Media:** Avrami (JMAK) solid-state allotropy (tin pest, steel quenching), Hall–Petch strengthening, graphene/2D materials, Otto/Diesel cycles & **diesel runaway**, unequal-length exhaust acoustics, Stribeck lubrication & non-Newtonian rheology, hydraulic vapor lock & Joukowsky water hammer, cavitation, gyroscopic precession, Hertz contact, Archard wear, Basquin–Miner/Paris fatigue, Euler buckling, Mohr–Coulomb soil mechanics, Darcy/Ergun porous flow, Reverse Osmosis, Janssen silos, GUM sensor metrology, and Weibull reliability.
- **Geology & Human Physiology:** Strunz crystal-chemistry procedural mineralogy, concentrated tilted ore veins with surface gossan, anticlinal oil/gas domes (`#c:stones` / TerraFirmaCraft compatible), live pathogens/immunity/nutrition, fractures/sprains, client-side tremor & tetanus opisthotonus, bare-skin thermoregulation, frostbite/thermal/chemical burns I–III, and physical acid-burned garment holes.

---

## Installation

1. Install **Minecraft 1.21.1** with **NeoForge 21.1+**.
2. Download `FundamentalScience-2.0.0.jar` from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/fundamental-science) or [GitHub Releases](https://github.com/antonovichkorp1985-maker/chemmod/releases/latest).
3. Place the `.jar` into your `mods/` folder.
4. Optional integrations automatically detected when present: **Create 6.0+**, **TerraFirmaCraft**, **PMWeather**, **GregTech / Mekanism**.

---

## Project Structure & Building from Source

- `core/` — Minecraft-independent Kotlin physics & chemistry simulation engine (**563 unit tests**).
- `mod/` — NeoForge 1.21.1 world, rendering, worldgen, physiology, and integration layer (**78 GameTests**).
- `core-cli/` — Internal CLI for automated core verification.

Requires **JDK 21**:

```bash
./gradlew build
./gradlew :mod:runGameTestServer
```

The built mod jar is output to `mod/build/libs/FundamentalScience-<version>.jar`.

---

## Links & Community

- **CurseForge:** https://www.curseforge.com/minecraft/mc-mods/fundamental-science
- **Discord:** https://discord.gg/8aaGuc8gt8
- **X (Twitter):** https://x.com/leonid_vol32981
- **YouTube:** https://www.youtube.com/@chemistrycat08414
