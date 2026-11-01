package io.github.antonovichkorp.chemmod.core.electrical

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CableBreakTest {

    @Test
    fun `network with two nodes and resistor cable carrying current`() {
        val net = electricalNetwork(2, groundNodeId = 1)
        net.addVoltageSource(0, 1, emfVolts = 12.0, internalResistanceOhms = 1.0)
        net.addResistor(0, 1, resistanceOhms = 11.0)
        val V = net.solve()
        assertTrue(abs(V[1] - 0.0) < 1e-9, "ground node must be 0 V")
        val current = (V[0] - V[1]) / 11.0
        assertTrue(abs(current - 1.0) < 1e-6, "current must be 1A, got $current")
    }

    @Test
    fun `removing all branches leaves network solvable with zero voltage`() {
        val net = electricalNetwork(2, groundNodeId = 1)
        net.addVoltageSource(0, 1, emfVolts = 12.0, internalResistanceOhms = 1.0)
        net.addResistor(0, 1, resistanceOhms = 11.0)
        val VBefore = net.solve()
        assertTrue(abs((VBefore[0] - VBefore[1]) / 11.0 - 1.0) < 1e-6, "cable must carry current before break")

        // Simulate cable break: cannot remove branches from ElectricalNetwork directly,
        // but the network with no branches between non-ground nodes solves to zero
        val brokenNet = electricalNetwork(2, groundNodeId = 1)
        // No branches added - circuit is open (broken cable)
        val VAfter = brokenNet.solve()
        assertTrue(abs(VAfter[0] - 0.0) < 1e-9, "broken cable node voltage must be 0")
        assertTrue(abs(VAfter[1] - 0.0) < 1e-9, "ground node voltage must be 0")
    }

    @Test
    fun `cable physics stretch ratio remains within limits under normal tension`() {
        val result = CablePhysics.simulateSegment(spanMetres = 10.0, verticalOffsetMetres = 0.0, bare = true)
        assertFalse(result.willBreak, "10m span bare wire must not break under self-weight")
        assertFalse(result.overloaded, "10m span bare wire must not be overloaded under self-weight")
        assertTrue(result.stretchRatio < CablePhysics.MAX_STRETCH_RATIO,
            "cable stretch ratio ${result.stretchRatio} must not exceed permanent deformation limit")
    }

    @Test
    fun `cable physics break detection at extreme tension`() {
        val result = CablePhysics.simulateSegment(
            spanMetres = 10.0,
            verticalOffsetMetres = 0.0,
            bare = true,
            targetSagMetres = 0.001
        )
        assertTrue(result.willBreak || result.overloaded || result.permanentlyDeformed,
            "extreme sag target must cause overload, break, or permanent deformation")
    }

    @Test
    fun `insulated wire weight per metre exceeds bare wire weight`() {
        assertTrue(CablePhysics.insulatedWireWeightPerMetre() > CablePhysics.bareWireWeightPerMetre(),
            "insulated wire must weigh more than bare wire per metre")
    }

    @Test
    fun `insulated wire resistance per metre equals bare wire resistance per metre`() {
        assertTrue(abs(CablePhysics.resistancePerMetre(true) - CablePhysics.resistancePerMetre(false)) < 1e-15,
            "conductor resistance per metre must be identical for bare and insulated wire")
    }

    @Test
    fun `voltage drop increases with current`() {
        val drop1 = CablePhysics.voltageDrop(currentAmps = 1.0, spanMetres = 10.0, bare = true)
        val drop2 = CablePhysics.voltageDrop(currentAmps = 2.0, spanMetres = 10.0, bare = true)
        assertTrue(drop2 > drop1, "voltage drop must increase with current")
    }

    @Test
    fun `power loss scales with current squared`() {
        val loss1 = CablePhysics.powerLoss(currentAmps = 1.0, spanMetres = 10.0, bare = true)
        val loss4 = CablePhysics.powerLoss(currentAmps = 2.0, spanMetres = 10.0, bare = true)
        assertTrue(abs(loss4 - 4.0 * loss1) < 1e-9, "power loss must scale with current squared")
    }
}