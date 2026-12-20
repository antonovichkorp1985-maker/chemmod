package io.github.antonovichkorp.chemmod.radiation;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.material.ContainerCompatibilityCatalog;
import io.github.antonovichkorp.chemmod.core.material.ContainerCompatibilityEffect;
import io.github.antonovichkorp.chemmod.core.material.ContainerCompatibilityEvaluation;
import io.github.antonovichkorp.chemmod.core.material.ContainerMaterial;
import io.github.antonovichkorp.chemmod.gas.WorldGasField;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * World-side container integrity evaluator (plan 6.6).
 * Checks ContainerMaterial × Molecule (structurally, never by ID table) × Temperature,
 * and leaks the vessel's molar contents into {@link WorldGasField} upon breach.
 */
public final class ContainerIntegrityService {
    private ContainerIntegrityService() {}

    public static ContainerCompatibilityEvaluation evaluate(
        ContainerMaterial material,
        Molecule molecule,
        double temperatureKelvin
    ) {
        return ContainerCompatibilityCatalog.bundled().evaluate(material, molecule, temperatureKelvin);
    }

    /**
     * Checks whether a container of [material] holding [moles] of [molecule] at [temperatureKelvin]
     * breaches after [elapsedExposureSeconds]. If breached (DESTROY), injects [moles] into
     * [gasField] at [pos] and returns {@code true}.
     */
    public static boolean checkAndLeakIfBreached(
        Level level,
        WorldGasField gasField,
        BlockPos pos,
        ContainerMaterial material,
        Molecule molecule,
        double moles,
        double temperatureKelvin,
        double elapsedExposureSeconds
    ) {
        ContainerCompatibilityEvaluation eval = evaluate(material, molecule, temperatureKelvin);
        if (eval.getEffect() != ContainerCompatibilityEffect.DESTROY) {
            return false;
        }
        Integer limitSec = eval.getTimeSeconds();
        if (limitSec != null && elapsedExposureSeconds >= limitSec) {
            if (moles > 0.0) {
                gasField.releaseMolecules(pos, java.util.Map.of(molecule, moles));
            }
            return true;
        }
        return false;
    }
}
