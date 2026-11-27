package com.nacm.tehranmetro.core.routing

import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.Route
import com.nacm.tehranmetro.core.model.Station
import com.nacm.tehranmetro.core.model.Transfer
import kotlin.random.Random

/** Seeded generator of valid synthetic networks (no real Tehran data). Same seed gives the same network. */
object RandomNetworks {
    data class Config(
        val stations: IntRange = 5..25,
        val lines: IntRange = 1..5,
        val routeLength: IntRange = 2..12,
        val branchChance: Double = 0.35,
        val loopChance: Double = 0.15,
        val transferChance: Double = 0.85,
        val zeroTimeChance: Double = 0.03,
    )

    fun generate(seed: Long, config: Config = Config()): MetroNetwork {
        val rnd = Random(seed)
        val n = rnd.nextInt(config.stations.first, config.stations.last + 1)
        val stations = (0 until n).map { Station("S$it", "فا$it", "Station $it", rnd.nextDouble(), rnd.nextDouble()) }
        val lineCount = rnd.nextInt(config.lines.first, config.lines.last + 1)
        val routes = ArrayList<Route>()
        for (l in 0 until lineCount) {
            val routeCount = if (rnd.nextDouble() < config.branchChance) 2 else 1
            val trunk = pickStations(rnd, n, rnd.nextInt(config.routeLength.first, minOf(n, config.routeLength.last) + 1))
            for (k in 0 until routeCount) {
                val ids = if (k == 0) trunk else branchOf(rnd, trunk, n)
                routes += makeRoute(rnd, config, "L$l-$k", "L$l", ids)
            }
        }
        return MetroNetwork(stations, routes, transfersFor(rnd, config, routes))
    }

    private fun pickStations(rnd: Random, n: Int, size: Int): List<Int> = (0 until n).shuffled(rnd).take(size)

    private fun branchOf(rnd: Random, trunk: List<Int>, n: Int): List<Int> {
        val cut = rnd.nextInt(1, trunk.size.coerceAtLeast(2))
        val prefix = trunk.take(cut)
        val extra = (0 until n).filter { it !in prefix }.shuffled(rnd).take(rnd.nextInt(1, 4))
        return (prefix + extra).let { if (it.size < 2) trunk else it }
    }

    private fun makeRoute(rnd: Random, c: Config, id: String, line: String, ids: List<Int>): Route {
        val loop = ids.size >= 3 && rnd.nextDouble() < c.loopChance
        val full = if (loop) ids + ids.first() else ids
        val ride = List(full.size - 1) { if (rnd.nextDouble() < c.zeroTimeChance) 0 else rnd.nextInt(30, 300) }
        return Route(id, line, "#%06X".format(rnd.nextInt(0xFFFFFF)), full.map { "S$it" }, rnd.nextInt(0, 900), ride)
    }

    private fun transfersFor(rnd: Random, c: Config, routes: List<Route>): List<Transfer> {
        val out = ArrayList<Transfer>()
        val linesAt = HashMap<String, MutableSet<String>>()
        val routesAt = HashMap<String, MutableList<Route>>()
        for (r in routes) for (s in r.stationIds.distinct()) {
            linesAt.getOrPut(s) { LinkedHashSet() } += r.lineId
            routesAt.getOrPut(s) { ArrayList() } += r
        }
        for ((s, lines) in linesAt) {
            val list = lines.toList()
            for (i in list.indices) for (j in i until list.size) {
                val sameLineBranches = i == j && routesAt.getValue(s).count { it.lineId == list[i] } > 1
                if (i == j && !sameLineBranches) continue
                if (rnd.nextDouble() < c.transferChance) out += Transfer(s, list[i], list[j], rnd.nextInt(0, 300))
            }
        }
        return out
    }
}
