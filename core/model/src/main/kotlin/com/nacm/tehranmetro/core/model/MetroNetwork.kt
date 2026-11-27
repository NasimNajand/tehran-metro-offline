package com.nacm.tehranmetro.core.model

/**
 * An immutable, validated metro network.
 *
 * Construction throws a [NetworkValidationException] subtype for: duplicate station or route
 * ids, unknown station/line ids, routes with fewer than 2 stations or a station repeated
 * consecutively, `rideSeconds` size mismatch, negative times, and transfers at stations not
 * served by the named lines.
 *
 * Cost model (see [Route] and [Transfer]): ride time is the sum of `rideSeconds`; a line
 * change costs `walkSeconds + headwaySeconds / 2` of the route boarded; staying on a route
 * is free of wait; the first boarding has no wait.
 */
data class MetroNetwork(
    val stations: List<Station>,
    val routes: List<Route>,
    val transfers: List<Transfer>,
) {
    init {
        validate()
    }

    private fun validate() {
        val stationIds = HashSet<StationId>()
        for (s in stations) if (!stationIds.add(s.id)) throw NetworkValidationException.DuplicateStationId(s.id)
        val routeIds = HashSet<RouteId>()
        for (r in routes) {
            if (!routeIds.add(r.id)) throw NetworkValidationException.DuplicateRouteId(r.id)
            validateRoute(r, stationIds)
        }
        val servedBy = HashMap<LineId, MutableSet<StationId>>()
        for (r in routes) servedBy.getOrPut(r.lineId) { HashSet() }.addAll(r.stationIds)
        for (t in transfers) validateTransfer(t, stationIds, servedBy)
    }

    private fun validateRoute(r: Route, stationIds: Set<StationId>) {
        if (r.stationIds.size < 2) throw NetworkValidationException.RouteTooShort(r.id, r.stationIds.size)
        for (id in r.stationIds) {
            if (id !in stationIds) throw NetworkValidationException.UnknownStation(id, "route '${r.id}'")
        }
        r.stationIds.zipWithNext().forEach { (a, b) ->
            if (a == b) throw NetworkValidationException.RepeatedConsecutiveStation(r.id, a)
        }
        val expected = r.stationIds.size - 1
        if (r.rideSeconds.size != expected) {
            throw NetworkValidationException.RideSecondsSizeMismatch(r.id, expected, r.rideSeconds.size)
        }
        r.rideSeconds.forEachIndexed { i, v ->
            if (v < 0) throw NetworkValidationException.NegativeTime("rideSeconds[$i] of route '${r.id}'", v)
        }
        if (r.headwaySeconds < 0) {
            throw NetworkValidationException.NegativeTime("headwaySeconds of route '${r.id}'", r.headwaySeconds)
        }
    }

    private fun validateTransfer(
        t: Transfer,
        stationIds: Set<StationId>,
        servedBy: Map<LineId, Set<StationId>>,
    ) {
        val where = "transfer at '${t.stationId}' (${t.fromLineId} -> ${t.toLineId})"
        if (t.stationId !in stationIds) throw NetworkValidationException.UnknownStation(t.stationId, where)
        if (t.walkSeconds < 0) throw NetworkValidationException.NegativeTime("walkSeconds of $where", t.walkSeconds)
        for (line in listOf(t.fromLineId, t.toLineId)) {
            val served = servedBy[line] ?: throw NetworkValidationException.UnknownLine(line, where)
            if (t.stationId !in served) throw NetworkValidationException.TransferLineNotAtStation(t.stationId, line)
        }
    }
}
