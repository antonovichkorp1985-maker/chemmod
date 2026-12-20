# ChemMod Read-Only Field API (`API-FIELDS`)

**Status:** Stable read-only integration seam (Phase 7 / M7, item 7.1)
**Package:** `io.github.antonovichkorp.chemmod.api`
**Class:** `ChemFieldApi`

This API exposes ChemMod's three world fields strictly **read-only**. Callers (such as
Aeronautics Plus querying atmospheric density $\rho$ and composition, or telemetry sensors)
receive immutable value records and can never mutate field state.

## Signatures

```java
package io.github.antonovichkorp.chemmod.api;

public final class ChemFieldApi {
    public static GasSectionSnapshot gasField(Level level, SectionPos section);
    public static RadiationSectionSnapshot radField(Level level, SectionPos section);
    public static ThermalPointSnapshot thermalField(Level level, BlockPos pos);
}
```

### 1. `gasField(Level level, SectionPos section)`

Returns `GasSectionSnapshot`:

| Field | Type | Units / Meaning |
| --- | --- | --- |
| `section` | `SectionPos` | Queried 16×16×16 chunk section |
| `densityKgPerCubicMetre` | `double` | Total atmospheric + tracked gas density $\rho$ in $\text{kg/m}^3$ |
| `ambientPressurePascals` | `double` | Barometric pressure $P(h)$ in Pa (Earth ISA model) |
| `ambientTemperatureKelvin` | `double` | Baseline ambient temperature $T(h)$ in K |
| `totalTrackedGasMoles` | `double` | Total moles of ChemMod tracked gases in the section |
| `molesByFormula` | `Map<String, Double>` | Unmodifiable map of display formula → moles |

Helper method: `double molesOfFormula(String formula)`.

### 2. `radField(Level level, SectionPos section)`

Returns `RadiationSectionSnapshot`:

| Field | Type | Units / Meaning |
| --- | --- | --- |
| `section` | `SectionPos` | Queried 16×16×16 chunk section |
| `ambientDoseRateMicrosievertPerHour` | `double` | Shielded ambient dose rate at section centre (µSv/h) |
| `accumulatedDoseMicrosievert` | `double` | Aggregated accumulated dose in section (µSv) |
| `surfaceContaminationBecquerel` | `double` | Surface contamination activity at section centre (Bq) |

### 3. `thermalField(Level level, BlockPos pos)`

Returns `ThermalPointSnapshot`:

| Field | Type | Units / Meaning |
| --- | --- | --- |
| `pos` | `BlockPos` | Immutable block position |
| `temperatureKelvin` | `double` | Local temperature in K |
| `nearHeatSource` | `boolean` | `true` if block or immediate neighbor is a heat source |
| `contactBurnHazard` | `boolean` | `true` when $T > 333.15\text{ K}$ ($60^\circ\text{C}$) |

## Example (Aeronautics Plus Seam)

```java
SectionPos section = SectionPos.of(aircraftPos);
ChemFieldApi.GasSectionSnapshot atm = ChemFieldApi.gasField(level, section);
double rho = atm.densityKgPerCubicMetre(); // kg/m^3 for aerodynamic lift/drag
double pressurePa = atm.ambientPressurePascals();
```
