package com.nacm.tehranmetro

import com.nacm.tehranmetro.trip.*
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import com.nacm.tehranmetro.core.routing.Leg
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class TripRepositoryTest {
    private val repository by lazy {
        TripRepository.fromJson(File("src/main/assets/tehran-preferences.mock.json").readText())
    }

    @Test
    fun loadsSixLinesAndMapsEngineLegsInBothDirections() {
        assertEquals(94, repository.stations.size)
        assertEquals(setOf("L1", "L2", "L3", "L4", "L6", "L7"), repository.stations.flatMap { it.lines }.toSet())
        for ((from, to) in listOf("sa7643579" to "sa7679920", "sa7679920" to "sa7643579", "mock_karegar" to "sa7649029")) {
            val routes = repository.plan(from, to, DepartureBucket.MORNING_PEAK, Persona.BALANCED.weights)
            assertTrue(routes.isNotEmpty())
            routes.forEach { route ->
                assertEquals(route.journey.totalSeconds.toDouble(), route.features[0], 0.0)
                assertTrue(route.score.isFinite())
                assertTrue(route.crowding in 0.0..1.0)
                assertTrue(route.seatChance!! in 0.0..1.0)
                route.rideDetails.values.forEach { details ->
                    assertTrue(details.stations.size >= 2)
                    assertTrue(details.towardsNameEn.isNotBlank())
                    assertTrue(details.towardsNameFa.isNotBlank())
                }
            }
        }
    }

    @Test
    fun repeatedEndpointOneStopRideUsesItsActualSegmentsForCosts() {
        val document = JSONObject(File("src/main/assets/tehran-preferences.mock.json").readText())
        val lines = document.getJSONArray("lines")
        val line = (0 until lines.length()).map(lines::getJSONObject).first { it.getString("id") == "L3" }
        val ids = line.getJSONArray("station_ids")
        val first = ids.getString(0)
        val lastIndex = ids.length() - 1
        val last = ids.getString(lastIndex)
        ids.put(first)
        for ((from, to, direction) in listOf(Triple(last, first, "L3_FORWARD"), Triple(first, last, "L3_REVERSE"))) {
            document.getJSONArray("ride_edges").put(JSONObject()
                .put("line_id", "L3").put("from_station_id", from).put("to_station_id", to).put("direction_id", direction)
                .put("time_profiles", profiles("run_time_sec" to 10, "train_crowding_level" to .5)))
        }
        val result = TripRepository.fromJson(document.toString())
            .plan(first, last, DepartureBucket.MORNING_PEAK, Persona.BALANCED.weights).single()
        val ride = result.journey.legs.single() as Leg.Ride
        val detail = result.rideDetails.getValue(0)
        assertEquals(31, result.journey.totalSeconds)
        assertEquals(1, ride.stopsCount)
        assertEquals(listOf(0, lastIndex), ride.stopIndices)
        assertFalse(ride.isForward)
        assertEquals(listOf(first, last), detail.stations.map { it.id })
        assertEquals(15.5, result.features[1], 1e-9)
        assertEquals(0.0, detail.seatChance, 1e-9)
        assertEquals(1800.0, result.features[2], 1e-9)
        assertEquals(15.0 + detail.dwellSeconds, result.features[4], 1e-9)
    }

    @Test
    fun wrappedLoopScoresExactStopsCrowdingAndBoardingDirection() {
        val resultRepository = loopRepository()
        for ((from, to, visited) in listOf(Triple("B", "D", listOf("B", "A", "D")), Triple("D", "B", listOf("D", "A", "B")))) {
            val result = resultRepository.plan(from, to, DepartureBucket.MORNING_PEAK, Persona.BALANCED.weights).single()
            val detail = result.rideDetails.getValue(0)
            val reverse = from == "B"
            assertEquals(20, result.journey.totalSeconds)
            assertEquals(2, (result.journey.legs.single() as Leg.Ride).stopsCount)
            assertEquals(visited, detail.stations.map { it.id })
            assertEquals(if (reverse) 16.0 else 4.0, result.features[1], 1e-9)
            assertEquals(if (reverse) .2 else .9, detail.seatChance, 1e-9)
            assertEquals(if (reverse) 1440.0 else 180.0, result.features[2], 1e-9)
            assertEquals(30.0, result.features[4], 1e-9)
            assertEquals(if (reverse) 301.2 else 46.8, result.score, 1e-4)
        }
    }

    private fun profiles(vararg fields: Pair<String, Any>): JSONObject = JSONObject().apply {
        DepartureBucket.entries.forEach { put(it.name, JSONObject(fields.toMap())) }
    }

    private fun loopRepository(): TripRepository {
        val ids = listOf("A", "B", "C", "D")
        val document = JSONObject().put("cost_model", JSONObject()
            .put("seat_penalty_scale_sec", 1800).put("stop_event_penalty_sec", 15)
            .put("transfer_change_penalty_sec", 240).put("stairs_penalty_sec", 120))
            .put("transfers", JSONArray())
        document.put("stations", JSONArray(ids.map { id -> JSONObject()
            .put("id", id).put("nameEn", id).put("nameFa", id).put("line_ids", JSONArray(listOf("L1")))
            .put("time_profiles", profiles("crowding_level" to .5, "dwell_time_sec" to 0)) }))
        val directions = listOf("FORWARD", "REVERSE")
        document.put("lines", JSONArray().put(JSONObject().put("id", "L1").put("nameEn", "Line 1").put("nameFa", "خط ۱")
            .put("station_ids", JSONArray(ids + "A"))
            .put("headway_sec", JSONObject(DepartureBucket.entries.associate { it.name to 0 }))
            .put("directions", JSONArray(directions.map { direction -> JSONObject().put("id", direction)
                .put("order", direction).put("towardsNameEn", "A").put("towardsNameFa", "A") }))))
        val edges = JSONArray()
        (ids + "A").zipWithNext().forEachIndexed { i, (a, b) ->
            for ((from, to, direction) in listOf(Triple(a, b, "FORWARD"), Triple(b, a, "REVERSE"))) {
                edges.put(JSONObject().put("line_id", "L1").put("from_station_id", from).put("to_station_id", to)
                    .put("time_profiles", profiles("run_time_sec" to listOf(10, 100, 100, 10)[i],
                        "train_crowding_level" to if (direction == "FORWARD") .2 else .8)))
            }
        }
        document.put("ride_edges", edges)
        document.put("boarding_profiles", JSONArray(ids.flatMap { id -> directions.map { direction -> JSONObject()
            .put("station_id", id).put("direction_id", direction)
            .put("time_profiles", profiles("seat_probability" to if (direction == "FORWARD") .9 else .2)) } }))
        return TripRepository.fromJson(document.toString())
    }

    @Test
    fun weightsRankOnlyTheReturnedCandidatesAndCanChangeRecommendation() {
        val from = "sa7649047" // Abdol Abad
        val to = "sa7673382" // Ali Abad
        val fastest = repository.plan(from, to, DepartureBucket.MORNING_PEAK, listOf(1f, 0f, 0f, 0f, 0f))
        val comfortable = repository.plan(from, to, DepartureBucket.MORNING_PEAK, listOf(0f, 0f, 0f, 1f, 0f))
        assertTrue("Fixture must exercise alternative ranking", fastest.size > 1)
        assertEquals(fastest.map { it.journey }.toSet(), comfortable.map { it.journey }.toSet())
        assertNotEquals(fastest.first().journey, comfortable.first().journey)
        assertEquals(fastest.minOf { it.journey.totalSeconds }, fastest.first().journey.totalSeconds)
    }

    @Test
    fun bucketChangesSimulatedComfortAndSameStationCostsNothing() {
        val peak = repository.plan("sa7643579", "sa7679920", DepartureBucket.MORNING_PEAK, Persona.BALANCED.weights).first()
        val quiet = repository.plan("sa7643579", "sa7679920", DepartureBucket.OFF_PEAK, Persona.BALANCED.weights).first()
        assertTrue(peak.crowding > quiet.crowding)
        assertTrue(peak.seatChance!! < quiet.seatChance!!)
        val same = repository.plan("sa7643579", "sa7643579", DepartureBucket.MIDDAY, Persona.FASTEST.weights).single()
        assertEquals(0, same.journey.totalSeconds)
        assertEquals(0.0, same.score, 0.0)
        assertNull(same.seatChance)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAllZeroPriorities() {
        repository.plan("sa7643579", "sa7679920", DepartureBucket.MIDDAY, List(5) { 0f })
    }

    @Test
    fun matchesBilingualSearchAndExactTimeBoundaries() {
        val station = StationChoice("id", "Darvazeh Dowlat", "دروازه دولت", listOf("L1"))
        assertTrue(station.matches("DARVAZEH"))
        assertTrue(station.matches("دروازه"))
        assertTrue(StationChoice("id", "Emam Khomeini", "", emptyList()).matches("Imam Khomeini"))
        assertTrue(StationChoice("id", "Meydan-e Hazrat-e Vali-e Asr", "", emptyList()).matches("Vali Asr"))
        val valiAsr = repository.stations.first { it.id == "sa12818896" }
        listOf("ولیعصر", "ولی عصر", "ولی‌عصر", "ولي عصر").forEach { assertTrue(it, valiAsr.matches(it)) }
        assertTrue(repository.stations.first { it.id == "mock_karegar" }.matches("كارگر"))
        assertTrue(repository.stations.all { it.nameEn.isNotBlank() && it.nameFa.isNotBlank() })
        assertTrue(repository.lineChoices.all { it.nameEn.isNotBlank() && it.nameFa.isNotBlank() })
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"))
        fun bucket(hour: Int, minute: Int): DepartureBucket? {
            calendar.set(Calendar.HOUR_OF_DAY, hour); calendar.set(Calendar.MINUTE, minute)
            return DepartureBucket.now(calendar)
        }
        assertNull(bucket(6, 59))
        assertEquals(DepartureBucket.MORNING_PEAK, bucket(7, 0))
        assertEquals(DepartureBucket.MIDDAY, bucket(9, 30))
        assertEquals(DepartureBucket.EVENING_PEAK, bucket(16, 0))
        assertEquals(DepartureBucket.OFF_PEAK, bucket(19, 30))
        assertNull(bucket(22, 30))
    }
}
