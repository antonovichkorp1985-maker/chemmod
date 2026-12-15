package io.github.antonovichkorp.chemmod.api;

import io.github.antonovichkorp.chemmod.core.gas.Atmosphere;
import io.github.antonovichkorp.chemmod.core.gas.GasCell;
import io.github.antonovichkorp.chemmod.core.gas.GasMolecularAmount;
import io.github.antonovichkorp.chemmod.core.radiation.SurfaceContamination;
import io.github.antonovichkorp.chemmod.gas.ChemAttachments;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import io.github.antonovichkorp.chemmod.radiation.WorldRadiationField;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Public, strictly read-only field query API (plan 7.1).
 *
 * <p>Provides immutable snapshots of ChemMod's three world fields — gas atmosphere/density,
 * radiation field, and thermal point state — without exposing any mutator. External mods such as
 * Aeronautics Plus read atmospheric density (kg/m³) and gas composition through this seam.
 */
public final class ChemFieldApi {
    private static final double GAS_CONSTANT_J_PER_MOL_K = 8.31446261815324;
    private static final double AIR_MOLAR_MASS_KG_PER_MOL = 0.0289647;
    private static final double CONTACT_BURN_THRESHOLD_KELVIN = 333.15; // 60 °C (plan 8.2)

    private ChemFieldApi() {}

    /**
     * Read-only atmospheric and local gas snapshot for a 16³ chunk [section].
     * Combines baseline ISA atmospheric density ρ(altitude) with any ChemMod gas species present.
     */
    public static GasSectionSnapshot gasField(Level level, SectionPos section) {
        WorldGasField gas = level.getData(ChemAttachments.GAS_FIELD.get());
        BlockPos origin = section.origin();
        double altitudeMetres = Math.max(0.0, (origin.getY() + 8) - level.getSeaLevel());
        double ambientPressurePa = Atmosphere.EARTH.pressurePascals(altitudeMetres);
        double ambientTempK = Atmosphere.EARTH.temperatureKelvin(altitudeMetres);
        double baseAirDensityKgM3 = (ambientPressurePa * AIR_MOLAR_MASS_KG_PER_MOL)
            / (GAS_CONSTANT_J_PER_MOL_K * ambientTempK);

        Map<String, Double> molesByFormula = new LinkedHashMap<>();
        double addedMassKg = 0.0;
        double totalAddedMoles = 0.0;

        // Sample the 4³ cells covered by this 16³ section (4x4x4 = 64 cells)
        for (int dx = 0; dx < 16; dx += 4) {
            for (int dy = 0; dy < 16; dy += 4) {
                for (int dz = 0; dz < 16; dz += 4) {
                    GasCell cell = gas.cellOf(origin.offset(dx, dy, dz));
                    for (GasMolecularAmount amount : gas.molecularContentsIn(cell)) {
                        double m = amount.getMoles();
                        if (m <= 0.0) continue;
                        totalAddedMoles += m;
                        addedMassKg += m * (amount.getMolecule().molarMass() / 1_000.0);
                        molesByFormula.merge(amount.getMolecule().formula(), m, Double::sum);
                    }
                }
            }
        }

        double sectionVolumeM3 = 16.0 * 16.0 * 16.0;
        double densityKgM3 = baseAirDensityKgM3 + (addedMassKg / sectionVolumeM3);
        return new GasSectionSnapshot(
            section,
            densityKgM3,
            ambientPressurePa,
            ambientTempK,
            totalAddedMoles,
            Collections.unmodifiableMap(molesByFormula)
        );
    }

    /**
     * Read-only radiation snapshot for a 16³ chunk [section], sampled at the section centre
     * with full block shielding raycasting and surface contamination.
     */
    public static RadiationSectionSnapshot radField(Level level, SectionPos section) {
        WorldRadiationField rad = level.getData(ChemAttachments.RADIATION_FIELD.get());
        BlockPos centre = section.origin().offset(8, 8, 8);
        double doseRateUsvH = rad.doseRateMicrosievertPerHourAt(level, centre);
        double accumulatedUsv = rad.coreField().accumulatedDoseMicrosievertAround(
            WorldRadiationField.toFieldPosition(centre), 2
        );
        SurfaceContamination contam = rad.cellContaminationAt(centre);
        return new RadiationSectionSnapshot(
            section,
            doseRateUsvH,
            accumulatedUsv,
            contam.getTotalActivityBecquerel()
        );
    }

    /**
     * Read-only thermal point snapshot at [pos].
     * Evaluates baseline altitude temperature plus local heat/cryo sources and flags contact-burn
     * hazard (> 60 °C / 333.15 K).
     */
    public static ThermalPointSnapshot thermalField(Level level, BlockPos pos) {
        double altitudeMetres = Math.max(0.0, pos.getY() - level.getSeaLevel());
        double tempK = Atmosphere.EARTH.temperatureKelvin(altitudeMetres);
        boolean heatSource = false;

        BlockState state = level.getBlockState(pos);
        if (state.is(Blocks.LAVA)) {
            tempK = 1273.15;
            heatSource = true;
        } else if (state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.CAMPFIRE)) {
            tempK = 873.15;
            heatSource = true;
        } else if (state.is(Blocks.MAGMA_BLOCK)) {
            tempK = 673.15;
            heatSource = true;
        } else if (state.is(Blocks.BLUE_ICE) || state.is(Blocks.PACKED_ICE) || state.is(Blocks.ICE)) {
            tempK = Math.min(tempK, 263.15);
        }

        // Check immediate neighbours for radiant/conductive heat influence
        if (!heatSource) {
            for (BlockPos neighbor : new BlockPos[] {
                pos.above(), pos.below(), pos.north(), pos.south(), pos.east(), pos.west()
            }) {
                BlockState ns = level.getBlockState(neighbor);
                if (ns.is(Blocks.LAVA)) {
                    tempK = Math.max(tempK, 520.0);
                    heatSource = true;
                } else if (ns.is(Blocks.FIRE) || ns.is(Blocks.SOUL_FIRE)) {
                    tempK = Math.max(tempK, 420.0);
                    heatSource = true;
                } else if (ns.is(Blocks.MAGMA_BLOCK)) {
                    tempK = Math.max(tempK, 360.0);
                    heatSource = true;
                }
            }
        }

        return new ThermalPointSnapshot(
            pos.immutable(),
            tempK,
            heatSource,
            tempK > CONTACT_BURN_THRESHOLD_KELVIN
        );
    }

    /** Immutable read-only snapshot of a 16³ section's gas state. */
    public record GasSectionSnapshot(
        SectionPos section,
        double densityKgPerCubicMetre,
        double ambientPressurePascals,
        double ambientTemperatureKelvin,
        double totalTrackedGasMoles,
        Map<String, Double> molesByFormula
    ) {
        public double molesOfFormula(String formula) {
            return molesByFormula.getOrDefault(formula, 0.0);
        }
    }

    /** Immutable read-only snapshot of a 16³ section's radiation state. */
    public record RadiationSectionSnapshot(
        SectionPos section,
        double ambientDoseRateMicrosievertPerHour,
        double accumulatedDoseMicrosievert,
        double surfaceContaminationBecquerel
    ) {}

    /** Immutable read-only snapshot of a single block's thermal state. */
    public record ThermalPointSnapshot(
        BlockPos pos,
        double temperatureKelvin,
        boolean nearHeatSource,
        boolean contactBurnHazard
    ) {}
}
