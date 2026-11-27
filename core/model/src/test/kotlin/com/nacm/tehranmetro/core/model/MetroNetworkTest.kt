package com.nacm.tehranmetro.core.model

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MetroNetworkTest {
    private fun station(id: String) = Station(id, "fa-$id", "Station $id", 0.0, 0.0)
    private val stations = listOf(station("A"), station("B"), station("C"))
    private fun route(
        id: String = "r1",
        line: String = "L1",
        ids: List<String> = listOf("A", "B", "C"),
        headway: Int = 300,
        ride: List<Int> = List(ids.size - 1) { 100 },
    ) = Route(id, line, "#112233", ids, headway, ride)

    private fun net(
        routes: List<Route> = listOf(route()),
        transfers: List<Transfer> = emptyList(),
        sts: List<Station> = stations,
    ) = MetroNetwork(sts, routes, transfers)

    @Test
    fun validNetworkIsAccepted() {
        val n = net(
            routes = listOf(route(), route("r2", "L2", listOf("A", "C"))),
            transfers = listOf(Transfer("A", "L1", "L2", 30), Transfer("C", "L1", "L1", 0)),
        )
        assertNotNull(n)
    }

    @Test
    fun loopRouteWithRepeatedFirstStationIsAccepted() {
        net(routes = listOf(route(ids = listOf("A", "B", "C", "A"))))
    }

    @Test
    fun duplicateStationId() {
        assertFailsWith<NetworkValidationException.DuplicateStationId> { net(sts = stations + station("A")) }
    }

    @Test
    fun duplicateRouteId() {
        assertFailsWith<NetworkValidationException.DuplicateRouteId> { net(routes = listOf(route(), route())) }
    }

    @Test
    fun unknownStationInRoute() {
        val e = assertFailsWith<NetworkValidationException.UnknownStation> {
            net(routes = listOf(route(ids = listOf("A", "Z"))))
        }
        assertTrue("'Z'" in e.message!! && "r1" in e.message!!)
    }

    @Test
    fun unknownStationInTransfer() {
        assertFailsWith<NetworkValidationException.UnknownStation> {
            net(transfers = listOf(Transfer("Z", "L1", "L1", 0)))
        }
    }

    @Test
    fun unknownLineInTransfer() {
        assertFailsWith<NetworkValidationException.UnknownLine> {
            net(transfers = listOf(Transfer("A", "L1", "NOPE", 0)))
        }
    }

    @Test
    fun transferLineNotServingStation() {
        assertFailsWith<NetworkValidationException.TransferLineNotAtStation> {
            net(
                routes = listOf(route(), route("r2", "L2", listOf("A", "B"))),
                transfers = listOf(Transfer("C", "L1", "L2", 0)),
            )
        }
    }

    @Test
    fun routeWithFewerThanTwoStations() {
        assertFailsWith<NetworkValidationException.RouteTooShort> {
            net(routes = listOf(route(ids = listOf("A"), ride = emptyList())))
        }
    }

    @Test
    fun repeatedConsecutiveStation() {
        assertFailsWith<NetworkValidationException.RepeatedConsecutiveStation> {
            net(routes = listOf(route(ids = listOf("A", "A", "B"))))
        }
    }

    @Test
    fun rideSecondsSizeMismatch() {
        assertFailsWith<NetworkValidationException.RideSecondsSizeMismatch> {
            net(routes = listOf(route(ride = listOf(100))))
        }
    }

    @Test
    fun negativeTimes() {
        assertFailsWith<NetworkValidationException.NegativeTime> { net(routes = listOf(route(ride = listOf(100, -1)))) }
        assertFailsWith<NetworkValidationException.NegativeTime> { net(routes = listOf(route(headway = -5))) }
        assertFailsWith<NetworkValidationException.NegativeTime> {
            net(transfers = listOf(Transfer("A", "L1", "L1", -1)))
        }
    }

    @Test
    fun routeExposesTerminalsAndWait() {
        val r = route(headway = 301)
        assertTrue(r.forwardTerminal == "C" && r.backwardTerminal == "A" && r.expectedWaitSeconds == 150)
    }
}
