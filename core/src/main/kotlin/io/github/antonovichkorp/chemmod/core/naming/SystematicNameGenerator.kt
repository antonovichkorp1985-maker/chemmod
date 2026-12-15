package io.github.antonovichkorp.chemmod.core.naming

import io.github.antonovichkorp.chemmod.core.Molecule
import io.github.antonovichkorp.chemmod.core.model.BondOrder
import io.github.antonovichkorp.chemmod.core.model.MoleculeGraph

/**
 * Procedural IUPAC-lite systematic name generator derived strictly from the [MoleculeGraph] (plan 7.5).
 * Zero per-substance lookup tables: generates alkane, alkene, alkyne, alcohol (-ol),
 * halide (fluoro/chloro/bromo/iodo-), ether (alkoxyalkane), aldehyde (-al), ketone (-one),
 * and carboxylic acid (-oic acid) names directly from carbon skeleton topology and substituents.
 */
object SystematicNameGenerator {
    private val CHAIN_ROOTS = mapOf(
        1 to "meth",
        2 to "eth",
        3 to "prop",
        4 to "but",
        5 to "pent",
        6 to "hex",
        7 to "hept",
        8 to "oct",
        9 to "non",
        10 to "dec",
    )

    private val MULTIPLIERS = mapOf(
        1 to "",
        2 to "di",
        3 to "tri",
        4 to "tetra",
        5 to "penta",
        6 to "hexa",
    )

    private val HALO_PREFIX = mapOf(
        "F" to "fluoro",
        "Cl" to "chloro",
        "Br" to "bromo",
        "I" to "iodo",
    )

    /**
     * Generates a systematic IUPAC-lite name for [molecule] from its graph.
     * Falls back to trivial name (if provided by [trivialDirectory]) or molecular formula for
     * inorganic/unsupported polycyclic structures.
     */
    @JvmStatic
    @JvmOverloads
    fun generate(
        molecule: Molecule,
        trivialDirectory: TrivialNameDirectory? = null,
    ): String {
        val graph = molecule.graph
        val carbons = graph.atoms.filter { it.element.symbol == "C" }
        if (carbons.isEmpty()) {
            return trivialDirectory?.findByCanonicalKey(molecule.canonicalKey())?.aliases?.firstOrNull()
                ?: molecule.formula()
        }

        // 1. Check simple acyclic ether: R1 - O - R2 (two carbon fragments joined by a single -O- bridge, no carbonyls/OH)
        val etherName = tryNameSimpleEther(graph)
        if (etherName != null) return etherName

        // 2. Find longest carbon chain (simple path among C atoms)
        val longestChain = findLongestCarbonChain(graph, carbons.map { it.id })
        val chainLen = longestChain.size
        val root = CHAIN_ROOTS[chainLen] ?: return molecule.formula()

        // Detect principal functional group on the chain
        val chainSet = longestChain.toSet()

        fun analyzeDirection(chain: List<Int>): DirectionInfo {
            val posMap = chain.withIndex().associate { (i, id) -> id to (i + 1) }
            val doubleLocants = mutableListOf<Int>()
            val tripleLocants = mutableListOf<Int>()
            for (i in 0 until chain.size - 1) {
                val bond = graph.bondsOf(chain[i]).firstOrNull { it.other(chain[i]) == chain[i + 1] }
                if (bond?.order == BondOrder.DOUBLE) doubleLocants += (i + 1)
                if (bond?.order == BondOrder.TRIPLE) tripleLocants += (i + 1)
            }

            val carboxylLocants = mutableListOf<Int>()
            val aldehydeLocants = mutableListOf<Int>()
            val ketoneLocants = mutableListOf<Int>()
            val alcoholLocants = mutableListOf<Int>()
            val substituents = mutableListOf<Pair<Int, String>>()

            for ((idx, cid) in chain.withIndex()) {
                val locant = idx + 1
                val neighbors = graph.neighbors(cid)
                val hasDoubleO = neighbors.any { it.first.element.symbol == "O" && it.second == BondOrder.DOUBLE }
                val singleOH = neighbors.any { (n, ord) ->
                    ord == BondOrder.SINGLE && n.element.symbol == "O" && hydrogensOn(graph, n.id) > 0
                }
                if (hasDoubleO && singleOH) {
                    carboxylLocants += locant
                } else if (hasDoubleO) {
                    if (hydrogensOn(graph, cid) > 0) {
                        aldehydeLocants += locant
                    } else {
                        ketoneLocants += locant
                    }
                } else if (singleOH) {
                    alcoholLocants += locant
                }

                // Halogens & alkyl branches off the main chain
                for ((n, ord) in neighbors) {
                    if (n.id in chainSet) continue
                    val sym = n.element.symbol
                    if (sym in HALO_PREFIX && ord == BondOrder.SINGLE) {
                        substituents += locant to HALO_PREFIX.getValue(sym)
                    } else if (sym == "C" && ord == BondOrder.SINGLE) {
                        val branchSize = countComponentSize(graph, n.id, chainSet)
                        val branchRoot = CHAIN_ROOTS[branchSize] ?: "alkyl"
                        substituents += locant to "${branchRoot}yl"
                    }
                }
            }

            val principalLocants = when {
                carboxylLocants.isNotEmpty() -> carboxylLocants
                aldehydeLocants.isNotEmpty() -> aldehydeLocants
                ketoneLocants.isNotEmpty() -> ketoneLocants
                alcoholLocants.isNotEmpty() -> alcoholLocants
                doubleLocants.isNotEmpty() -> doubleLocants
                tripleLocants.isNotEmpty() -> tripleLocants
                else -> substituents.map { it.first }.sorted()
            }

            return DirectionInfo(
                chain = chain,
                posMap = posMap,
                doubleLocants = doubleLocants,
                tripleLocants = tripleLocants,
                carboxylLocants = carboxylLocants,
                aldehydeLocants = aldehydeLocants,
                ketoneLocants = ketoneLocants,
                alcoholLocants = alcoholLocants,
                substituents = substituents,
                priorityKey = principalLocants,
            )
        }

        val fwd = analyzeDirection(longestChain)
        val rev = analyzeDirection(longestChain.reversed())
        val best = if (compareLocantLists(rev.priorityKey, fwd.priorityKey) < 0) rev else fwd

        // Build substituent prefix (alphabetized by substituent name)
        val groupedSubs = best.substituents.groupBy({ it.second }, { it.first })
            .toSortedMap()
        val prefixParts = groupedSubs.map { (subName, locs) ->
            val sortedLocs = locs.sorted()
            val mult = MULTIPLIERS[sortedLocs.size] ?: "${sortedLocs.size}-"
            val omitLocant = chainLen <= 2 && sortedLocs.size == 1 &&
                best.carboxylLocants.isEmpty() && best.alcoholLocants.isEmpty() &&
                best.doubleLocants.isEmpty() && best.tripleLocants.isEmpty()
            if (omitLocant) {
                "$mult$subName"
            } else {
                "${sortedLocs.joinToString(",")}-$mult$subName"
            }
        }
        val prefix = prefixParts.joinToString("-")

        // Unsaturation infix
        val infix = when {
            best.tripleLocants.isNotEmpty() -> {
                if (chainLen <= 3 && best.tripleLocants == listOf(1)) "yn"
                else "-${best.tripleLocants.joinToString(",")}-yn"
            }
            best.doubleLocants.isNotEmpty() -> {
                if (chainLen <= 3 && best.doubleLocants == listOf(1)) "en"
                else "-${best.doubleLocants.joinToString(",")}-en"
            }
            else -> "an"
        }

        // Principal suffix
        val suffix = when {
            best.carboxylLocants.isNotEmpty() -> "oic acid"
            best.aldehydeLocants.isNotEmpty() -> "al"
            best.ketoneLocants.isNotEmpty() -> {
                if (chainLen <= 3) "one" else "-${best.ketoneLocants.joinToString(",")}-one"
            }
            best.alcoholLocants.isNotEmpty() -> {
                val mult = MULTIPLIERS[best.alcoholLocants.size] ?: ""
                if (chainLen <= 2 && best.alcoholLocants.size == 1) "ol"
                else if (best.alcoholLocants.size == 1) "-${best.alcoholLocants[0]}-ol"
                else "e-${best.alcoholLocants.joinToString(",")}-${mult}ol"
            }
            else -> "e"
        }

        val stem = "$root$infix$suffix"
        return if (prefix.isEmpty()) stem else "$prefix$stem"
    }

    private data class DirectionInfo(
        val chain: List<Int>,
        val posMap: Map<Int, Int>,
        val doubleLocants: List<Int>,
        val tripleLocants: List<Int>,
        val carboxylLocants: List<Int>,
        val aldehydeLocants: List<Int>,
        val ketoneLocants: List<Int>,
        val alcoholLocants: List<Int>,
        val substituents: List<Pair<Int, String>>,
        val priorityKey: List<Int>,
    )

    private fun tryNameSimpleEther(graph: MoleculeGraph): String? {
        val oxygens = graph.atoms.filter { it.element.symbol == "O" }
        if (oxygens.size != 1) return null
        val o = oxygens.first()
        val oNeighbors = graph.neighbors(o.id)
        if (oNeighbors.size != 2 || oNeighbors.any { it.second != BondOrder.SINGLE || it.first.element.symbol != "C" }) {
            return null
        }
        // Only handle saturated C/H/O simple ethers here
        if (graph.atoms.any { it.element.symbol !in setOf("C", "H", "O") }) return null
        if (graph.bonds.any { it.order != BondOrder.SINGLE }) return null

        val sideA = countComponentSize(graph, oNeighbors[0].first.id, setOf(o.id))
        val sideB = countComponentSize(graph, oNeighbors[1].first.id, setOf(o.id))
        if (sideA + sideB != graph.atoms.count { it.element.symbol == "C" }) return null

        val smaller = minOf(sideA, sideB)
        val larger = maxOf(sideA, sideB)
        val smallRoot = CHAIN_ROOTS[smaller] ?: return null
        val largeRoot = CHAIN_ROOTS[larger] ?: return null
        return "${smallRoot}oxy${largeRoot}ane"
    }

    private fun findLongestCarbonChain(graph: MoleculeGraph, carbonIds: List<Int>): List<Int> {
        var best = listOf(carbonIds.first())
        val visited = HashSet<Int>()

        fun dfs(current: Int, path: MutableList<Int>) {
            if (path.size > best.size) {
                best = path.toList()
            }
            for ((neighbor, _) in graph.neighbors(current)) {
                if (neighbor.element.symbol == "C" && neighbor.id !in visited) {
                    visited.add(neighbor.id)
                    path.add(neighbor.id)
                    dfs(neighbor.id, path)
                    path.removeAt(path.lastIndex)
                    visited.remove(neighbor.id)
                }
            }
        }

        for (start in carbonIds) {
            visited.clear()
            visited.add(start)
            val path = mutableListOf(start)
            dfs(start, path)
        }
        return best
    }

    private fun countComponentSize(graph: MoleculeGraph, startId: Int, blocked: Set<Int>): Int {
        val visited = HashSet<Int>(blocked)
        val queue = ArrayDeque<Int>()
        visited.add(startId)
        queue.add(startId)
        var carbons = 0
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (graph.atom(id).element.symbol == "C") carbons++
            for ((n, _) in graph.neighbors(id)) {
                if (n.id !in visited) {
                    visited.add(n.id)
                    queue.add(n.id)
                }
            }
        }
        return carbons
    }

    private fun hydrogensOn(graph: MoleculeGraph, atomId: Int): Int =
        graph.implicitHydrogens(atomId) +
            graph.atom(atomId).explicitHydrogens +
            graph.neighbors(atomId).count { it.first.element.symbol == "H" }

    private fun compareLocantLists(a: List<Int>, b: List<Int>): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val cmp = a[i].compareTo(b[i])
            if (cmp != 0) return cmp
        }
        return a.size.compareTo(b.size)
    }
}
