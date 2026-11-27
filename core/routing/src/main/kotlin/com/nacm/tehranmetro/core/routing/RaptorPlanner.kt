package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.StationId

/**
 * RAPTOR journey planner for a frequency-based network (no timetables).
 *
 * **Cost model.** Riding costs the summed `rideSeconds` (pass-through of closed stations
 * included). The first boarding is free of wait. Changing line at a station costs the matching
 * `Transfer.walkSeconds` plus `headwaySeconds / 2` of the route boarded. Staying on a route
 * costs no wait. Closed stations can't be boarded at, alighted at or transferred at.
 *
 * **Rounds.** `best[k][cell]` is the minimum time to reach a cell using at most k rides
 * (k - 1 transfers); round k reads only round k-1. Because transfer cost depends on the line
 * you arrived on, a cell is a (station, arrival line) pair, plus one synthetic "origin" column
 * for the starting station (boarding any route there is free). Each round: take the stations
 * improved in the previous round, scan every route from the first (forward) / last (backward)
 * marked position, carrying the cheapest boarding found so far, and relax arrivals.
 * Every improved cell stores a back-pointer, so journeys are reconstructed, never recomputed.
 *
 * Build one planner per network (it indexes the network once); queries are pure and thread-safe.
 */
class RaptorPlanner(network: MetroNetwork) {
    private val index = NetworkIndex(network)

    /**
     * Pareto-optimal journeys over (total seconds, transfers), sorted by ascending transfers
     * (hence strictly descending seconds). Empty if [to] is unreachable, or if [from]/[to] is closed.
     * If [from] == [to] (and open) the result is one journey with no legs.
     *
     * @param maxTransfers largest number of line changes considered (0..Int.MAX_VALUE - 1).
     * @throws PlanningException.UnknownStation if [from], [to] or a closed id is unknown.
     * @throws PlanningException.InvalidMaxTransfers if [maxTransfers] is outside the supported range.
     */
    fun plan(
        from: StationId,
        to: StationId,
        maxTransfers: Int = 4,
        closedStations: Set<StationId> = emptySet(),
    ): List<Journey> {
        if (maxTransfers !in 0 until Int.MAX_VALUE) throw PlanningException.InvalidMaxTransfers(maxTransfers)
        val origin = index.stationIdx[from] ?: throw PlanningException.UnknownStation(from)
        val target = index.stationIdx[to] ?: throw PlanningException.UnknownStation(to)
        val closed = BooleanArray(index.stationCount)
        for (id in closedStations) closed[index.stationIdx[id] ?: throw PlanningException.UnknownStation(id)] = true
        if (closed[origin] || closed[target]) return emptyList()
        if (origin == target) return listOf(Journey(from, to, emptyList()))

        val search = RaptorSearch(index, closed, origin, maxTransfers + 1)
        search.run()
        return paretoJourneys(search, from, to, target)
    }

    private fun paretoJourneys(search: RaptorSearch, from: StationId, to: StationId, target: Int): List<Journey> {
        val result = ArrayList<Journey>()
        var bestSoFar = RaptorSearch.INF
        for (round in 1..search.roundsRun) {
            val cell = search.bestCell(round, target)
            val time = search.times[round][cell]
            if (time < bestSoFar) {
                bestSoFar = time
                result += Journey(from, to, search.reconstruct(round, cell))
            }
        }
        return result.sortedBy { it.transfers }.let(::dropDominated)
    }

    private fun dropDominated(journeys: List<Journey>): List<Journey> =
        journeys.filter { j ->
            journeys.none { o ->
                o !== j && o.totalSeconds <= j.totalSeconds && o.transfers <= j.transfers &&
                    (o.totalSeconds < j.totalSeconds || o.transfers < j.transfers)
            }
        }
}

/**
 * Plans journeys on [network]; see [RaptorPlanner.plan] for semantics and cost model.
 * Convenience wrapper that indexes the network on every call; reuse a [RaptorPlanner] for many queries.
 */
fun plan(
    network: MetroNetwork,
    from: StationId,
    to: StationId,
    maxTransfers: Int = 4,
    closedStations: Set<StationId> = emptySet(),
): List<Journey> = RaptorPlanner(network).plan(from, to, maxTransfers, closedStations)
