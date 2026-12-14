package io.github.antonovichkorp.chemmod.core.retrosynthesis

import io.github.antonovichkorp.chemmod.core.Molecule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Acceptance tests for Phase 5.1 (TCP/Protobuf sidecar + bidirectional BFS/A* + fault isolation),
 * 5.2 (offline last-step heuristic fallback), and 5.3 (<= 2 s cached response + anti-spoiler).
 */
class RetrosynthesisSidecarTest {
    private val ethanol = Molecule.fromSMILESlike("CCO")
    private val acetaldehyde = Molecule.fromSMILESlike("CC=O")
    private val aceticAcid = Molecule.fromSMILESlike("CC(=O)O")
    private val oxygen = Molecule.fromSMILESlike("O=O")
    private val hydrogen = Molecule.fromSMILESlike("[H][H]")

    @Test
    fun `protobuf wire protocol round-trips request and response cleanly`() {
        val req = RetrosynthesisRequest.forMolecule(
            target = aceticAcid,
            available = listOf(acetaldehyde, oxygen),
            maxDepth = 3,
            maxRoutes = 2,
            antiSpoiler = true,
            timeoutMillis = 1200,
        )
        val decodedReq = RetrosynthesisProtocol.decodeRequest(RetrosynthesisProtocol.encodeRequest(req))
        assertEquals(req, decodedReq)

        val step = SynthesisStep(
            ruleId = "chemmod:aldehyde_oxidation",
            reactantSmiles = listOf("CC=O", "O=O"),
            productSmiles = listOf("CC(=O)O"),
            equation = "2 C2H4O + O2 -> 2 C2H4O2",
        )
        val res = RetrosynthesisResult(
            routes = listOf(SynthesisRoute(listOf(step), 1.0)),
            source = RouteSource.SIDECAR,
            simplified = false,
            elapsedMicros = 250L,
        )
        val decodedRes = RetrosynthesisProtocol.decodeResponse(RetrosynthesisProtocol.encodeResponse(res))
        assertEquals(res.routes, decodedRes.routes)
        assertEquals(res.simplified, decodedRes.simplified)
        assertEquals(res.source, decodedRes.source)
    }

    @Test
    fun `live TCP sidecar plans multi-step synthesis and serves subsequent query from cache within 2s`() {
        val solver = RetrosynthesisSolver()
        RetrosynthesisSidecarServer(solver = solver, port = 0).use { server ->
            val client = RetrosynthesisSidecarClient(host = "127.0.0.1", port = server.localPort)
            val request = RetrosynthesisRequest.forMolecule(
                target = aceticAcid,
                available = listOf(ethanol, oxygen),
                maxDepth = 3,
                maxRoutes = 3,
                antiSpoiler = false,
                timeoutMillis = 2000,
            )

            val first = client.plan(request)
            assertTrue(first.hasRoute, "sidecar must find ethanol -> acetaldehyde -> acetic acid route")
            assertEquals(RouteSource.SIDECAR, first.source)
            assertFalse(first.simplified)
            assertTrue(first.elapsedMicros < 2_000_000L, "response exceeded 2 s: ${first.elapsedMicros} us")
            assertTrue(first.routes.any { it.stepCount == 2 }, "expected 2-step route from ethanol to acetic acid")

            // Second identical query hits the sidecar cache
            val second = client.plan(request)
            assertEquals(RouteSource.CACHE, second.source)
            assertEquals(first.routes, second.routes)
            assertTrue(second.elapsedMicros < 2_000_000L)
        }
    }

    @Test
    fun `killed sidecar isolates failure and returns 5_2 offline fallback marked simplified`() {
        val solver = RetrosynthesisSolver()
        val server = RetrosynthesisSidecarServer(solver = solver, port = 0)
        val port = server.localPort
        // Kill the sidecar before the client queries
        server.close()
        assertFalse(server.isRunning)

        val client = RetrosynthesisSidecarClient(
            host = "127.0.0.1",
            port = port,
            connectTimeoutMillis = 100,
            readTimeoutMillis = 200,
            fallbackSolver = solver,
        )
        val request = RetrosynthesisRequest.forMolecule(
            target = aceticAcid,
            available = listOf(acetaldehyde, oxygen),
            maxDepth = 3,
            maxRoutes = 2,
            antiSpoiler = true,
        )

        val result = client.plan(request)
        assertTrue(result.hasRoute, "offline fallback must still find 1-step aldehyde oxidation route")
        assertEquals(RouteSource.OFFLINE_FALLBACK, result.source)
        assertTrue(result.simplified, "offline fallback route must be marked simplified=true")
        assertEquals(1, result.routes.first().stepCount)
    }

    @Test
    fun `anti-spoiler blocks multi-step routes through undiscovered intermediates`() {
        val solver = RetrosynthesisSolver()
        // Player knows ethanol + O2, has NOT yet discovered acetaldehyde (CC=O)
        val antiSpoilerReq = RetrosynthesisRequest.forMolecule(
            target = aceticAcid,
            available = listOf(ethanol, oxygen, hydrogen),
            maxDepth = 3,
            maxRoutes = 2,
            antiSpoiler = true,
        )
        val hidden = solver.plan(antiSpoilerReq)
        assertFalse(hidden.hasRoute, "anti-spoiler must not reveal routes through undiscovered acetaldehyde")

        // Once acetaldehyde is discovered, anti-spoiler allows the route
        val unlockedReq = RetrosynthesisRequest.forMolecule(
            target = aceticAcid,
            available = listOf(ethanol, acetaldehyde, oxygen),
            maxDepth = 3,
            maxRoutes = 2,
            antiSpoiler = true,
        )
        val unlocked = solver.plan(unlockedReq)
        assertTrue(unlocked.hasRoute, "route must unlock once intermediate acetaldehyde is discovered")
    }
}
