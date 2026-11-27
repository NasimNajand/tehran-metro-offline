package com.nacm.tehranmetro.trip

import androidx.annotation.StringRes
import com.nacm.tehranmetro.R
import com.nacm.tehranmetro.core.model.MetroNetwork
import com.nacm.tehranmetro.core.model.Route
import com.nacm.tehranmetro.core.model.Station
import com.nacm.tehranmetro.core.model.Transfer
import com.nacm.tehranmetro.core.routing.Journey
import com.nacm.tehranmetro.core.routing.Leg
import com.nacm.tehranmetro.core.routing.RaptorPlanner
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Calendar
import java.util.TimeZone
import java.util.Locale
import kotlin.math.roundToInt

enum class DepartureBucket(@get:StringRes val titleRes: Int, val interval: String) {
    MORNING_PEAK(R.string.morning_peak, "07:00–09:30"), MIDDAY(R.string.midday, "09:30–16:00"),
    EVENING_PEAK(R.string.evening_peak, "16:00–19:30"), OFF_PEAK(R.string.off_peak, "19:30–22:30");

    companion object {
        fun now(calendar: Calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"))): DepartureBucket? {
            val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
            return when (minute) {
                in 420 until 570 -> MORNING_PEAK
                in 570 until 960 -> MIDDAY
                in 960 until 1170 -> EVENING_PEAK
                in 1170 until 1350 -> OFF_PEAK
                else -> null
            }
        }
    }
}

enum class Priority(@get:StringRes val titleRes: Int, @get:StringRes val shortTitleRes: Int, @get:StringRes val hintRes: Int) {
    TIME(R.string.travel_time, R.string.time_short, R.string.time_hint), CROWD(R.string.crowd_avoidance, R.string.crowd_short, R.string.crowd_hint),
    SEAT(R.string.seat_chance, R.string.seat_short, R.string.seat_hint), TRANSFER(R.string.transfer_comfort, R.string.transfers_short, R.string.transfer_hint),
    STOPS(R.string.stop_friction, R.string.stops_short, R.string.stop_hint)
}

enum class Persona(@get:StringRes val titleRes: Int, val weights: List<Float>) {
    FASTEST(R.string.fastest, listOf(.90f, .04f, .01f, .04f, .01f)),
    QUIET(R.string.least_crowded, listOf(.20f, .65f, .03f, .10f, .02f)),
    SEAT(R.string.best_seat, listOf(.12f, .08f, .65f, .12f, .03f)),
    TRANSFERS(R.string.fewest_transfers, listOf(.15f, .05f, .05f, .72f, .03f)),
    BALANCED(R.string.balanced, List(5) { .2f })
}

data class StationChoice(val id: String, val nameEn: String, val nameFa: String, val lines: List<String>) {
    fun matches(query: String): Boolean = searchKey("$nameEn $nameFa").contains(searchKey(query))
}
data class LineChoice(val id: String, val nameEn: String, val nameFa: String)

private fun searchKey(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
    .replace(Regex("\\p{M}"), "").replace('ي', 'ی').replace('ك', 'ک')
    .replace(Regex("['’]"), "").replace(Regex("[-‌]"), " ").lowercase(Locale.ROOT)
    .replace("imam", "emam").replace(Regex("\\be\\b"), "")
    .replace(Regex("\\s+"), "").trim()

data class RideDetails(val stations: List<StationChoice>, val towardsNameEn: String, val towardsNameFa: String, val seatChance: Double, val crowding: Double, val dwellSeconds: Int)
enum class RouteReason(@get:StringRes val labelRes: Int) {
    FASTEST(R.string.why_fastest), FEWER_TRANSFERS(R.string.why_fewer_transfers),
    LESS_CROWDING(R.string.why_less_crowding), HIGHER_SEAT(R.string.why_higher_seat), MATCHES(R.string.why_matches)
}
data class RouteRecommendation(
    val journey: Journey,
    val features: List<Double>,
    val rideDetails: Map<Int, RideDetails>,
    val crowding: Double,
    val seatChance: Double?,
    val score: Double,
    val reasons: List<RouteReason>,
)

/** Presentation adapter only: RAPTOR still searches time/transfers, then we score its candidates. */
class TripRepository private constructor(private val document: JSONObject) {
    val stations: List<StationChoice> = document.getJSONArray("stations").objects().map { s ->
        StationChoice(s.getString("id"), s.getString("nameEn"), s.getString("nameFa"), s.getJSONArray("line_ids").strings())
    }.sortedBy { it.nameEn }
    private val stationById = stations.associateBy { it.id }
    private val stationJson = document.getJSONArray("stations").objects().associateBy { it.getString("id") }
    private val lines = document.getJSONArray("lines").objects()
    val lineChoices = lines.map { LineChoice(it.getString("id"), it.getString("nameEn"), it.getString("nameFa")) }
    private val edges = document.getJSONArray("ride_edges").objects().associateBy {
        Triple(it.getString("line_id"), it.getString("from_station_id"), it.getString("to_station_id"))
    }
    private val boardings = document.getJSONArray("boarding_profiles").objects().associateBy {
        it.getString("station_id") to it.getString("direction_id")
    }
    private val transfers = document.getJSONArray("transfers").objects()
    private val costs = document.getJSONObject("cost_model")
    private val planners = DepartureBucket.entries.associateWith { bucket ->
        val routes = lines.map { line ->
            val ids = line.getJSONArray("station_ids").strings()
            val id = line.getString("id")
            Route(id, id, lineHex(id), ids, line.getJSONObject("headway_sec").getInt(bucket.name),
                ids.zipWithNext { a, b ->
                    val run = edgeProfile(id, a, b, bucket).getInt("run_time_sec")
                    // Core routes are symmetric. Average endpoint dwell rather than silently assuming a direction.
                    run + ((dwell(a, bucket) + dwell(b, bucket)) / 2.0).roundToInt()
                })
        }
        val network = MetroNetwork(stations.map { Station(it.id, it.nameFa, it.nameEn, 0.0, 0.0) }, routes,
            transfers.map { Transfer(it.getString("station_id"), it.getString("from_line_id"), it.getString("to_line_id"), it.getInt("walking_time_sec")) })
        RaptorPlanner(network)
    }

    fun station(id: String): StationChoice = stationById.getValue(id)
    private fun stationProfile(id: String, bucket: DepartureBucket) = stationJson.getValue(id).getJSONObject("time_profiles").getJSONObject(bucket.name)
    private fun dwell(id: String, bucket: DepartureBucket) = stationProfile(id, bucket).getInt("dwell_time_sec")
    private fun crowd(id: String, bucket: DepartureBucket) = stationProfile(id, bucket).getDouble("crowding_level")
    private fun edgeProfile(line: String, a: String, b: String, bucket: DepartureBucket) =
        edges.getValue(Triple(line, a, b)).getJSONObject("time_profiles").getJSONObject(bucket.name)

    fun plan(from: String, to: String, bucket: DepartureBucket, weights: List<Float>): List<RouteRecommendation> {
        require(weights.size == 5 && weights.all { it.isFinite() && it in 0f..1f } && weights.sum() > 0f) { "Choose at least one priority above zero." }
        val candidates = planners.getValue(bucket).plan(from, to).map { describe(it, bucket, weights) }
        return candidates.sortedWith(compareBy<RouteRecommendation> { it.score }.thenBy { it.journey.totalSeconds }.thenBy { it.journey.transfers })
            .map { route ->
                val tags = buildList {
                    if (route.journey.totalSeconds == candidates.minOf { it.journey.totalSeconds }) add(RouteReason.FASTEST)
                    if (candidates.size > 1 && route.journey.transfers == candidates.minOf { it.journey.transfers } && candidates.any { it.journey.transfers > route.journey.transfers }) add(RouteReason.FEWER_TRANSFERS)
                    if (candidates.size > 1 && route.crowding < candidates.maxOf { it.crowding } - .02) add(RouteReason.LESS_CROWDING)
                    if (route.seatChance != null && candidates.any { (it.seatChance ?: 0.0) < route.seatChance - .02 }) add(RouteReason.HIGHER_SEAT)
                }
                route.copy(reasons = tags.take(2).ifEmpty { listOf(RouteReason.MATCHES) })
            }
    }

    private fun describe(journey: Journey, bucket: DepartureBucket, weights: List<Float>): RouteRecommendation {
        val features = MutableList(5) { 0.0 }
        features[0] = journey.totalSeconds.toDouble()
        val details = mutableMapOf<Int, RideDetails>()
        journey.legs.forEachIndexed { index, leg ->
            when (leg) {
                is Leg.Ride -> {
                    val line = lines.first { it.getString("id") == leg.routeId }
                    val ids = line.getJSONArray("station_ids").strings()
                    val forward = leg.isForward
                    val visited = leg.stopIndices.map(ids::get)
                    val direction = line.getJSONArray("directions").objects().first { it.getString("order") == if (forward) "FORWARD" else "REVERSE" }
                    val p = boardings.getValue(leg.boardAt to direction.getString("id")).getJSONObject("time_profiles").getJSONObject(bucket.name).getDouble("seat_probability")
                    features[2] += costs.getDouble("seat_penalty_scale_sec") * (1 - p)
                    var exposure = 0.0
                    var duration = 0
                    visited.zipWithNext { a, b ->
                        val seconds = edgeProfile(leg.lineId, a, b, bucket).getInt("run_time_sec") + ((dwell(a, bucket) + dwell(b, bucket)) / 2.0).roundToInt()
                        exposure += seconds * edgeProfile(leg.lineId, a, b, bucket).getDouble("train_crowding_level")
                        duration += seconds
                    }
                    val dwellSeconds = visited.drop(1).sumOf { dwell(it, bucket) }
                    features[1] += exposure
                    features[4] += visited.drop(1).size * costs.getDouble("stop_event_penalty_sec") + dwellSeconds
                    details[index] = RideDetails(visited.map(::station), direction.getString("towardsNameEn"), direction.getString("towardsNameFa"), p, if (duration == 0) 0.0 else exposure / duration, dwellSeconds)
                }
                is Leg.Transfer -> {
                    val before = journey.legs[index - 1] as Leg.Ride
                    val after = journey.legs[index + 1] as Leg.Ride
                    val transfer = transfers.first { t ->
                        t.getString("station_id") == leg.at && setOf(t.getString("from_line_id"), t.getString("to_line_id")) == setOf(before.lineId, after.lineId)
                    }
                    val multiplier = transfer.getJSONObject("transfer_crowding_multiplier").getDouble(bucket.name)
                    features[1] += (leg.walkSeconds * multiplier + leg.waitSeconds) * crowd(leg.at, bucket)
                    features[3] += costs.getDouble("transfer_change_penalty_sec") + leg.walkSeconds * multiplier +
                        if (transfer.getBoolean("has_escalator_or_elevator")) 0.0 else costs.getDouble("stairs_penalty_sec")
                }
            }
        }
        return RouteRecommendation(journey, features, details,
            if (journey.totalSeconds == 0) 0.0 else (features[1] / journey.totalSeconds).coerceIn(0.0, 1.0),
            details.values.map { it.seatChance }.takeIf { it.isNotEmpty() }?.average(),
            features.zip(weights).sumOf { (value, weight) -> value * weight / weights.sum() }, emptyList())
    }

    companion object {
        fun fromJson(text: String) = TripRepository(JSONObject(text))
    }
}

fun lineHex(id: String): String = when (id) {
    "L1" -> "#C62828"; "L2" -> "#164B8F"; "L3" -> "#00AAD4"
    "L4" -> "#F4C542"; "L6" -> "#C33F7B"; "L7" -> "#7542A6"
    else -> "#607D8B"
}

private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }
