package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.StationId
import java.util.PriorityQueue

/**
 * Plain Dijkstra over the expanded graph whose nodes are (route, position, transfersUsed, direction).
 * Same cost model as RAPTOR but written independently (no shared index code). Used only to verify RAPTOR.
 *
 * Edges: ride to the adjacent position (cost = segment time; closed stations are passed through);
 * change route at an OPEN station via a declared transfer (cost = walk + headway/2 of the new route).
 * Start nodes: every position of the origin on every route, cost 0.
 *
 * The direction component keeps the graph faithful to what a ride leg is: a ride moves in ONE
 * direction along ONE route (no turning around mid-ride), and a transfer can only follow a ride
 * (you cannot "change line" twice at a station without riding in between, nor ride out and back to
 * reset that). Direction is NONE right after boarding, then FORWARD or BACKWARD.
 */
object ReferenceDijkstra {
    private data class Entry(val node: Int, val dist: Int)

    private const val NONE = 0
    private const val FORWARD = 1
    private const val BACKWARD = 2

    /**
     * Best seconds from [from] to every reachable station using at most [maxTransfers] transfers
     * (unlimited when null). Stations that are closed or unreachable are absent.
     */
    fun bestSeconds(
        network: MetroNetwork,
        from: StationId,
        closed: Set<StationId> = emptySet(),
        maxTransfers: Int? = null,
    ): Map<StationId, Int> {
        if (from in closed) return emptyMap()
        val layers = if (maxTransfers == null) 1 else maxTransfers + 1
        val base = IntArray(network.routes.size + 1)
        for (r in network.routes.indices) base[r + 1] = base[r] + network.routes[r].stationIds.size
        val perState = base.last()
        // state = layer * 3 + direction
        val dist = IntArray(perState * layers * 3) { Int.MAX_VALUE }
        val queue = PriorityQueue<Entry>(compareBy { it.dist })

        val atStation = HashMap<StationId, MutableList<Pair<Int, Int>>>() // station -> (route, pos)
        network.routes.forEachIndexed { r, route ->
            route.stationIds.forEachIndexed { p, s -> atStation.getOrPut(s) { ArrayList() } += r to p }
        }
        val walk = HashMap<Triple<StationId, String, String>, Int>()
        for (t in network.transfers) {
            walk.merge(Triple(t.stationId, t.fromLineId, t.toLineId), t.walkSeconds, ::minOf)
            walk.merge(Triple(t.stationId, t.toLineId, t.fromLineId), t.walkSeconds, ::minOf)
        }

        fun relax(node: Int, d: Int) {
            if (d < dist[node]) { dist[node] = d; queue += Entry(node, d) }
        }
        for ((r, p) in atStation[from].orEmpty()) relax(base[r] + p, 0) // layer 0, direction NONE

        while (queue.isNotEmpty()) {
            val (node, d) = queue.poll()
            if (d > dist[node]) continue
            val state = node / perState
            val layer = state / 3
            val dir = state % 3
            val local = node % perState
            val r = network.routes.indices.last { base[it] <= local }
            val p = local - base[r]
            val route = network.routes[r]

            for (newDir in intArrayOf(FORWARD, BACKWARD)) {
                if (dir != NONE && dir != newDir) continue
                var np = if (newDir == FORWARD) p + 1 else p - 1
                val loop = route.stationIds.first() == route.stationIds.last()
                val seg = when {
                    np in route.stationIds.indices -> route.rideSeconds[minOf(p, np)]
                    loop && newDir == FORWARD -> { np = 1; route.rideSeconds.first() }
                    loop -> { np = route.stationIds.lastIndex - 1; route.rideSeconds.last() }
                    else -> continue
                }
                relax((layer * 3 + newDir) * perState + base[r] + np, d + seg)
            }

            val station = route.stationIds[p]
            if (station in closed || dir == NONE) continue // transfers only after riding, only at open stations
            val nextLayer = if (maxTransfers == null) layer else layer + 1
            if (nextLayer >= layers) continue
            for ((r2, p2) in atStation.getValue(station)) {
                val other = network.routes[r2]
                val w = walk[Triple(station, route.lineId, other.lineId)] ?: continue
                relax((nextLayer * 3 + NONE) * perState + base[r2] + p2, d + w + other.headwaySeconds / 2)
            }
        }

        val best = HashMap<StationId, Int>()
        network.routes.forEachIndexed { r, route ->
            route.stationIds.forEachIndexed { p, s ->
                if (s in closed) return@forEachIndexed
                for (state in 0 until layers * 3) {
                    val d = dist[state * perState + base[r] + p]
                    if (d != Int.MAX_VALUE) best.merge(s, d, ::minOf)
                }
            }
        }
        return best
    }
}
