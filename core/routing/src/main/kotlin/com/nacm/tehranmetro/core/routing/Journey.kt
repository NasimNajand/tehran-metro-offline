package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.LineId
import com.nacm.tehranmetro.core.model.RouteId
import com.nacm.tehranmetro.core.model.StationId

/**
 * One step of a [Journey].
 *
 * Cost model: a [Ride] costs the sum of `rideSeconds` of every segment travelled (including
 * segments through closed stations, where the train does not stop); a [Transfer] costs
 * `walkSeconds + waitSeconds` where the wait is half the headway of the route boarded next.
 */
sealed interface Leg {
    /** Time spent on this leg. */
    val seconds: Int

    /**
     * Staying on [routeId] of [lineId] from [boardAt] to [alightAt], heading [towardsTerminal].
     * [stopsCount] is the number of stops the train makes after boarding, up to and including
     * [alightAt]; closed stations it passes through are not counted.
     */
    data class Ride(
        val lineId: LineId,
        val routeId: RouteId,
        val boardAt: StationId,
        val alightAt: StationId,
        val towardsTerminal: StationId,
        val stopsCount: Int,
        override val seconds: Int,
        /** Exact ordered route positions, including pass-throughs; loop closing station uses index 0. */
        val stopIndices: List<Int>,
        /** Explicit because index order alone does not identify direction across a loop seam. */
        val isForward: Boolean,
    ) : Leg

    /** Changing line at [at]: [walkSeconds] on foot plus [waitSeconds] (headway / 2) for the next train. */
    data class Transfer(
        val at: StationId,
        val walkSeconds: Int,
        val waitSeconds: Int,
    ) : Leg {
        override val seconds: Int get() = checkedSeconds(walkSeconds.toLong() + waitSeconds)
    }
}

/**
 * A complete trip from [from] to [to]. Rides and transfers alternate, starting and ending with
 * a ride; a journey from a station to itself has no legs and costs 0.
 */
data class Journey(
    val from: StationId,
    val to: StationId,
    val legs: List<Leg>,
) {
    /** Sum of all leg times (ride + walk + expected wait). */
    val totalSeconds: Int get() = checkedSeconds(legs.sumOf { it.seconds.toLong() })

    /** Number of line changes. */
    val transfers: Int get() = legs.count { it is Leg.Transfer }
}
