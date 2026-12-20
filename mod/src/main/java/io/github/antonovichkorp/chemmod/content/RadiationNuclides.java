package io.github.antonovichkorp.chemmod.content;

import io.github.antonovichkorp.chemmod.core.radiation.DecayNetwork;
import io.github.antonovichkorp.chemmod.core.radiation.IsotopeData;
import io.github.antonovichkorp.chemmod.core.radiation.Nuclide;

import java.util.Locale;
import java.util.Optional;

/**
 * Minecraft boundary for canonical radiation data (plan 6.1).
 * Resolves nuclides and half-lives dynamically from {@link IsotopeData#default()} (chemmod/isotopes.json)
 * rather than hardcoding decay constants in code.
 */
public final class RadiationNuclides {
    public static final String THORIUM_232 = "chemmod:thorium_232";
    public static final String RADON_220 = "chemmod:rn_220";

    private RadiationNuclides() {}

    public static Optional<NuclideDefinition> find(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        IsotopeData data = IsotopeData.bundled();
        DecayNetwork network = data.network();

        String normalized = id.trim();
        if (normalized.equalsIgnoreCase(THORIUM_232) || normalized.equalsIgnoreCase("thorium_232")) {
            return lookup(data, network, "Th", 232);
        }
        if (normalized.startsWith("chemmod:")) {
            normalized = normalized.substring("chemmod:".length());
        }
        String[] parts = normalized.split("[-_]");
        if (parts.length == 2) {
            try {
                int mass = Integer.parseInt(parts[1]);
                String sym = capitalizeSymbol(parts[0]);
                return lookup(data, network, sym, mass);
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static Optional<NuclideDefinition> lookup(IsotopeData data, DecayNetwork network, String symbol, int mass) {
        IsotopeData.Isotope iso = data.find(symbol, mass);
        if (iso == null) return Optional.empty();
        return Optional.of(new NuclideDefinition(iso.getNuclide(), network));
    }

    private static String capitalizeSymbol(String raw) {
        if (raw.isEmpty()) return raw;
        String lower = raw.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    public static double activityBecquerel(RadioactiveContents contents) {
        NuclideDefinition definition = find(contents.nuclideId())
            .orElseThrow(() -> new IllegalArgumentException("Unknown radioactive nuclide: " + contents.nuclideId()));
        return definition.network().activityBecquerel(
            definition.nuclide(),
            contents.activeMassMicrograms() / 1_000_000_000.0
        );
    }

    public record NuclideDefinition(Nuclide nuclide, DecayNetwork network) {}
}
