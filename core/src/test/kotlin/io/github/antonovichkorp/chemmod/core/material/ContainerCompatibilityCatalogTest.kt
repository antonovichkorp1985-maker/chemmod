package io.github.antonovichkorp.chemmod.core.material

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ContainerCompatibilityCatalogTest {
    @Test
    fun `test loading HF rule from json`() {
        val catalog = ContainerCompatibilityCatalog.bundled()
        val rule = catalog.ruleFor(ContainerMaterial.GLASS, "81bd7e0c4db6b0e3033c5cdd2246d9ce5165d690790769ea72d024d1b5ff8571")
        assertNotNull(rule)
        assertEquals(ContainerCompatibilityEffect.DESTROY, rule.effect)
        assertEquals(30, rule.timeSeconds)
    }
}