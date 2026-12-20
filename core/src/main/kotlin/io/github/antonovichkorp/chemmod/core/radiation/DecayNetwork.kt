package io.github.antonovichkorp.chemmod.core.radiation

import kotlin.math.exp
import kotlin.math.ln

/**
 * Validated, immutable decay network.
 *
 * This class is intentionally a pure Kotlin model. World persistence and the
 * eventual gas/radiation field adapt this API; neither is allowed to invent a
 * second copy of nuclide conservation or branch data.
 */
class DecayNetwork private constructor(
    private val schemesByParent: Map<Nuclide, DecayScheme>,
) {
    val nuclides: Set<Nuclide>
        get() = schemesByParent.keys

    fun scheme(nuclide: Nuclide): DecayScheme =
        requireNotNull(schemesByParent[nuclide]) { "No decay scheme registered for ${nuclide.displayName}" }

    fun isStable(nuclide: Nuclide): Boolean = scheme(nuclide).isStable

    /** λ in s⁻¹. Stable nuclides have zero activity by definition. */
    fun decayConstantPerSecond(nuclide: Nuclide): Double {
        val halfLife = scheme(nuclide).halfLifeSeconds ?: return 0.0
        return LN_2 / halfLife
    }

    /** Remaining nuclei after [elapsedSeconds] under ordinary exponential decay. */
    fun remainingNuclei(nuclide: Nuclide, initialNuclei: Double, elapsedSeconds: Double): Double {
        require(initialNuclei >= 0.0 && initialNuclei.isFinite()) { "Initial nuclei must be finite and non-negative" }
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite()) { "Elapsed time must be finite and non-negative" }
        return initialNuclei * exp(-decayConstantPerSecond(nuclide) * elapsedSeconds)
    }

    /**
     * Activity in becquerels for an isolated sample. Atomic mass is approximated
     * by [Nuclide.massNumber] g/mol, a deliberate gameplay-grade approximation
     * that is exact enough for isotope ordering and dose scaling.
     */
    fun activityBecquerel(nuclide: Nuclide, massKilograms: Double): Double {
        require(massKilograms >= 0.0 && massKilograms.isFinite()) { "Mass must be finite and non-negative" }
        val moles = massKilograms * 1_000.0 / nuclide.massNumber.toDouble()
        return decayConstantPerSecond(nuclide) * moles * AVOGADRO
    }

    /**
     * Probability of reaching every descendant from [root]. This is useful for
     * checking a branching chain and for the long-time secular-equilibrium
     * limit; stable end products are included in the returned map.
     */
    fun branchFractionsFrom(root: Nuclide): Map<Nuclide, Double> {
        scheme(root)
        val fractions = linkedMapOf(root to 1.0)
        val pending = ArrayDeque<Pair<Nuclide, Double>>()
        pending.add(root to 1.0)
        while (pending.isNotEmpty()) {
            val (parent, incomingFraction) = pending.removeFirst()
            scheme(parent).branches.forEach { branch ->
                val daughter = branch.daughter
                val contribution = incomingFraction * branch.branchingFraction
                fractions[daughter] = fractions.getOrDefault(daughter, 0.0) + contribution
                if (!isStable(daughter)) pending.add(daughter to contribution)
            }
        }
        return fractions.toMap()
    }

    /**
     * In the secular-equilibrium approximation a short-lived descendant has an
     * activity equal to the parent activity multiplied by its branch fraction.
     * Callers must decide whether that approximation is appropriate for their
     * elapsed game time; this method never silently simulates time.
     */
    fun secularEquilibriumActivityBecquerel(root: Nuclide, rootActivityBecquerel: Double): Map<Nuclide, Double> {
        require(rootActivityBecquerel >= 0.0 && rootActivityBecquerel.isFinite()) {
            "Root activity must be finite and non-negative"
        }
        return branchFractionsFrom(root)
            .filterKeys { !isStable(it) }
            .mapValues { (_, fraction) -> rootActivityBecquerel * fraction }
    }

    /**
     * Exact analytical Bateman solution for the activity (in Bq) of [root] and every radioactive
     * descendant after [elapsedSeconds], starting from [initialRootNuclei] atoms of [root] and
     * zero initial daughters. Works for arbitrary acyclic branching chains with zero step-by-step
     * simulation.
     */
    fun chainActivitiesAt(
        root: Nuclide,
        initialRootNuclei: Double,
        elapsedSeconds: Double,
    ): Map<Nuclide, Double> {
        require(initialRootNuclei >= 0.0 && initialRootNuclei.isFinite()) {
            "Initial nuclei must be finite and non-negative"
        }
        require(elapsedSeconds >= 0.0 && elapsedSeconds.isFinite()) {
            "Elapsed time must be finite and non-negative"
        }
        scheme(root)
        if (isStable(root)) return emptyMap()

        val totals = linkedMapOf<Nuclide, Double>()
        val pathNuclides = mutableListOf(root)
        val pathLambdas = mutableListOf(decayConstantPerSecond(root))

        fun visit(branchProduct: Double) {
            val current = pathNuclides.last()
            val contribution = batemanPathActivity(initialRootNuclei, branchProduct, pathLambdas, elapsedSeconds)
            totals[current] = (totals[current] ?: 0.0) + contribution

            for (branch in scheme(current).branches) {
                val daughter = branch.daughter
                if (isStable(daughter)) continue
                pathNuclides.add(daughter)
                pathLambdas.add(decayConstantPerSecond(daughter))
                visit(branchProduct * branch.branchingFraction)
                pathNuclides.removeAt(pathNuclides.lastIndex)
                pathLambdas.removeAt(pathLambdas.lastIndex)
            }
        }

        visit(1.0)
        return totals.mapValues { (_, value) -> if (value < 0.0) 0.0 else value }
    }

    /** Number of radioactive decay rules reachable from [root] (e.g. 11 for Th-232). */
    fun radioactiveRuleCountFrom(root: Nuclide): Int =
        branchFractionsFrom(root).keys.count { !isStable(it) }

    private fun batemanPathActivity(
        initialRootNuclei: Double,
        branchProduct: Double,
        lambdas: List<Double>,
        elapsedSeconds: Double,
    ): Double {
        if (initialRootNuclei == 0.0) return 0.0
        val n = lambdas.size
        if (n == 1) {
            val l0 = lambdas[0]
            return initialRootNuclei * l0 * exp(-l0 * elapsedSeconds)
        }
        var sum = 0.0
        for (i in 0 until n) {
            val li = lambdas[i]
            val exponent = -li * elapsedSeconds
            if (exponent < -745.0) continue // exp(-745) underflows to 0.0 in IEEE-754
            var prod = 1.0
            for (j in 0 until n) {
                if (i == j) continue
                val lj = lambdas[j]
                val denom = if (lj == li) li * 1e-12 else lj - li
                prod *= lj / denom
            }
            sum += li * exp(exponent) * prod
        }
        return initialRootNuclei * branchProduct * sum
    }

    companion object {
        const val AVOGADRO: Double = 6.022_140_76e23
        private const val LN_2: Double = 0.693_147_180_559_945_3
        private const val BRANCH_TOLERANCE: Double = 1.0e-9

        fun of(vararg schemes: DecayScheme): DecayNetwork = of(schemes.asList())

        fun of(schemes: Collection<DecayScheme>): DecayNetwork {
            require(schemes.isNotEmpty()) { "A decay network cannot be empty" }
            val duplicateParents = schemes.groupingBy { it.parent }.eachCount().filterValues { it > 1 }.keys
            require(duplicateParents.isEmpty()) {
                "Duplicate decay scheme(s): ${duplicateParents.joinToString { it.displayName }}"
            }
            val byParent = schemes.associateBy { it.parent }
            val errors = mutableListOf<String>()
            schemes.forEach { scheme ->
                if (!scheme.isStable) {
                    val total = scheme.branches.sumOf { it.branchingFraction }
                    if (kotlin.math.abs(total - 1.0) > BRANCH_TOLERANCE) {
                        errors += "${scheme.parent.displayName} branch total is $total, not 1.0"
                    }
                    scheme.branches.forEach { branch ->
                        val expectedAtomicNumber = scheme.parent.atomicNumber + branch.mode.daughterAtomicNumberDelta
                        val expectedMassNumber = scheme.parent.massNumber + branch.mode.daughterMassNumberDelta
                        if (branch.daughter.atomicNumber != expectedAtomicNumber ||
                            branch.daughter.massNumber != expectedMassNumber
                        ) {
                            errors += "${scheme.parent.displayName} ${branch.mode} branch does not conserve A/Z " +
                                "(expected Z=$expectedAtomicNumber, A=$expectedMassNumber; got " +
                                "${branch.daughter.displayName})"
                        }
                        if (branch.daughter !in byParent) {
                            errors += "${scheme.parent.displayName} references unregistered daughter " +
                                branch.daughter.displayName
                        }
                    }
                }
            }
            errors += cycleErrors(byParent)
            require(errors.isEmpty()) { errors.joinToString(separator = "; ") }
            return DecayNetwork(byParent)
        }

        private fun cycleErrors(schemes: Map<Nuclide, DecayScheme>): List<String> {
            val visiting = mutableSetOf<Nuclide>()
            val visited = mutableSetOf<Nuclide>()
            val errors = mutableListOf<String>()

            fun visit(nuclide: Nuclide) {
                // Missing daughters are reported by the structural validation
                // above; skipping them here preserves that helpful error.
                val scheme = schemes[nuclide] ?: return
                if (nuclide in visited || errors.isNotEmpty()) return
                if (!visiting.add(nuclide)) {
                    errors += "Decay network contains a cycle through ${nuclide.displayName}"
                    return
                }
                scheme.branches.forEach { visit(it.daughter) }
                visiting.remove(nuclide)
                visited += nuclide
            }

            schemes.keys.forEach(::visit)
            return errors
        }
    }
}
