package com.nacm.tehranmetro.datatools

import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.Route
import com.nacm.tehranmetro.core.model.Station
import com.nacm.tehranmetro.core.model.Transfer
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.system.exitProcess

/** Loads metro.json (path in args[0]) through [MetroNetwork]'s validating constructor. Dev tool only. */
fun main(args: Array<String>) {
    val doc = JSONObject(File(args.single()).readText())
    try {
        val network = MetroNetwork(
            stations = doc.getJSONArray("stations").objects().map {
                Station(it.getString("id"), it.getString("nameFa"), it.getString("nameEn"), it.getDouble("lat"), it.getDouble("lon"))
            },
            routes = doc.getJSONArray("routes").objects().map {
                Route(
                    id = it.getString("id"),
                    lineId = it.getString("lineId"),
                    colour = it.getString("colour"),
                    stationIds = it.getJSONArray("stationIds").strings(),
                    headwaySeconds = it.getInt("headwaySeconds"),
                    rideSeconds = it.getJSONArray("rideSeconds").ints(),
                )
            },
            transfers = doc.getJSONArray("transfers").objects().map {
                Transfer(it.getString("stationId"), it.getString("fromLineId"), it.getString("toLineId"), it.getInt("walkSeconds"))
            },
        )
        println("OK: ${network.stations.size} stations, ${network.routes.size} routes, ${network.transfers.size} transfers")
    } catch (e: Exception) {
        println("${e.javaClass.simpleName}: ${e.message}")
        exitProcess(1)
    }
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private fun JSONArray.strings() = List(length()) { getString(it) }
private fun JSONArray.ints() = List(length()) { getInt(it) }
