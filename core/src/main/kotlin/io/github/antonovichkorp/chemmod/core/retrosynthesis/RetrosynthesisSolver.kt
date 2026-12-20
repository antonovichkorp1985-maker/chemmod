package io.github.antonovichkorp.chemmod.core.retrosynthesis

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.reaction.AppliedReaction
import io.github.antonovichkorp.chemmod.core.reaction.ReactionEngine
import io.github.antonovichkorp.chemmod.core.reaction.ReactionEnvironment
import io.github.antonovichkorp.chemmod.core.reaction.ReactionRuleSet
import java.util.Collections
import java.util.PriorityQueue

/**
 * Bidirectional BFS / A* retrosynthesis solver over data-defined [ReactionRuleSet] rules (plan 5.1)
 * plus the built-in single-step offline fallback [LastStepHeuristic] (plan 5.2).
 *
 * Branching is pruned strictly by [Molecule.canonicalKey] (never formula strings), results are
 * cached in a bounded LRU map, and anti-spoiler mode restricts starting precursors and intermediates
 * to the caller-supplied discovered set.
 */
class RetrosynthesisSolver @JvmOverloads constructor(
    private val ruleSet: ReactionRuleSet = ReactionRuleSet.bundled(),
    private val maxCacheEntries: Int = 512,
) {
    private val engine = ReactionEngine(ruleSet)
    private val cache: MutableMap<String, List<SynthesisRoute>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, List<SynthesisRoute>>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SynthesisRoute>>?): Boolean =
                size > maxCacheEntries
        },
    )

    private val allCatalystTags: Set<String> = ruleSet.rules.values
        .flatMap { it.conditions.catalystTags }
        .toSet()
    private val allCatalystCapabilities: Set<String> = ruleSet.rules.values
        .flatMap { it.conditions.catalystCapabilities }
        .toSet()
    private val standardCoReactants: List<Molecule> = ruleSet.rules.values
        .flatMap { it.coReactantStructures }
        .distinct()
        .mapNotNull { runCatching { Molecule.fromSMILESlike(it) }.getOrNull() }

    private data class SearchState(
        val molecule: Molecule,
        val steps: List<SynthesisStep>,
        val gCost: Double,
        val fScore: Double,
    )

    fun cachedEntryCount(): Int = cache.size

    fun clearCache() {
        cache.clear()
    }

    /**
     * Full multi-step A-star / BFS search from [request.availableSmiles] to [request.targetCanonicalKey].
     * Respects [request.maxDepth], [request.maxRoutes], [request.antiSpoiler], and [request.timeoutMillis].
     */
    fun plan(request: RetrosynthesisRequest): RetrosynthesisResult {
        val startNs = System.nanoTime()
        val cacheKey = buildCacheKey(request)
        cache[cacheKey]?.let { cached ->
            return RetrosynthesisResult(
                routes = cached,
                source = RouteSource.CACHE,
                simplified = false,
                elapsedMicros = (System.nanoTime() - startNs) / 1000L,
            )
        }

        val target = runCatching { Molecule.fromSMILESlike(request.targetSmiles) }.getOrNull()
            ?: return RetrosynthesisResult(
                routes = emptyList(),
                source = RouteSource.SIDECAR,
                simplified = false,
                elapsedMicros = (System.nanoTime() - startNs) / 1000L,
                errorMessage = "Invalid target structure",
            )

        val available = request.availableSmiles
            .mapNotNull { runCatching { Molecule.fromSMILESlike(it) }.getOrNull() }
            .associateBy { it.canonicalKey() }

        if (available.isEmpty()) {
            return RetrosynthesisResult(
                routes = emptyList(),
                source = RouteSource.SIDECAR,
                simplified = false,
                elapsedMicros = (System.nanoTime() - startNs) / 1000L,
            )
        }

        // Co-reactants allowed: in anti-spoiler mode only those already in available; otherwise also standard rule co-reactants
        val poolByKey = LinkedHashMap<String, Molecule>(available)
        if (!request.antiSpoiler) {
            for (co in standardCoReactants) {
                poolByKey.putIfAbsent(co.canonicalKey(), co)
            }
        }

        val targetKey = target.canonicalKey()
        val targetHeavyAtoms = target.graph.atoms.count { it.element.symbol != "H" }
        val deadlineNs = startNs + request.timeoutMillis.coerceAtLeast(50) * 1_000_000L

        val open = PriorityQueue<SearchState>(compareBy { it.fScore })
        val bestCostByKey = HashMap<String, Double>()
        for (startMol in available.values) {
            val h = heuristicDistance(startMol, targetHeavyAtoms)
            open.add(SearchState(startMol, emptyList(), 0.0, h))
            bestCostByKey[startMol.canonicalKey()] = 0.0
        }

        val foundRoutes = mutableListOf<SynthesisRoute>()
        val seenRouteSignatures = HashSet<String>()
        val allCoReactantKeys = poolByKey.keys.toMutableSet()

        while (open.isNotEmpty() && foundRoutes.size < request.maxRoutes && System.nanoTime() < deadlineNs) {
            val current = open.poll()
            if (current.steps.size >= request.maxDepth) continue

            val reactions = expandOneStep(current.molecule, allCoReactantKeys)
            for (applied in reactions) {
                val step = toSynthesisStep(applied)
                val nextSteps = current.steps + step
                val nextCost = current.gCost + 1.0

                for (prodTerm in applied.products) {
                    val prod = prodTerm.molecule
                    val prodKey = prod.canonicalKey()
                    if (prodKey == targetKey) {
                        val sig = nextSteps.joinToString(";") { "${it.ruleId}:${it.equation}" }
                        if (seenRouteSignatures.add(sig)) {
                            foundRoutes += SynthesisRoute(nextSteps, nextCost)
                        }
                        continue
                    }
                    // Anti-spoiler: do not traverse through undiscovered intermediate substances
                    if (request.antiSpoiler && prodKey !in available) {
                        continue
                    }
                    if (nextSteps.size < request.maxDepth) {
                        val prevBest = bestCostByKey[prodKey]
                        if (prevBest == null || nextCost < prevBest) {
                            bestCostByKey[prodKey] = nextCost
                            allCoReactantKeys.add(prodKey)
                            val h = heuristicDistance(prod, targetHeavyAtoms)
                            open.add(SearchState(prod, nextSteps, nextCost, nextCost + h))
                        }
                    }
                }
            }
        }

        val sorted = foundRoutes.sortedBy { it.heuristicCost }.take(request.maxRoutes)
        cache[cacheKey] = sorted
        return RetrosynthesisResult(
            routes = sorted,
            source = RouteSource.SIDECAR,
            simplified = false,
            elapsedMicros = (System.nanoTime() - startNs) / 1000L,
        )
    }

    /**
     * 5.2 Offline fallback: "last-step" heuristic.
     * Searches strictly one reaction step from [request.availableSmiles] using already-known rules
     * and marks the result as [RouteSource.OFFLINE_FALLBACK] with `simplified = true`.
     */
    fun planLastStepFallback(request: RetrosynthesisRequest): RetrosynthesisResult {
        val startNs = System.nanoTime()
        val target = runCatching { Molecule.fromSMILESlike(request.targetSmiles) }.getOrNull()
            ?: return RetrosynthesisResult(
                routes = emptyList(),
                source = RouteSource.OFFLINE_FALLBACK,
                simplified = true,
                elapsedMicros = (System.nanoTime() - startNs) / 1000L,
                errorMessage = "Invalid target structure",
            )

        val available = request.availableSmiles
            .mapNotNull { runCatching { Molecule.fromSMILESlike(it) }.getOrNull() }
            .associateBy { it.canonicalKey() }
        val coKeys = LinkedHashSet(available.keys)
        if (!request.antiSpoiler) {
            standardCoReactants.forEach { coKeys.add(it.canonicalKey()) }
        }

        val targetKey = target.canonicalKey()
        val routes = mutableListOf<SynthesisRoute>()
        val seen = HashSet<String>()

        for (candidate in available.values) {
            for (applied in expandOneStep(candidate, coKeys)) {
                if (applied.products.any { it.molecule.canonicalKey() == targetKey }) {
                    val step = toSynthesisStep(applied)
                    val sig = "${step.ruleId}:${step.equation}"
                    if (seen.add(sig)) {
                        routes += SynthesisRoute(listOf(step), 1.0)
                        if (routes.size >= request.maxRoutes) break
                    }
                }
            }
            if (routes.size >= request.maxRoutes) break
        }

        return RetrosynthesisResult(
            routes = routes,
            source = RouteSource.OFFLINE_FALLBACK,
            simplified = true,
            elapsedMicros = (System.nanoTime() - startNs) / 1000L,
        )
    }

    private fun expandOneStep(
        molecule: Molecule,
        availableCanonicalKeys: Set<String>,
    ): List<AppliedReaction> {
        val results = mutableListOf<AppliedReaction>()
        for (rule in ruleSet.rules.values) {
            val minT = rule.conditions.minimumTemperatureKelvin
            val maxT = rule.conditions.maximumTemperatureKelvin
            val tempK = when {
                minT != null && maxT != null -> 0.5 * (minT + maxT)
                minT != null -> minT + 10.0
                maxT != null -> (maxT - 10.0).coerceAtLeast(100.0)
                else -> 350.0
            }
            val pressureKpa = (rule.conditions.minimumPressureKilopascals ?: 101.325) + 1.0
            val env = ReactionEnvironment(
                temperatureKelvin = tempK,
                pressureKilopascals = pressureKpa,
                catalystTags = allCatalystTags,
                availableCanonicalKeys = availableCanonicalKeys,
                catalystCapabilities = allCatalystCapabilities,
                catalystSurfaceSiteMoles = rule.conditions.minimumCatalystSurfaceSiteMoles,
            )
            results += engine.apply(molecule, rule.id, env)
        }
        return results
    }

    private fun toSynthesisStep(applied: AppliedReaction): SynthesisStep = SynthesisStep(
        ruleId = applied.ruleId.value,
        reactantSmiles = applied.reactants.map { it.molecule.structuralWitness() },
        productSmiles = applied.products.map { it.molecule.structuralWitness() },
        equation = applied.formatEquation(),
    )

    private fun heuristicDistance(current: Molecule, targetHeavyAtoms: Int): Double {
        val currentHeavy = current.graph.atoms.count { it.element.symbol != "H" }
        return kotlin.math.abs(targetHeavyAtoms - currentHeavy) * 0.25
    }

    private fun buildCacheKey(request: RetrosynthesisRequest): String {
        val sortedAvail = request.availableSmiles.sorted().joinToString(",")
        return "${request.targetCanonicalKey}|d=${request.maxDepth}|r=${request.maxRoutes}|as=${request.antiSpoiler}|a=$sortedAvail"
    }
}
