# G3 Gas Field Profiling Report — 200 Active Leaks (Plan 4.8)

**Date:** 2026-12-14  
**Branch:** `arena/bb7eef66-chemmod`  
**Target budget:** `< 2.0 ms/tick` for 200 active gas leaks (plan §4.8 / G3).  
**Constraint:** Under load, throttle far-LOD update frequency rather than coarsening the active `4³` zone to `16³`.

## Scenario

200 continuous gas leaks (4 molecular species: `Cl2`, `H2`, `CO2`, `NH3`, 0.25 mol/s each) distributed across three spatial bands relative to a player at `(0, 64, 0)`:
- **Active zone (≤ 64 m, `4³` full-rate 1 Hz):** 40 leaks
- **Mid-range zone (64–128 m, `4³` 1/4 step frequency):** 80 leaks
- **Far-LOD zone (> 128 m, `4³` 1/16 step frequency):** 80 leaks

Gas steps execute once per simulated second (every 20 Minecraft ticks), so amortized cost per tick is `stepMs / 20`.

## Before vs After Measurements

Measured via reproducible benchmark `GasFieldG3ProfilingTest` (Temurin JDK 21, 10 warmup steps + 30–32 timed steps):

| Configuration | Occupied Cells | Avg Step (ms / 1 s step) | Amortized ms / tick | Work Units | Status |
|---|---:|---:|---:|---:|---|
| **Before optimization** (unthrottled, O(S×C) `allSpecies`, no frontier guard, duplicate world block scan) | 23,243 | 64.136 ms | **3.2068 ms/tick** | 8,423,620 | ❌ Exceeds 2.0 ms/tick |
| **After optimization (full-rate, no LOD throttling)** | 16,400 | 37.489 ms | **1.8745 ms/tick** | 2,315,338 | ✅ < 2.0 ms/tick |
| **After optimization + Far-LOD frequency throttling** (active zone stays `4³` every step) | 4,683 | 5.523 ms | **0.2762 ms/tick** | 204,377 | ✅ **11.6× faster**, < 0.28 ms/tick |

## Applied Optimizations

1. **`GasField.allSpecies()` O(S×C) → O(C):** replaced repeated `molesOfSpecies()` full-grid rescans per species with a single-pass accumulator.
2. **Mass-conserving diffusion frontier guard (`DIFFUSION_FRONTIER_MOLES = 1e-5` mol):** cells below 10 µmol do not spawn new sub-nanomole empty-neighbor shells while retaining exact mass conservation (zero gas deleted or created) and continuing to exchange with already-occupied neighbors.
3. **No-op pass elision:** `GasField.advance()` skips `filter()` and `source()` passes when default no-op callbacks are passed, and pre-sizes delta `HashMap`s.
4. **Single-pass world cell feature scan (`WorldGasField.scanCellFeatures`):** eliminated the duplicate 64-block/cell scan that previously ran separately in `applyDirectionalExhaust()`, cutting world block lookups by 50% and fixing double-movement of `mol:` keys.
5. **Distance-based Far-LOD step throttling (`WorldGasField.selectActiveCellsForStep` + `GasField.advance(..., cellStepPredicate)`):**
   - Active zone (≤ 64 m from nearest player): always `4³`, 100% step frequency (every 20 ticks).
   - Mid-range (64–128 m): `4³`, 1/4 step frequency.
   - Far zone (> 128 m): `4³`, 1/16 step frequency.
   - Verified mass conservation (`|totalAfter - totalBefore| < 1e-6`) under throttling.

## World-Side Verification & Spark Note

- `WorldGasFieldGameTests.twoHundredActiveLeaksStayWithinTwoMillisecondTickBudget` verifies the `< 2.0 ms/tick` budget on a real `ServerLevel` inside the NeoForge GameTest harness using `WorldGasField.lastAdvanceNanos()`.
- Full real-pack Spark profiler capture (`/spark profiler --timeout 60`) remains part of the owner's live modpack acceptance run per `AGENTS.md` ("CI green is not acceptance").
