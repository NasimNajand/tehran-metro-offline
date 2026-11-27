package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.StationId

/** Typed failure of a planning request. Unreachable destinations are NOT errors (empty result). */
sealed class PlanningException(message: String) : IllegalArgumentException(message) {
    /** [stationId] (the origin, destination or a closed station) is not in the network. */
    class UnknownStation(val stationId: StationId) :
        PlanningException("Unknown station id '$stationId'")

    /** `maxTransfers` cannot be converted to a positive Int round count. */
    class InvalidMaxTransfers(val value: Int) :
        PlanningException("maxTransfers must be in 0..${Int.MAX_VALUE - 1} but was $value")

    /** A duration cannot be represented by the public Int-seconds journey model. */
    class TimeOutOfRange(val seconds: Long) :
        PlanningException("Duration must be in 0..${Int.MAX_VALUE} seconds but was $seconds")
}

internal fun checkedSeconds(seconds: Long): Int {
    if (seconds !in 0..Int.MAX_VALUE.toLong()) throw PlanningException.TimeOutOfRange(seconds)
    return seconds.toInt()
}
