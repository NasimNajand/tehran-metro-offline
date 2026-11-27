package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.StationId

/** Independent structural validation of a [Journey] against a network. Returns problems (empty = valid). */
object JourneyValidator {
    fun problems(network: MetroNetwork, journey: Journey, closed: Set<StationId> = emptySet()): List<String> {
        val out = ArrayList<String>()
        val legs = journey.legs
        if (legs.isEmpty()) {
            if (journey.from != journey.to) out += "empty journey between different stations"
            return out
        }
        if (legs.first() !is Leg.Ride || legs.last() !is Leg.Ride) out += "must start and end with a ride"
        var at = journey.from
        var prevRide: Leg.Ride? = null
        legs.forEachIndexed { i, leg ->
            when (leg) {
                is Leg.Ride -> {
                    if (leg.boardAt != at) out += "leg $i boards at ${leg.boardAt} but rider is at $at"
                    if (leg.boardAt in closed) out += "leg $i boards at closed ${leg.boardAt}"
                    if (leg.alightAt in closed) out += "leg $i alights at closed ${leg.alightAt}"
                    if (!rideMatchesRoute(network, leg, closed)) out += "leg $i is not a real ride: $leg"
                    if (i > 0 && legs[i - 1] !is Leg.Transfer) out += "leg $i follows a ride without a transfer"
                    at = leg.alightAt
                    prevRide = leg
                }
                is Leg.Transfer -> {
                    if (leg.at != at) out += "transfer $i at ${leg.at} but rider is at $at"
                    if (leg.at in closed) out += "transfer at closed ${leg.at}"
                    val next = legs.getOrNull(i + 1) as? Leg.Ride
                    if (prevRide == null || next == null) out += "transfer $i not between rides"
                    else out += transferProblems(network, leg, prevRide!!, next, i)
                }
            }
        }
        if (at != journey.to) out += "journey ends at $at, expected ${journey.to}"
        return out
    }

    private fun transferProblems(network: MetroNetwork, t: Leg.Transfer, from: Leg.Ride, to: Leg.Ride, i: Int): List<String> {
        val walks = network.transfers.filter {
            it.stationId == t.at &&
                ((it.fromLineId == from.lineId && it.toLineId == to.lineId) || (it.fromLineId == to.lineId && it.toLineId == from.lineId))
        }.map { it.walkSeconds }
        val out = ArrayList<String>()
        if (walks.isEmpty()) out += "transfer $i at ${t.at} has no Transfer entry for ${from.lineId}->${to.lineId}"
        else if (t.walkSeconds !in walks) out += "transfer $i walk ${t.walkSeconds} not in $walks"
        val wait = network.routes.first { it.id == to.routeId }.headwaySeconds / 2
        if (t.waitSeconds != wait) out += "transfer $i wait ${t.waitSeconds} != headway/2 = $wait"
        return out
    }

    /** Validate the exact itinerary independently, including adjacent positions across a loop seam. */
    private fun rideMatchesRoute(network: MetroNetwork, leg: Leg.Ride, closed: Set<StationId>): Boolean {
        val route = network.routes.firstOrNull { it.id == leg.routeId && it.lineId == leg.lineId } ?: return false
        val st = route.stationIds
        val loop = st.first() == st.last()
        val size = if (loop) st.size - 1 else st.size
        val positions = leg.stopIndices
        if (positions.size < 2 || positions.any { it !in 0 until size }) return false
        if (loop && positions.size > size + 1) return false
        if (st[positions.first()] != leg.boardAt || st[positions.last()] != leg.alightAt) return false
        val dir = if (leg.isForward) 1 else -1
        var seconds = 0L
        for ((a, b) in positions.zipWithNext()) {
            val expected = if (loop) Math.floorMod(a + dir, size) else a + dir
            if (b != expected) return false
            val segment = if (leg.isForward) a else b
            seconds += route.rideSeconds[segment]
        }
        val stops = positions.drop(1).count { st[it] !in closed }
        val terminal = if (leg.isForward) route.forwardTerminal else route.backwardTerminal
        return terminal == leg.towardsTerminal && seconds == leg.seconds.toLong() && stops == leg.stopsCount
    }
}
