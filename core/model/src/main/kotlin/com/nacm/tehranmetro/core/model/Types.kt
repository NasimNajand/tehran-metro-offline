package com.nacm.tehranmetro.core.model

/** Unique identifier of a [Station] within a [MetroNetwork]. */
typealias StationId = String

/** Identifier of a metro line (e.g. "L1"). Several [Route]s may share one line (branches). */
typealias LineId = String

/** Unique identifier of a [Route] within a [MetroNetwork]. */
typealias RouteId = String

/**
 * A physical station. Names and coordinates are informational only; routing never reads them.
 */
data class Station(
    val id: StationId,
    val nameFa: String,
    val nameEn: String,
    val lat: Double,
    val lon: Double,
)
