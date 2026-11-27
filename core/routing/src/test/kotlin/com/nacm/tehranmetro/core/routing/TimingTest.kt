package com.nacm.tehranmetro.core.routing

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

class TimingTest {
    @Test
    fun printAveragePlanTimeOnLargeNetwork() {
        val config = RandomNetworks.Config(stations = 300..300, lines = 25..25, routeLength = 15..40, branchChance = 0.5, transferChance = 1.0)
        val network = RandomNetworks.generate(seed = 2024, config = config)
        val planner = RaptorPlanner(network)
        val ids = network.stations.map { it.id }
        val rnd = Random(7)
        val queries = List(2000) { ids[rnd.nextInt(ids.size)] to ids[rnd.nextInt(ids.size)] }
        repeat(2) { queries.take(500).forEach { (a, b) -> planner.plan(a, b) } } // warm-up
        val start = System.nanoTime()
        var found = 0
        for ((a, b) in queries) found += planner.plan(a, b).size
        val avgMicros = (System.nanoTime() - start) / 1000.0 / queries.size
        println("TIMING: ${network.stations.size} stations, ${network.routes.size} routes, ${network.transfers.size} transfers; " +
            "average plan() = %.1f us over ${queries.size} random queries (maxTransfers=4)".format(avgMicros))
        val reachable = queries.count { (a, b) -> a != b && planner.plan(a, b).isNotEmpty() }
        println("TIMING: $reachable of ${queries.size} queries had a journey; avg journeys per query = %.2f".format(found.toDouble() / queries.size))
        assertTrue(reachable > queries.size / 2, "timing network should be mostly connected")
    }
}
