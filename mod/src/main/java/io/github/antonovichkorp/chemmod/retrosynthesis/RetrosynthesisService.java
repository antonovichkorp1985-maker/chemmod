package io.github.antonovichkorp.chemmod.retrosynthesis;

import io.github.antonovichkorp.chemmod.core.Molecule;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisRequest;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisResult;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisSidecarClient;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RetrosynthesisSolver;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.RouteSource;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.SynthesisRoute;
import io.github.antonovichkorp.chemmod.core.retrosynthesis.SynthesisStep;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Mod-side B2 retrosynthesis service (plan 5.3).
 *
 * <p>Provides cached <= 2 s responses for "How to get X?", automatic fault-isolated fallback to
 * the 5.2 single-step heuristic when the TCP sidecar is offline, and configurable anti-spoiler
 * filtering (restricting precursors to player-discovered substances).
 */
public final class RetrosynthesisService {
    private static final int MAX_CACHE = 256;
    private static final int DEFAULT_TIMEOUT_MS = 1500;
    private static final RetrosynthesisService INSTANCE = new RetrosynthesisService();

    private volatile boolean antiSpoilerEnabled = true;
    private volatile RetrosynthesisSidecarClient client;
    private final RetrosynthesisSolver localFallback = new RetrosynthesisSolver();
    private final Map<String, RetrosynthesisResult> cache = Collections.synchronizedMap(
        new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, RetrosynthesisResult> eldest) {
                return size() > MAX_CACHE;
            }
        }
    );

    private RetrosynthesisService() {
        this.client = new RetrosynthesisSidecarClient("127.0.0.1", 50051, 150, DEFAULT_TIMEOUT_MS, localFallback);
    }

    public static RetrosynthesisService getInstance() {
        return INSTANCE;
    }

    public boolean isAntiSpoilerEnabled() {
        return antiSpoilerEnabled;
    }

    public void setAntiSpoilerEnabled(boolean enabled) {
        if (this.antiSpoilerEnabled != enabled) {
            this.antiSpoilerEnabled = enabled;
            cache.clear();
        }
    }

    /** Rebind the sidecar client (used by configuration or integration tests). */
    public void configureClient(RetrosynthesisSidecarClient newClient) {
        this.client = newClient;
        cache.clear();
    }

    public void clearCache() {
        cache.clear();
        localFallback.clearCache();
    }

    /**
     * Query synthesis routes for [target] given the caller's known/discovered precursors.
     * Guaranteed to stay within <= 2 s and never throw into UI or world ticks.
     */
    public RetrosynthesisResult query(Molecule target, Collection<Molecule> discoveredPrecursors) {
        List<Molecule> precursors = new ArrayList<>(discoveredPrecursors);
        if (!antiSpoilerEnabled && precursors.isEmpty()) {
            // Basic feedstock molecules available in any world when anti-spoiler is off
            precursors.add(Molecule.Companion.fromSMILESlike("[H][H]"));
            precursors.add(Molecule.Companion.fromSMILESlike("O=O"));
            precursors.add(Molecule.Companion.fromSMILESlike("O"));
            precursors.add(Molecule.Companion.fromSMILESlike("C=C"));
            precursors.add(Molecule.Companion.fromSMILESlike("CCO"));
            precursors.add(Molecule.Companion.fromSMILESlike("CC=O"));
        }

        RetrosynthesisRequest request = RetrosynthesisRequest.forMolecule(
            target, precursors, 4, 3, antiSpoilerEnabled, DEFAULT_TIMEOUT_MS);
        String key = target.canonicalKey() + "|" + antiSpoilerEnabled + "|" + request.getAvailableSmiles().hashCode();

        RetrosynthesisResult cached = cache.get(key);
        if (cached != null) {
            return new RetrosynthesisResult(
                cached.getRoutes(),
                RouteSource.CACHE,
                cached.getSimplified(),
                0L,
                cached.getErrorMessage()
            );
        }

        RetrosynthesisResult computed = client.plan(request);
        cache.put(key, computed);
        return computed;
    }

    /** Format a [RetrosynthesisResult] into localized tooltip components for GUI display. */
    public List<Component> formatTooltip(Molecule target, RetrosynthesisResult result) {
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("gui.chemmod.reactor.howget.header", target.formula())
            .withStyle(ChatFormatting.GOLD));

        if (result.getSimplified()) {
            lines.add(Component.translatable("gui.chemmod.reactor.howget.simplified")
                .withStyle(ChatFormatting.YELLOW));
        } else if (result.getSource() == RouteSource.CACHE) {
            lines.add(Component.translatable("gui.chemmod.reactor.howget.cached")
                .withStyle(ChatFormatting.GRAY));
        }

        if (!result.getHasRoute()) {
            lines.add(Component.translatable(
                antiSpoilerEnabled
                    ? "gui.chemmod.reactor.howget.none_anti_spoiler"
                    : "gui.chemmod.reactor.howget.none"
            ).withStyle(ChatFormatting.RED));
            return lines;
        }

        int routeIndex = 1;
        for (SynthesisRoute route : result.getRoutes()) {
            lines.add(Component.translatable("gui.chemmod.reactor.howget.route", routeIndex++, route.getStepCount())
                .withStyle(ChatFormatting.AQUA));
            for (SynthesisStep step : route.getSteps()) {
                lines.add(Component.literal("  • " + step.getEquation()).withStyle(ChatFormatting.WHITE));
            }
        }
        return lines;
    }
}
