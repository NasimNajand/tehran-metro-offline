package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.LineId
import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.Route
import com.nacm.tehranmetro.core.model.StationId

/** A [Route] with stations as dense ints and prefix sums of ride times. */
internal class IndexedRoute(
    val route: Route,
    val lineIdx: Int,
    val stations: IntArray,
) {
    /** `cumulative[i]` = ride seconds from position 0 to position i; |cum[j]-cum[i]| is the ride time between them. */
    val cumulative: IntArray = IntArray(stations.size).also { c ->
        for (i in 1 until c.size) c[i] = checkedSeconds(c[i - 1].toLong() + route.rideSeconds[i - 1])
    }
    val isLoop = stations.first() == stations.last()
    val positionCount = if (isLoop) stations.size - 1 else stations.size
    fun position(p: Int): Int = if (isLoop) Math.floorMod(p, positionCount) else p
    fun timeAt(p: Int): Long = if (isLoop) {
        Math.floorDiv(p, positionCount).toLong() * cumulative.last() + cumulative[position(p)]
    } else cumulative[p].toLong()
    val boardWait: Int get() = route.expectedWaitSeconds
}

/** Dense-int view of a [MetroNetwork] built once and reused by every query. */
internal class NetworkIndex(network: MetroNetwork) {
    val stationIds: List<StationId> = network.stations.map { it.id }
    val stationIdx: Map<StationId, Int> = stationIds.withIndex().associate { (i, id) -> id to i }
    val lineIds: List<LineId> = network.routes.map { it.lineId }.distinct()
    private val lineIdx: Map<LineId, Int> = lineIds.withIndex().associate { (i, id) -> id to i }
    val routes: List<IndexedRoute> = network.routes.map { r ->
        IndexedRoute(r, lineIdx.getValue(r.lineId), IntArray(r.stationIds.size) { stationIdx.getValue(r.stationIds[it]) })
    }
    val stationCount: Int get() = stationIds.size
    val lineCount: Int get() = lineIds.size

    private val walk = HashMap<Long, Int>()

    init {
        for (t in network.transfers) {
            val s = stationIdx.getValue(t.stationId)
            val a = lineIdx.getValue(t.fromLineId)
            val b = lineIdx.getValue(t.toLineId)
            walk.merge(key(s, a, b), t.walkSeconds, ::minOf)
            walk.merge(key(s, b, a), t.walkSeconds, ::minOf)
        }
    }

    private fun key(s: Int, a: Int, b: Int): Long = (s.toLong() * lineCount + a) * lineCount + b

    /** Walk seconds for changing from line [a] to line [b] at station [s], or [NO_TRANSFER]. */
    fun walkSeconds(s: Int, a: Int, b: Int): Int = walk[key(s, a, b)] ?: NO_TRANSFER

    companion object {
        const val NO_TRANSFER = -1
    }
}
