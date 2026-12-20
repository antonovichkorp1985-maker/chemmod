package io.github.antonovichkorp.chemmod.core.retrosynthesis

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRuleId

/** Origin of a retrosynthesis answer (plan 5.1–5.3). */
enum class RouteSource {
    /** Computed over the TCP/Protobuf sidecar link. */
    SIDECAR,
    /** Served directly from the bounded in-memory cache (<= 2 s target). */
    CACHE,
    /** Built-in single-step offline fallback (5.2) used when the sidecar is unavailable. */
    OFFLINE_FALLBACK,
}

/** One balanced reaction step in a synthesis route. */
data class SynthesisStep(
    val ruleId: String,
    val reactantSmiles: List<String>,
    val productSmiles: List<String>,
    val equation: String,
) {
    fun ruleIdOrNull(): ReactionRuleId? = runCatching { ReactionRuleId.of(ruleId) }.getOrNull()
}

/** Ordered sequence of steps leading from available/discovered precursors to the target molecule. */
data class SynthesisRoute(
    val steps: List<SynthesisStep>,
    val heuristicCost: Double,
) {
    val stepCount: Int get() = steps.size
}

/** Request payload matching sidecar/proto/retrosynthesis.proto PlanRequest 1:1. */
data class RetrosynthesisRequest @JvmOverloads constructor(
    val targetSmiles: String,
    val targetCanonicalKey: String,
    val availableSmiles: List<String>,
    val maxDepth: Int = 4,
    val maxRoutes: Int = 3,
    val antiSpoiler: Boolean = true,
    val timeoutMillis: Int = 1500,
) {
    companion object {
        @JvmStatic
        @JvmOverloads
        fun forMolecule(
            target: Molecule,
            available: Collection<Molecule>,
            maxDepth: Int = 4,
            maxRoutes: Int = 3,
            antiSpoiler: Boolean = true,
            timeoutMillis: Int = 1500,
        ): RetrosynthesisRequest = RetrosynthesisRequest(
            targetSmiles = target.structuralWitness(),
            targetCanonicalKey = target.canonicalKey(),
            availableSmiles = available.map { it.structuralWitness() }.distinct(),
            maxDepth = maxDepth,
            maxRoutes = maxRoutes,
            antiSpoiler = antiSpoiler,
            timeoutMillis = timeoutMillis,
        )
    }
}

/** Response returned to GUI / callers, always fault-isolated and annotated with its provenance. */
data class RetrosynthesisResult(
    val routes: List<SynthesisRoute>,
    val source: RouteSource,
    val simplified: Boolean,
    val elapsedMicros: Long,
    val errorMessage: String? = null,
) {
    val hasRoute: Boolean get() = routes.isNotEmpty()
}
