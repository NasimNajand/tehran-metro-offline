package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.Route
import com.nacm.tehranmetro.core.model.Station
import com.nacm.tehranmetro.core.model.Transfer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HandBuiltNetworksTest {
    private fun net(routes: List<Route>, transfers: List<Transfer> = emptyList()): MetroNetwork {
        val ids = routes.flatMap { it.stationIds }.distinct().sorted()
        return MetroNetwork(ids.map { Station(it, "فا-$it", "Synthetic $it", 0.0, 0.0) }, routes, transfers)
    }

    private fun route(id: String, line: String, ids: String, ride: List<Int>, headway: Int = 600) =
        Route(id, line, "#000000", ids.map { it.toString() }, headway, ride)

    private fun assertValid(network: MetroNetwork, journeys: List<Journey>, closed: Set<String> = emptySet()) =
        journeys.forEach { assertEquals(emptyList(), JourneyValidator.problems(network, it, closed)) }

    @Test
    fun straightLine() {
        val n = net(listOf(route("r", "L1", "ABCD", listOf(100, 110, 120))))
        val forward = plan(n, "A", "D").single()
        assertEquals(330, forward.totalSeconds)
        assertEquals(0, forward.transfers)
        val ride = forward.legs.single() as Leg.Ride
        assertEquals("D", ride.towardsTerminal)
        assertEquals(3, ride.stopsCount)
        val back = plan(n, "D", "B").single().legs.single() as Leg.Ride
        assertEquals("A", back.towardsTerminal)
        assertEquals(230, back.seconds)
        assertEquals(2, back.stopsCount)
        assertValid(n, listOf(forward))
    }

    @Test
    fun twoLinesCrossing() {
        val n = net(
            listOf(route("r1", "L1", "ABC", listOf(100, 100), headway = 300), route("r2", "L2", "DBE", listOf(50, 70), headway = 600)),
            listOf(Transfer("B", "L1", "L2", 60)),
        )
        val j = plan(n, "A", "E").single()
        assertEquals(100 + (60 + 300) + 70, j.totalSeconds)
        assertEquals(listOf(Leg.Transfer("B", 60, 300)), j.legs.filterIsInstance<Leg.Transfer>())
        assertEquals(1, j.transfers)
        // symmetric: E -> A uses the same declaration, and waits for L1 (headway 300 / 2)
        val back = plan(n, "E", "A").single()
        assertEquals(70 + (60 + 150) + 100, back.totalSeconds)
        assertValid(n, listOf(j, back))
    }

    @Test
    fun withoutTransferEntryLinesDoNotConnect() {
        val n = net(listOf(route("r1", "L1", "ABC", listOf(1, 1)), route("r2", "L2", "DBE", listOf(1, 1))))
        assertEquals(emptyList(), plan(n, "A", "E"))
    }

    @Test
    fun branch() {
        val n = net(
            listOf(
                route("trunk", "L1", "ABCD", listOf(100, 100, 100), headway = 200),
                route("branch", "L1", "ABE", listOf(100, 80), headway = 400),
            ),
            listOf(Transfer("B", "L1", "L1", 20)),
        )
        val direct = plan(n, "A", "E").single()
        assertEquals(180, direct.totalSeconds)
        assertEquals(0, direct.transfers)
        val change = plan(n, "D", "E").single()
        assertEquals(100 + 100 + (20 + 200) + 80, change.totalSeconds)
        assertEquals(1, change.transfers)
        assertEquals("branch", (change.legs.last() as Leg.Ride).routeId)
        assertValid(n, listOf(direct, change))
    }

    @Test
    fun loopTakesShorterDirection() {
        val n = net(listOf(route("loop", "L1", "ABCDA", listOf(100, 100, 100, 100))))
        val j = plan(n, "A", "D").single()
        assertEquals(100, j.totalSeconds) // backwards, one hop
        assertEquals(1, (j.legs.single() as Leg.Ride).stopsCount)
        assertEquals(200, plan(n, "A", "C").single().totalSeconds)
        assertValid(n, listOf(j))
    }

    @Test
    fun loopContinuesAcrossClosingStationInBothDirections() {
        val n = net(listOf(route("loop", "L1", "ABCDA", listOf(10, 100, 100, 10), headway = 0)))
        for ((from, to, positions) in listOf(Triple("B", "D", listOf(1, 0, 3)), Triple("D", "B", listOf(3, 0, 1)))) {
            val j = plan(n, from, to, maxTransfers = 0).single()
            val ride = j.legs.single() as Leg.Ride
            assertEquals(20, j.totalSeconds)
            assertEquals(0, j.transfers)
            assertEquals(2, ride.stopsCount)
            assertEquals(positions, ride.stopIndices)
            assertEquals(from == "D", ride.isForward)
            assertValid(n, listOf(j))
        }
        val throughClosedA = plan(n, "B", "D", closedStations = setOf("A")).single()
        assertEquals(20, throughClosedA.totalSeconds)
        assertEquals(1, (throughClosedA.legs.single() as Leg.Ride).stopsCount)
        assertValid(n, listOf(throughClosedA), setOf("A"))
    }

    @Test
    fun zeroTimeLoopTerminatesWithOneLapAtMost() {
        val n = net(listOf(route("loop", "L1", "ABCDA", listOf(0, 0, 0, 0), headway = 0)))
        val j = plan(n, "B", "D").single()
        assertEquals(0, j.totalSeconds)
        assertTrue((j.legs.single() as Leg.Ride).stopIndices.size <= 5)
        assertValid(n, listOf(j))
    }

    @Test
    fun overflowingTransferWalkAndWaitAreRejected() {
        val n = net(
            listOf(route("r1", "L1", "AB", listOf(5), 0), route("r2", "L2", "BC", listOf(7), 100)),
            listOf(Transfer("B", "L1", "L2", Int.MAX_VALUE)),
        )
        val error = assertFailsWith<PlanningException.TimeOutOfRange> { plan(n, "A", "C") }
        assertEquals(Int.MAX_VALUE.toLong() + 50, error.seconds)
    }

    @Test
    fun cumulativeRideAndJourneyTimesCannotOverflow() {
        val excessiveRoute = net(listOf(route("r", "L", "ABC", listOf(Int.MAX_VALUE, 1))))
        assertFailsWith<PlanningException.TimeOutOfRange> { RaptorPlanner(excessiveRoute) }
        val n = net(
            listOf(route("r1", "L1", "AB", listOf(Int.MAX_VALUE - 10), 0), route("r2", "L2", "BC", listOf(20), 0)),
            listOf(Transfer("B", "L1", "L2", 0)),
        )
        assertFailsWith<PlanningException.TimeOutOfRange> { plan(n, "A", "C") }
        assertFailsWith<PlanningException.TimeOutOfRange> { Leg.Transfer("B", Int.MAX_VALUE, 50).seconds }
        assertFailsWith<PlanningException.TimeOutOfRange> {
            Journey("A", "C", listOf(Leg.Transfer("A", Int.MAX_VALUE, 0), Leg.Transfer("B", 1, 0))).totalSeconds
        }
        val largest = net(listOf(route("r", "L", "AB", listOf(Int.MAX_VALUE), 0)))
        assertEquals(Int.MAX_VALUE, plan(largest, "A", "B").single().totalSeconds)
    }

    @Test
    fun overflowingMaxTransfersIsAnExplicitInputError() {
        val n = net(listOf(route("r", "L1", "AB", listOf(5))))
        val error = assertFailsWith<PlanningException.InvalidMaxTransfers> {
            plan(n, "A", "B", maxTransfers = Int.MAX_VALUE)
        }
        assertEquals(Int.MAX_VALUE, error.value)
        assertEquals(5, plan(n, "A", "B", maxTransfers = Int.MAX_VALUE - 1).single().totalSeconds)
    }

    @Test
    fun closedStationIsPassedThroughButNotUsable() {
        val n = net(listOf(route("r", "L1", "ABCD", listOf(100, 100, 100))))
        val closed = setOf("B")
        val j = plan(n, "A", "D", closedStations = closed).single()
        assertEquals(300, j.totalSeconds) // still costs ride time through B
        assertEquals(2, (j.legs.single() as Leg.Ride).stopsCount) // C, D (B not a stop)
        assertEquals(emptyList(), plan(n, "A", "B", closedStations = closed))
        assertEquals(emptyList(), plan(n, "B", "D", closedStations = closed))
        assertValid(n, listOf(j), closed)
    }

    @Test
    fun closedTransferStationForcesDetourOrUnreachable() {
        val n = net(
            listOf(
                route("fastA", "F1", "AC", listOf(10)),
                route("fastB", "F2", "CE", listOf(10)),
                route("slowA", "S1", "AB", listOf(100)),
                route("slowB", "S2", "BE", listOf(100)),
            ),
            listOf(Transfer("C", "F1", "F2", 0), Transfer("B", "S1", "S2", 0)),
        )
        val open = plan(n, "A", "E", maxTransfers = 2)
        assertEquals(listOf(20 + 300), open.map { it.totalSeconds }) // via C, wait 300 for F2
        assertEquals("C", (open.single().legs[1] as Leg.Transfer).at)
        val closedC = setOf("C")
        val detour = plan(n, "A", "E", closedStations = closedC).single()
        assertEquals(1, detour.transfers)
        assertEquals("B", (detour.legs[1] as Leg.Transfer).at) // F1 cannot be changed at C any more
        assertEquals(200 + 300, detour.totalSeconds)
        assertValid(n, listOf(detour), closedC)
        assertEquals(emptyList(), plan(n, "A", "E", closedStations = setOf("B", "C")))
    }

    @Test
    fun transferOnlyWorthItWithHigherMaxTransfers() {
        val n = net(
            listOf(
                route("slow", "S", "AD", listOf(1000)),
                route("f1", "F1", "AB", listOf(50), headway = 20),
                route("f2", "F2", "BC", listOf(50), headway = 20),
                route("f3", "F3", "CD", listOf(50), headway = 20),
            ),
            listOf(Transfer("B", "F1", "F2", 10), Transfer("C", "F2", "F3", 10)),
        )
        for (t in 0..1) {
            val js = plan(n, "A", "D", maxTransfers = t)
            assertEquals(listOf(1000), js.map { it.totalSeconds }, "maxTransfers=$t")
        }
        val js = plan(n, "A", "D", maxTransfers = 2)
        assertEquals(listOf(1000 to 0, 190 to 2), js.map { it.totalSeconds to it.transfers })
        assertValid(n, js)
    }

    @Test
    fun paretoKeepsFasterJourneysWithMoreTransfersOnly() {
        // 1 transfer is 400, 0 transfers is 300 -> the transfer journey is dominated and must not be returned
        val n = net(
            listOf(
                route("direct", "D", "AZ", listOf(300)),
                route("a", "A", "AM", listOf(100), headway = 0),
                route("b", "B", "MZ", listOf(300), headway = 0),
            ),
            listOf(Transfer("M", "A", "B", 0)),
        )
        assertEquals(listOf(300 to 0), plan(n, "A", "Z").map { it.totalSeconds to it.transfers })
    }

    @Test
    fun edgeCases() {
        val n = net(listOf(route("r1", "L1", "AB", listOf(5)), route("r2", "L2", "CD", listOf(5))))
        val same = plan(n, "A", "A").single()
        assertEquals(0, same.totalSeconds)
        assertTrue(same.legs.isEmpty())
        assertEquals(emptyList(), plan(n, "A", "D")) // unreachable
        assertEquals(PlanningException.UnknownStation::class, assertFailsWith<PlanningException.UnknownStation> { plan(n, "X", "A") }::class)
        assertEquals("Y", assertFailsWith<PlanningException.UnknownStation> { plan(n, "A", "Y") }.stationId)
        assertFailsWith<PlanningException.UnknownStation> { plan(n, "A", "B", closedStations = setOf("Q")) }
        assertFailsWith<PlanningException.InvalidMaxTransfers> { plan(n, "A", "B", maxTransfers = -1) }
        assertEquals(emptyList(), plan(n, "A", "A", closedStations = setOf("A")))
    }
}
