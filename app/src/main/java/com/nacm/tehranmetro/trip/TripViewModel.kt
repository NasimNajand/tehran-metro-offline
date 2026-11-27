package com.nacm.tehranmetro.trip

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.annotation.StringRes
import com.nacm.tehranmetro.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class TripUiState(
    val stations: List<StationChoice> = emptyList(),
    val lines: List<LineChoice> = emptyList(),
    val origin: String? = null,
    val destination: String? = null,
    val bucket: DepartureBucket? = DepartureBucket.MORNING_PEAK,
    val resolvedBucket: DepartureBucket? = null,
    val weights: List<Float> = Persona.BALANCED.weights,
    val persona: Persona? = Persona.BALANCED,
    val loadingData: Boolean = true,
    val searching: Boolean = false,
    val dirty: Boolean = true,
    val recommendations: List<RouteRecommendation> = emptyList(),
    val selectedRoute: Int = 0,
    @get:StringRes val error: Int? = null,
) {
    fun station(id: String?) = stations.firstOrNull { it.id == id }
}

class TripViewModel(application: Application) : AndroidViewModel(application) {
    private val mutable = MutableStateFlow(TripUiState())
    val state = mutable.asStateFlow()
    private var repository: TripRepository? = null
    private var searchJob: Job? = null

    init { load() }

    fun load() {
        mutable.update { it.copy(loadingData = true, error = null) }
        viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    getApplication<Application>().assets.open("tehran-preferences.mock.json").bufferedReader().use { TripRepository.fromJson(it.readText()) }
                }
                repository = data
                mutable.update { current -> current.copy(stations = data.stations, lines = data.lineChoices, loadingData = false,
                    origin = current.origin ?: "sa7649047", destination = current.destination ?: "sa7673382") }
                findRoutes()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(loadingData = false, error = R.string.error_load) } }
        }
    }

    private fun edit(change: (TripUiState) -> TripUiState) {
        searchJob?.cancel()
        mutable.update { change(it).copy(dirty = true, searching = false, recommendations = emptyList(), error = null, selectedRoute = 0) }
    }

    fun chooseStation(origin: Boolean, id: String) = edit { if (origin) it.copy(origin = id) else it.copy(destination = id) }
    fun swap() = edit { it.copy(origin = it.destination, destination = it.origin) }
    fun chooseBucket(bucket: DepartureBucket?) = edit { it.copy(bucket = bucket) }
    fun choosePersona(persona: Persona) = edit { it.copy(weights = persona.weights, persona = persona) }
    fun changeWeight(index: Int, value: Float) = edit { it.copy(weights = it.weights.mapIndexed { i, old -> if (i == index) value.coerceIn(0f, 1f) else old }, persona = null) }
    fun selectRoute(index: Int) { mutable.update { if (index in it.recommendations.indices) it.copy(selectedRoute = index) else it } }

    fun findRoutes() {
        val data = repository ?: return
        val request = state.value
        val from = request.origin ?: return
        val to = request.destination ?: return
        val bucket = request.bucket ?: DepartureBucket.now()
        searchJob?.cancel()
        if (bucket == null) {
            mutable.update { it.copy(error = R.string.error_now, searching = false) }
            return
        }
        if (request.weights.sum() <= 0f) {
            mutable.update { it.copy(error = R.string.zero_weights, searching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            mutable.update { it.copy(searching = true, error = null) }
            try {
                val routes = withContext(Dispatchers.Default) { data.plan(from, to, bucket, request.weights) }
                mutable.update { it.copy(searching = false, dirty = false, recommendations = routes, selectedRoute = 0, resolvedBucket = bucket) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(searching = false, error = R.string.error_plan) } }
        }
    }
}
