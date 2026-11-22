package io.github.antonovichkorp.chemmod.gas;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Datapack-driven gas exposure configuration.
 * Loads damage/effect formulas per mechanism and severity from data/chemmod/gas_exposure/*.json.
 * Falls back to hardcoded defaults if no datapack is present.
 */
public final class GasExposureConfig {
    private static final String FOLDER = "chemmod/gas_exposure";
    private static final GasExposureConfig INSTANCE = new GasExposureConfig();

    /** Mechanism name -> severity -> value maps. */
    private final Map<String, Map<Integer, Double>> damagePerSecond = new HashMap<>();
    private final Map<String, Map<Integer, String>> effectType = new HashMap<>();
    private final Map<String, Map<Integer, Integer>> effectAmplifier = new HashMap<>();

    private GasExposureConfig() {
        loadDefaults();
    }

    public static GasExposureConfig getInstance() {
        return INSTANCE;
    }

    private void loadDefaults() {
        // ACID_WITH_MOISTURE
        putDefaults("ACID_WITH_MOISTURE",
            Map.of(1, 0.05, 2, 0.2, 3, 1.0),
            Map.of(1, "none", 2, "poison", 3, "poison"),
            Map.of(1, 0, 2, 0, 3, 1)
        );
        // CARBON_MONOXIDE_BINDING
        putDefaults("CARBON_MONOXIDE_BINDING",
            Map.of(1, 0.05, 2, 0.2, 3, 1.0),
            Map.of(1, "none", 2, "wither", 3, "wither"),
            Map.of(1, 0, 2, 0, 3, 1)
        );
        // OXYGEN_DISPLACEMENT
        putDefaults("OXYGEN_DISPLACEMENT",
            Map.of(1, 0.0, 2, 0.1, 3, 0.5),
            Map.of(1, "weakness", 2, "weakness", 3, "weakness"),
            Map.of(1, 0, 2, 1, 3, 2)
        );
        // OXIDISER
        putDefaults("OXIDISER",
            Map.of(1, 0.05, 2, 0.2, 3, 1.0),
            Map.of(1, "none", 2, "poison", 3, "poison"),
            Map.of(1, 0, 2, 1, 3, 2)
        );
    }

    private void putDefaults(String mechanism,
                             Map<Integer, Double> dps,
                             Map<Integer, String> effType,
                             Map<Integer, Integer> effAmp) {
        damagePerSecond.put(mechanism, dps);
        effectType.put(mechanism, effType);
        effectAmplifier.put(mechanism, effAmp);
    }

    /**
     * Reload configuration from datapacks. Call this from a reload listener.
     */
    public void reload(ResourceManager resourceManager) {
        // Clear and reload from datapacks
        damagePerSecond.clear();
        effectType.clear();
        effectAmplifier.clear();
        loadDefaults();

        var resources = resourceManager.listResources(FOLDER, location -> location.getPath().endsWith(".json"));
        for (var entry : resources.entrySet()) {
            ResourceLocation location = entry.getKey();
            try (var inputStream = resourceManager.getResource(location).orElseThrow().open()) {
                String json = new String(inputStream.readAllBytes());
                JsonObject obj = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
                if (!obj.has("mechanisms")) continue;

                JsonObject mechanisms = obj.getAsJsonObject("mechanisms");
                for (Map.Entry<String, JsonElement> mechEntry : mechanisms.entrySet()) {
                    String mechanism = mechEntry.getKey();
                    JsonObject mechObj = mechEntry.getValue().getAsJsonObject();

                    // damage_per_second
                    if (mechObj.has("damage_per_second")) {
                        JsonObject dpsObj = mechObj.getAsJsonObject("damage_per_second");
                        Map<Integer, Double> dpsMap = new HashMap<>();
                        for (Map.Entry<String, JsonElement> dpsEntry : dpsObj.entrySet()) {
                            dpsMap.put(Integer.parseInt(dpsEntry.getKey()), dpsEntry.getValue().getAsDouble());
                        }
                        damagePerSecond.put(mechanism, dpsMap);
                    }

                    // effect_type
                    if (mechObj.has("effect_type")) {
                        JsonObject effObj = mechObj.getAsJsonObject("effect_type");
                        Map<Integer, String> effMap = new HashMap<>();
                        for (Map.Entry<String, JsonElement> effEntry : effObj.entrySet()) {
                            effMap.put(Integer.parseInt(effEntry.getKey()), effEntry.getValue().getAsString());
                        }
                        effectType.put(mechanism, effMap);
                    }

                    // effect_amplifier
                    if (mechObj.has("effect_amplifier")) {
                        JsonObject ampObj = mechObj.getAsJsonObject("effect_amplifier");
                        Map<Integer, Integer> ampMap = new HashMap<>();
                        for (Map.Entry<String, JsonElement> ampEntry : ampObj.entrySet()) {
                            ampMap.put(Integer.parseInt(ampEntry.getKey()), ampEntry.getValue().getAsInt());
                        }
                        effectAmplifier.put(mechanism, ampMap);
                    }
                }
            } catch (Exception e) {
                // Log error but continue
                System.err.println("Failed to load gas exposure config from " + location + ": " + e.getMessage());
            }
        }
    }

    public double getDamagePerSecond(String mechanism, int severity) {
        Map<Integer, Double> map = damagePerSecond.get(mechanism);
        if (map == null) return 0.0;
        Double val = map.get(severity);
        return val != null ? val : 0.0;
    }

    public String getEffectType(String mechanism, int severity) {
        Map<Integer, String> map = effectType.get(mechanism);
        if (map == null) return "none";
        String val = map.get(severity);
        return val != null ? val : "none";
    }

    public int getEffectAmplifier(String mechanism, int severity) {
        Map<Integer, Integer> map = effectAmplifier.get(mechanism);
        if (map == null) return 0;
        Integer val = map.get(severity);
        return val != null ? val : 0;
    }
}