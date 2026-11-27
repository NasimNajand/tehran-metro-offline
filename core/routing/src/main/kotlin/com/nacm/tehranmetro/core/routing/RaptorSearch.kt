package com.nacm.tehranmetro.core.routing

import kotlin.math.abs

/** How a cell was reached: a ride on [routeIdx] from [boardPos] to [alightPos], boarded from [fromCell] as of [fromRound]. */
internal class BackPointer(
    val routeIdx: Int,
    val boardPos: Int,
    val alightPos: Int,
    val fromCell: Int,
    val fromRound: Int,
)

/**
 * The round-based dynamic program for one query. A cell is `station * cols + column` where the
 * column is the arrival line, or [originCol] for the origin. `times[k][cell]` is the best time
 * with at most k rides; `backs[k][cell]` the pointer that produced it (null for the origin).
 */
internal class RaptorSearch(
    private val index: NetworkIndex,
    private val closed: BooleanArray,
    private val origin: Int,
    private val maxRounds: Int,
) {
    private val cols = index.lineCount + 1
    private val originCol = index.lineCount
    val times = ArrayList<LongArray>()
    private val backs = ArrayList<Array<BackPointer?>>()

    /** Number of rounds actually computed (may stop early when nothing improves). */
    val roundsRun: Int get() = times.size - 1

    private class Round(
        val number: Int,
        val prev: LongArray,
        val cur: LongArray,
        val curBack: Array<BackPointer?>,
        val improved: BooleanArray,
    )

    fun run() {
        times += LongArray(index.stationCount * cols) { INF }.also { it[origin * cols + originCol] = 0 }
        backs += arrayOfNulls<BackPointer>(index.stationCount * cols)
        var marked = BooleanArray(index.stationCount).also { it[origin] = true }
        for (k in 1..maxRounds) {
            val round = Round(k, times[k - 1], times[k - 1].copyOf(), backs[k - 1].copyOf(), BooleanArray(index.stationCount))
            for (route in index.routes.indices) scanRoute(route, marked, round)
            times += round.cur
            backs += round.curBack
            if (round.improved.none { it }) break
            marked = round.improved
        }
    }

    private fun scanRoute(routeIdx: Int, marked: BooleanArray, round: Round) {
        val stations = index.routes[routeIdx].stations
        var first = -1
        var last = -1
        for (p in 0 until index.routes[routeIdx].positionCount) if (marked[stations[p]]) { if (first < 0) first = p; last = p }
        if (first < 0) return
        scan(routeIdx, first, +1, round)
        scan(routeIdx, last, -1, round)
    }

    /** Walk the route from [start] in direction [dir], tracking the cheapest way of being on board. */
    private fun scan(routeIdx: Int, start: Int, dir: Int, round: Round) {
        val route = index.routes[routeIdx]
        var onboard = INF
        var boardPos = -1
        var boardCell = -1
        var p = start
        // Two passes let every boarding reach the seam; no ride needs more than one lap.
        val scanLength = if (route.isLoop) route.positionCount.toLong() * 2 else route.positionCount.toLong()
        var scanned = 0L
        while ((route.isLoop || p in route.stations.indices) && scanned < scanLength) {
            if (route.isLoop && onboard < INF && abs(p.toLong() - boardPos) > route.positionCount) onboard = INF
            if (onboard < INF && p != start) onboard = checkedSeconds(onboard + abs(route.timeAt(p) - route.timeAt(p - dir))).toLong()
            val station = route.stations[route.position(p)]
            if (!closed[station]) {
                if (onboard < INF) relaxArrival(routeIdx, station, onboard, BackPointer(routeIdx, boardPos, p, boardCell, round.number - 1), round)
                val (cost, cell) = cheapestBoarding(route, station, round.prev)
                if (cost < onboard) { onboard = cost; boardPos = p; boardCell = cell }
            }
            p += dir
            scanned++
        }
    }

    private fun relaxArrival(routeIdx: Int, station: Int, time: Long, back: BackPointer, round: Round) {
        val cell = station * cols + index.routes[routeIdx].lineIdx
        if (time < round.cur[cell]) {
            round.cur[cell] = time
            round.curBack[cell] = back
            round.improved[station] = true
        }
    }

    /** Cheapest (time, source cell) to be on [route] at [station], reading only previous-round labels. */
    private fun cheapestBoarding(route: IndexedRoute, station: Int, prev: LongArray): Pair<Long, Int> {
        var best = INF
        var bestCell = -1
        for (col in 0 until cols) {
            val cell = station * cols + col
            val t = prev[cell]
            if (t >= INF) continue
            val cost = boardingCost(station, col, route) ?: continue
            val arrival = checkedSeconds(t + cost).toLong()
            if (arrival < best) { best = arrival; bestCell = cell }
        }
        return best to bestCell
    }

    private fun boardingCost(station: Int, fromCol: Int, route: IndexedRoute): Int? {
        if (fromCol == originCol) return 0
        val walk = index.walkSeconds(station, fromCol, route.lineIdx)
        return if (walk == NetworkIndex.NO_TRANSFER) null else checkedSeconds(walk.toLong() + route.boardWait)
    }

    /** The cell of [station] with the least time in [round]. */
    fun bestCell(round: Int, station: Int): Int =
        (0 until cols).map { station * cols + it }.minBy { times[round][it] }

    /** Rebuild legs by following back-pointers from [cell] as of [round]. */
    fun reconstruct(round: Int, cell: Int): List<Leg> {
        val legs = ArrayList<Leg>()
        var c = cell
        var r = round
        while (true) {
            val back = backs[r][c] ?: break
            val route = index.routes[back.routeIdx]
            legs += rideLeg(route, back)
            if (back.fromCell % cols == originCol) break
            legs += transferLeg(route, back)
            c = back.fromCell
            r = back.fromRound
        }
        return legs.asReversed()
    }

    private fun rideLeg(route: IndexedRoute, back: BackPointer): Leg.Ride {
        val dir = if (back.alightPos > back.boardPos) 1 else -1
        val positions = (0..abs(back.alightPos - back.boardPos)).map { route.position(back.boardPos + it * dir) }
        return Leg.Ride(
            lineId = route.route.lineId,
            routeId = route.route.id,
            boardAt = index.stationIds[route.stations[route.position(back.boardPos)]],
            alightAt = index.stationIds[route.stations[route.position(back.alightPos)]],
            towardsTerminal = if (back.alightPos > back.boardPos) route.route.forwardTerminal else route.route.backwardTerminal,
            stopsCount = positions.drop(1).count { !closed[route.stations[it]] },
            seconds = checkedSeconds(abs(route.timeAt(back.alightPos) - route.timeAt(back.boardPos))),
            stopIndices = positions,
            isForward = dir > 0,
        )
    }

    private fun transferLeg(route: IndexedRoute, back: BackPointer): Leg.Transfer {
        val station = route.stations[route.position(back.boardPos)]
        val fromLine = back.fromCell % cols
        return Leg.Transfer(
            at = index.stationIds[station],
            walkSeconds = index.walkSeconds(station, fromLine, route.lineIdx),
            waitSeconds = route.boardWait,
        )
    }

    companion object {
        const val INF = Long.MAX_VALUE
    }
}
