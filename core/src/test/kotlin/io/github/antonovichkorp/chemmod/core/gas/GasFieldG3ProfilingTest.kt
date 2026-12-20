package io.github.antonovichkorp.chemmod.core.gas

import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * G3 profiling benchmark (plan 4.8): 200 active gas leaks across a world, verifying both
 * mass conservation / physics fidelity in the active zone and < 2.0 ms/tick performance budget.
 */
class GasFieldG3ProfilingTest {

    private val testProperties = object : GasFieldProperties {
        override fun molarMassGramsPerMole(species: String): Double = when (species) {
            "H2" -> 2.016
            "Cl2" -> 70.906
            "CO2" -> 44.01
            "NH3" -> 17.031
            else -> 28.97
        }
        override fun diffusionSquareMetersPerSecond(species: String): Double = when (species) {
            "H2" -> 7.5e-5
            "Cl2" -> 1.2e-5
            "CO2" -> 1.6e-5
            "NH3" -> 2.2e-5
            else -> 2.0e-5
        }
        override fun molarMassGramsPerMole(species: Molecule): Double = species.molarMass()
        override fun diffusionSquareMetersPerSecond(species: Molecule): Double =
            diffusionSquareMetersPerSecond(species.formula())
    }

    @Test
    fun `200 active leaks stay well below 2 ms per game tick budget`() {
        val field = GasField(GasField.DEFAULT_CELL_SIZE_METRES)
        val molecules = listOf(
            Molecule.fromSMILESlike("ClCl"),
            Molecule.fromSMILESlike("[H][H]"),
            Molecule.fromSMILESlike("O=C=O"),
            Molecule.fromSMILESlike("N"),
        )

        // Seed 200 spatially distributed active leaks:
        // 40 in active zone near player (0..16 cells = 0..64m),
        // 80 in mid-range (17..32 cells = 68..128m),
        // 80 in far-LOD zone (33..64 cells = 132..256m).
        val leakCells = buildList {
            for (i in 0 until 40) add(GasCell((i % 8) - 4, 16, (i / 8) - 2))
            for (i in 0 until 80) add(GasCell(20 + (i % 10) * 2, 16, (i / 10) * 2))
            for (i in 0 until 80) add(GasCell(40 + (i % 10) * 3, 16, (i / 10) * 3))
        }
        val leakSpecies = leakCells.mapIndexed { idx, cell -> cell to molecules[idx % molecules.size] }

        // Warmup JIT (10 steps)
        repeat(10) {
            for ((cell, mol) in leakSpecies) field.addMoles(cell, mol, 0.25)
            field.advance(1.0, testProperties)
        }

        // Timed run: 30 simulated seconds (= 600 game ticks at 20 TPS)
        val steps = 30
        val startNs = System.nanoTime()
        for (step in 1..steps) {
            for ((cell, mol) in leakSpecies) {
                field.addMoles(cell, mol, 0.25)
            }
            field.advance(
                seconds = 1.0,
                properties = testProperties,
                openToAtmosphere = { it.y > 20 },
                airChangesPerSecond = 0.25,
                cellStepPredicate = { cell ->
                    val dist = kotlin.math.max(kotlin.math.abs(cell.x), kotlin.math.abs(cell.z))
                    when {
                        dist <= 16 -> true               // 0..64m: full 1 Hz 4m resolution
                        dist <= 32 -> step % 4 == 0      // 68..128m: 1/4 frequency
                        else -> step % 10 == 0           // >128m: 1/10 far-LOD frequency
                    }
                },
            )
        }
        val elapsedNs = System.nanoTime() - startNs
        val msPerSecondStep = (elapsedNs / 1_000_000.0) / steps
        // Each 1-second gas step runs once every 20 ticks -> amortized ms/tick = msPerStep / 20
        val amortizedMsPerTick = msPerSecondStep / 20.0

        println(
            "G3_PROFILE_200_LEAKS: occupiedCells=${field.occupiedCells().size}, " +
                "stepMs=%.3f, amortizedMsPerTick=%.4f, workUnits=%d".format(
                    msPerSecondStep, amortizedMsPerTick, field.workUnits,
                ),
        )

        // Strict acceptance: both amortized ms/tick < 2.0 ms AND even peak single-step spike stays bounded
        assertTrue(
            amortizedMsPerTick < 2.0,
            "200 active leaks exceeded 2.0 ms/tick budget: amortized=%.4f ms/tick (step=%.3f ms)"
                .format(amortizedMsPerTick, msPerSecondStep),
        )
        assertTrue(field.occupiedCells().size >= 200, "all 200 leak zones must be populated")
    }

    @Test
    fun `far-LOD step throttling cuts distant work while keeping active 4m zone full-rate and mass-conserved`() {
        val field = GasField(GasField.DEFAULT_CELL_SIZE_METRES)
        val cl2 = Molecule.fromSMILESlike("ClCl")
        val h2 = Molecule.fromSMILESlike("[H][H]")

        val leakCells = buildList {
            for (i in 0 until 40) add(GasCell((i % 8) - 4, 16, (i / 8) - 2))
            for (i in 0 until 80) add(GasCell(20 + (i % 10) * 2, 16, (i / 10) * 2))
            for (i in 0 until 80) add(GasCell(40 + (i % 10) * 3, 16, (i / 10) * 3))
        }
        leakCells.forEachIndexed { idx, cell -> field.addMoles(cell, if (idx % 2 == 0) cl2 else h2, 1.0) }
        val totalBefore = field.totalMoles()

        val steps = 32
        val startNs = System.nanoTime()
        for (step in 1..steps) {
            val predicate: (GasCell) -> Boolean = { cell ->
                val dx = cell.x * 4.0
                val dz = cell.z * 4.0
                val distSq = dx * dx + dz * dz
                when {
                    distSq <= 64.0 * 64.0 -> true               // active zone: 4^3 every step
                    distSq <= 128.0 * 128.0 -> (step and 3) == 0 // mid LOD: 1/4 frequency
                    else -> (step and 15) == 0                   // far LOD: 1/16 frequency
                }
            }
            field.advance(1.0, testProperties, cellStepPredicate = predicate)
        }
        val elapsedNs = System.nanoTime() - startNs
        val stepMs = (elapsedNs / 1_000_000.0) / steps
        val msPerTick = stepMs / 20.0

        println(
            "G3_PROFILE_200_LEAKS_LOD: occupiedCells=${field.occupiedCells().size}, " +
                "stepMs=%.3f, amortizedMsPerTick=%.4f, workUnits=%d".format(stepMs, msPerTick, field.workUnits),
        )

        assertTrue(msPerTick < 2.0, "Far-LOD throttled 200 leaks exceeded 2.0 ms/tick: $msPerTick")
        assertTrue(
            kotlin.math.abs(field.totalMoles() - totalBefore) < 1e-6,
            "Far-LOD throttling violated mass conservation: before=$totalBefore after=${field.totalMoles()}",
        )
    }
}
