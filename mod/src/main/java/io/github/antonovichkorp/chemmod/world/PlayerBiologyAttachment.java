package io.github.antonovichkorp.chemmod.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.antonovichkorp.chemmod.core.physics.BurnDegree;
import io.github.antonovichkorp.chemmod.core.physics.InfectionState;
import io.github.antonovichkorp.chemmod.core.physics.LimbInjuryGrade;
import io.github.antonovichkorp.chemmod.core.physics.PathogenClass;

/**
 * Persistent per-player biological, nutritional, thermoregulation, burn/frostbite,
 * and musculoskeletal trauma state.
 */
public final class PlayerBiologyAttachment {
    public static final Codec<PlayerBiologyAttachment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.INT.optionalFieldOf("pathogen_ordinal", -1).forGetter(a -> a.pathogenOrdinal),
        Codec.DOUBLE.optionalFieldOf("pathogen_load", 0.0).forGetter(a -> a.pathogenLoad),
        Codec.DOUBLE.optionalFieldOf("immunity_level", 0.05).forGetter(a -> a.immunityLevel),
        Codec.DOUBLE.optionalFieldOf("vitamin_c", 0.85).forGetter(a -> a.vitaminC),
        Codec.DOUBLE.optionalFieldOf("vitamin_d", 0.85).forGetter(a -> a.vitaminD),
        Codec.DOUBLE.optionalFieldOf("iron", 0.85).forGetter(a -> a.iron),
        Codec.INT.optionalFieldOf("leg_ticks", 0).forGetter(a -> a.legInjuryTicks),
        Codec.BOOL.optionalFieldOf("leg_fractured", false).forGetter(a -> a.legFractured),
        Codec.INT.optionalFieldOf("arm_ticks", 0).forGetter(a -> a.armInjuryTicks),
        Codec.BOOL.optionalFieldOf("arm_fractured", false).forGetter(a -> a.armFractured),
        Codec.INT.optionalFieldOf("spine_ticks", 0).forGetter(a -> a.spineInjuryTicks),
        Codec.BOOL.optionalFieldOf("spine_fractured", false).forGetter(a -> a.spineFractured),
        Codec.DOUBLE.optionalFieldOf("core_temp_c", 36.6).forGetter(a -> a.coreTempC),
        Codec.INT.optionalFieldOf("thermal_burn", 0).forGetter(a -> a.thermalBurnLevel),
        Codec.INT.optionalFieldOf("chemical_burn", 0).forGetter(a -> a.chemicalBurnLevel),
        Codec.INT.optionalFieldOf("frostbite_burn", 0).forGetter(a -> a.frostbiteBurnLevel)
    ).apply(instance, PlayerBiologyAttachment::new));

    private int pathogenOrdinal; // -1 = healthy
    private double pathogenLoad;
    private double immunityLevel;
    private double vitaminC;
    private double vitaminD;
    private double iron;
    private int legInjuryTicks;
    private boolean legFractured;
    private int armInjuryTicks;
    private boolean armFractured;
    private int spineInjuryTicks;
    private boolean spineFractured;
    private double coreTempC;
    private int thermalBurnLevel;
    private int chemicalBurnLevel;
    private int frostbiteBurnLevel;
    private transient int burnHealCounter = 0;

    public PlayerBiologyAttachment() {
        this(-1, 0.0, 0.05, 0.85, 0.85, 0.85, 0, false, 0, false, 0, false, 36.6, 0, 0, 0);
    }

    public PlayerBiologyAttachment(
        int pathogenOrdinal,
        double pathogenLoad,
        double immunityLevel,
        double vitaminC,
        double vitaminD,
        double iron,
        int legInjuryTicks,
        boolean legFractured,
        int armInjuryTicks,
        boolean armFractured,
        int spineInjuryTicks,
        boolean spineFractured,
        double coreTempC,
        int thermalBurnLevel,
        int chemicalBurnLevel,
        int frostbiteBurnLevel
    ) {
        this.pathogenOrdinal = pathogenOrdinal;
        this.pathogenLoad = clamp01(pathogenLoad);
        this.immunityLevel = Math.max(0.0, Math.min(1.5, immunityLevel));
        this.vitaminC = clamp01(vitaminC);
        this.vitaminD = clamp01(vitaminD);
        this.iron = clamp01(iron);
        this.legInjuryTicks = Math.max(0, legInjuryTicks);
        this.legFractured = legFractured && this.legInjuryTicks > 0;
        this.armInjuryTicks = Math.max(0, armInjuryTicks);
        this.armFractured = armFractured && this.armInjuryTicks > 0;
        this.spineInjuryTicks = Math.max(0, spineInjuryTicks);
        this.spineFractured = spineFractured && this.spineInjuryTicks > 0;
        this.coreTempC = Math.max(28.0, Math.min(42.5, coreTempC));
        this.thermalBurnLevel = Math.max(0, Math.min(3, thermalBurnLevel));
        this.chemicalBurnLevel = Math.max(0, Math.min(3, chemicalBurnLevel));
        this.frostbiteBurnLevel = Math.max(0, Math.min(3, frostbiteBurnLevel));
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static BurnDegree toBurn(int level) {
        return switch (level) {
            case 1 -> BurnDegree.FIRST_DEGREE;
            case 2 -> BurnDegree.SECOND_DEGREE;
            case 3 -> BurnDegree.THIRD_DEGREE;
            default -> BurnDegree.NONE;
        };
    }

    public PathogenClass activePathogen() {
        PathogenClass[] values = PathogenClass.values();
        if (pathogenOrdinal < 0 || pathogenOrdinal >= values.length || pathogenLoad < 0.001) return null;
        return values[pathogenOrdinal];
    }

    public InfectionState infectionState() {
        PathogenClass p = activePathogen();
        if (p == null) return null;
        return new InfectionState(p, pathogenLoad, immunityLevel, 0.0);
    }

    public void setInfection(PathogenClass pathogen, double load) {
        if (pathogen == null || load < 0.001) {
            this.pathogenOrdinal = -1;
            this.pathogenLoad = 0.0;
            return;
        }
        this.pathogenOrdinal = pathogen.ordinal();
        this.pathogenLoad = clamp01(Math.max(this.pathogenLoad, load));
    }

    public void applyInfectionStep(InfectionState next) {
        if (next == null || next.isCleared()) {
            this.pathogenOrdinal = -1;
            this.pathogenLoad = 0.0;
            if (next != null) {
                this.immunityLevel = Math.max(this.immunityLevel, next.getImmunityLevel());
            }
            return;
        }
        this.pathogenOrdinal = next.getPathogenClass().ordinal();
        this.pathogenLoad = clamp01(next.getPathogenLoad());
        this.immunityLevel = Math.max(0.0, Math.min(1.5, next.getImmunityLevel()));
    }

    public void reducePathogenLoad(double survivingFraction) {
        this.pathogenLoad = clamp01(this.pathogenLoad * survivingFraction);
        if (this.pathogenLoad < 0.001) {
            this.pathogenOrdinal = -1;
            this.pathogenLoad = 0.0;
        }
    }

    public double pathogenLoad() { return pathogenLoad; }
    public double immunityLevel() { return immunityLevel; }
    public double vitaminC() { return vitaminC; }
    public double vitaminD() { return vitaminD; }
    public double iron() { return iron; }

    public void addVitamins(double dC, double dD, double dFe) {
        this.vitaminC = clamp01(this.vitaminC + dC);
        this.vitaminD = clamp01(this.vitaminD + dD);
        this.iron = clamp01(this.iron + dFe);
    }

    public double coreTempC() { return coreTempC; }
    public void setCoreTempC(double tempC) { this.coreTempC = Math.max(28.0, Math.min(42.5, tempC)); }

    public BurnDegree thermalBurn() { return toBurn(thermalBurnLevel); }
    public BurnDegree chemicalBurn() { return toBurn(chemicalBurnLevel); }
    public BurnDegree frostbiteBurn() { return toBurn(frostbiteBurnLevel); }

    public void inflictThermalBurn(BurnDegree degree) {
        this.thermalBurnLevel = Math.max(this.thermalBurnLevel, degree.getLevel());
    }

    public void inflictChemicalBurn(BurnDegree degree) {
        this.chemicalBurnLevel = Math.max(this.chemicalBurnLevel, degree.getLevel());
    }

    public void inflictFrostbite(BurnDegree degree) {
        this.frostbiteBurnLevel = Math.max(this.frostbiteBurnLevel, degree.getLevel());
    }

    public LimbInjuryGrade legGrade() {
        if (legInjuryTicks <= 0) return LimbInjuryGrade.HEALTHY;
        return legFractured ? LimbInjuryGrade.FRACTURED : LimbInjuryGrade.SPRAINED;
    }

    public LimbInjuryGrade armGrade() {
        if (armInjuryTicks <= 0) return LimbInjuryGrade.HEALTHY;
        return armFractured ? LimbInjuryGrade.FRACTURED : LimbInjuryGrade.SPRAINED;
    }

    public LimbInjuryGrade spineGrade() {
        if (spineInjuryTicks <= 0) return LimbInjuryGrade.HEALTHY;
        return spineFractured ? LimbInjuryGrade.FRACTURED : LimbInjuryGrade.SPRAINED;
    }

    public void inflictLegInjury(LimbInjuryGrade grade) {
        if (grade == LimbInjuryGrade.FRACTURED) {
            this.legFractured = true;
            this.legInjuryTicks = Math.max(this.legInjuryTicks, 20 * 180);
        } else if (grade == LimbInjuryGrade.SPRAINED && !this.legFractured) {
            this.legInjuryTicks = Math.max(this.legInjuryTicks, 20 * 75);
        }
    }

    public void inflictArmInjury(LimbInjuryGrade grade) {
        if (grade == LimbInjuryGrade.FRACTURED) {
            this.armFractured = true;
            this.armInjuryTicks = Math.max(this.armInjuryTicks, 20 * 150);
        } else if (grade == LimbInjuryGrade.SPRAINED && !this.armFractured) {
            this.armInjuryTicks = Math.max(this.armInjuryTicks, 20 * 60);
        }
    }

    public void inflictSpineInjury(LimbInjuryGrade grade) {
        if (grade == LimbInjuryGrade.FRACTURED) {
            this.spineFractured = true;
            this.spineInjuryTicks = Math.max(this.spineInjuryTicks, 20 * 240);
        } else if (grade == LimbInjuryGrade.SPRAINED && !this.spineFractured) {
            this.spineInjuryTicks = Math.max(this.spineInjuryTicks, 20 * 90);
        }
    }

    public void tickHealing(int ticks, boolean resting) {
        int step = resting ? ticks * 2 : ticks;
        if (legInjuryTicks > 0) {
            legInjuryTicks = Math.max(0, legInjuryTicks - step);
            if (legInjuryTicks == 0) legFractured = false;
        }
        if (armInjuryTicks > 0) {
            armInjuryTicks = Math.max(0, armInjuryTicks - step);
            if (armInjuryTicks == 0) armFractured = false;
        }
        if (spineInjuryTicks > 0) {
            spineInjuryTicks = Math.max(0, spineInjuryTicks - step);
            if (spineInjuryTicks == 0) spineFractured = false;
        }
        if (thermalBurnLevel > 0 || chemicalBurnLevel > 0 || frostbiteBurnLevel > 0) {
            burnHealCounter += step;
            if (burnHealCounter >= 20 * 90) { // 90s per burn grade healing (45s resting)
                burnHealCounter = 0;
                if (thermalBurnLevel > 0) thermalBurnLevel--;
                if (chemicalBurnLevel > 0) chemicalBurnLevel--;
                if (frostbiteBurnLevel > 0) frostbiteBurnLevel--;
            }
        }
    }

    public double bodyTemperatureC() {
        double fever = (activePathogen() != null && pathogenLoad > 0.25) ? (pathogenLoad - 0.25) * 4.5 : 0.0;
        return coreTempC + fever;
    }

    public void resetOnRespawn() {
        this.pathogenOrdinal = -1;
        this.pathogenLoad = 0.0;
        this.vitaminC = 0.85;
        this.vitaminD = 0.85;
        this.iron = 0.85;
        this.legInjuryTicks = 0;
        this.legFractured = false;
        this.armInjuryTicks = 0;
        this.armFractured = false;
        this.spineInjuryTicks = 0;
        this.spineFractured = false;
        this.coreTempC = 36.6;
        this.thermalBurnLevel = 0;
        this.chemicalBurnLevel = 0;
        this.frostbiteBurnLevel = 0;
        this.burnHealCounter = 0;
    }
}
