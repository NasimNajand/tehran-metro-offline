package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.StationId
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RandomNetworkPropertyTest {
    private val networkCount = 600
    private val largeMaxTransfers = 60

    @Test
    fun raptorMatchesDijkstraAndReturnsValidParetoJourneys() {
        var pairs = 0
        var journeysChecked = 0
        for (seed in 1L..networkCount) {
            val network = RandomNetworks.generate(seed)
            val rnd = Random(seed * 31)
            val ids = network.stations.map { it.id }
            val closed: Set<StationId> = if (seed % 3 == 0L) ids.shuffled(rnd).take(rnd.nextInt(1, 4)).toSet() else emptySet()
            val planner = RaptorPlanner(network)
            val reference = ids.associateWith { ReferenceDijkstra.bestSeconds(network, it, closed) }
            val limited = (0..3).associateWith { k -> ids.associateWith { ReferenceDijkstra.bestSeconds(network, it, closed, k) } }

            for (from in ids) for (to in ids) {
                if (from == to) continue
                pairs++
                val ctx = "seed=$seed $from->$to closed=$closed"
                val journeys = planner.plan(from, to, largeMaxTransfers, closed)
                val expected = reference.getValue(from)[to]
                assertEquals(expected, journeys.minOfOrNull { it.totalSeconds }, "best time: $ctx")
                for (j in journeys) {
                    assertEquals(emptyList(), JourneyValidator.problems(network, j, closed), "validity: $ctx $j")
                    journeysChecked++
                }
                assertNoDominated(journeys, ctx)
                assertTransferLevelsMatch(planner, limited, from, to, closed, ctx)
            }
        }
        println("property test: $networkCount networks, $pairs station pairs, $journeysChecked journeys checked")
        assertTrue(pairs > 10_000 && journeysChecked > 1_000, "generator produced too little to be meaningful")
    }

    private fun assertNoDominated(journeys: List<Journey>, ctx: String) {
        for (a in journeys) for (b in journeys) {
            if (a === b) continue
            val dominates = b.totalSeconds <= a.totalSeconds && b.transfers <= a.transfers &&
                (b.totalSeconds < a.totalSeconds || b.transfers < a.transfers)
            assertTrue(!dominates, "dominated journey: $ctx $a is dominated by $b")
        }
        assertEquals(journeys.sortedBy { it.transfers }, journeys, "sorted by transfers: $ctx")
    }

    /** With maxTransfers=k, the best RAPTOR time equals layered Dijkstra's best with at most k transfers. */
    private fun assertTransferLevelsMatch(
        planner: RaptorPlanner,
        limited: Map<Int, Map<StationId, Map<StationId, Int>>>,
        from: StationId,
        to: StationId,
        closed: Set<StationId>,
        ctx: String,
    ) {
        for (k in 0..3) {
            val raptor = planner.plan(from, to, k, closed)
            assertEquals(limited.getValue(k).getValue(from)[to], raptor.minOfOrNull { it.totalSeconds }, "maxTransfers=$k: $ctx")
            assertTrue(raptor.all { it.transfers <= k }, "transfers within $k: $ctx")
        }
    }
}
