package io.github.antonovichkorp.chemmod.core.gas

import kotlin.test.Test
import kotlin.test.assertTrue

class GasTest_Check {
    @Test
    fun `cl2_vs_n2_toxicity_comparison_in_air`() {
        // Cl2 in air (21% O2) - should produce acid/oxidizer
        val cl2InAir = mapOf("N2" to 77.0, "O2" to 21.0, "Cl2" to 2.0)
        // N2 in air (21% O2) - should produce NoModel (respirable, oxygen at safe fraction)
        val n2InAir = mapOf("N2" to 78.0, "O2" to 21.0)

        val cl2Findings = GasToxicity.assess(cl2InAir)
        val n2Findings = GasToxicity.assess(n2InAir)

        assertTrue(
            cl2Findings.any { it is GasToxicity.ToxicityAssessment.ByMechanism && (
                it.mechanism == GasToxicity.Mechanism.ACID_WITH_MOISTURE ||
                it.mechanism == GasToxicity.Mechanism.OXIDISER
            ) },
            "Cl2 in air produces acid/oxidizer"
        )
        assertTrue(
            n2Findings.isEmpty() || n2Findings.first() is GasToxicity.ToxicityAssessment.NoModel,
            "N2 in air at 21% O2 produces NoModel"
        )
    }
}