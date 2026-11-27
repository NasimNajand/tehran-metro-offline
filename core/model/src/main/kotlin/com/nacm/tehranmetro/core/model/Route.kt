package com.nacm.tehranmetro.core.model

/**
 * One direction-less service pattern of a line: an ORDERED list of stations that a train
 * serves. A line with branches is modelled as several routes sharing the same [lineId].
 *
 * Every route can be travelled in both directions; a direction is identified by its terminal
 * station ("towards X"): travelling in list order is towards [forwardTerminal], travelling in
 * reverse is towards [backwardTerminal]. A loop repeats its first station as its last one;
 * trains continue through that closing station in either direction without another boarding.
 *
 * Cost model: riding between consecutive stations `i` and `i+1` costs `rideSeconds[i]` in
 * either direction. Staying on the same route costs no extra wait. The expected wait when
 * *boarding after a line change* is `headwaySeconds / 2` (integer division).
 *
 * @property colour display colour as a hex string such as "#E53935"; opaque to routing.
 * @property rideSeconds size must be `stationIds.size - 1`.
 */
data class Route(
    val id: RouteId,
    val lineId: LineId,
    val colour: String,
    val stationIds: List<StationId>,
    val headwaySeconds: Int,
    val rideSeconds: List<Int>,
) {
    /** Terminal reached when travelling in list order. */
    val forwardTerminal: StationId get() = stationIds.last()

    /** Terminal reached when travelling against list order. */
    val backwardTerminal: StationId get() = stationIds.first()

    /** Expected wait (seconds) when boarding this route after a transfer: `headwaySeconds / 2`. */
    val expectedWaitSeconds: Int get() = headwaySeconds / 2
}

/**
 * A permitted line change at [stationId] between [fromLineId] and [toLineId].
 *
 * Cost model: changing line costs [walkSeconds] plus the expected wait of the route boarded
 * ([Route.expectedWaitSeconds]). Transfers are symmetric: a declaration for (A -> B) also
 * permits (B -> A) with the same walk time; if both directions are declared the smaller walk
 * time wins. `fromLineId == toLineId` is allowed and models a change between two branch routes
 * of the same line. Without a matching transfer, no change of route is possible at a station.
 */
data class Transfer(
    val stationId: StationId,
    val fromLineId: LineId,
    val toLineId: LineId,
    val walkSeconds: Int,
)
