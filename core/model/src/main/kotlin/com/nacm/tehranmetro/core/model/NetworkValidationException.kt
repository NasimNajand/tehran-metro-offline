package com.nacm.tehranmetro.core.model

/** Thrown by [MetroNetwork] when its data is inconsistent. Each subtype names one defect. */
sealed class NetworkValidationException(message: String) : IllegalArgumentException(message) {
    /** Two stations share [id]. */
    class DuplicateStationId(val id: StationId) :
        NetworkValidationException("Duplicate station id '$id'")

    /** Two routes share [id]. */
    class DuplicateRouteId(val id: RouteId) :
        NetworkValidationException("Duplicate route id '$id'")

    /** [where] (a route or transfer description) references a station that does not exist. */
    class UnknownStation(val stationId: StationId, val where: String) :
        NetworkValidationException("Unknown station id '$stationId' referenced by $where")

    /** A transfer references a line that no route has. */
    class UnknownLine(val lineId: LineId, val where: String) :
        NetworkValidationException("Unknown line id '$lineId' referenced by $where")

    /** A route has fewer than two stations. */
    class RouteTooShort(val routeId: RouteId, val size: Int) :
        NetworkValidationException("Route '$routeId' has $size station(s); at least 2 are required")

    /** A route lists the same station twice in a row. */
    class RepeatedConsecutiveStation(val routeId: RouteId, val stationId: StationId) :
        NetworkValidationException("Route '$routeId' lists station '$stationId' twice in a row")

    /** `rideSeconds.size != stationIds.size - 1`. */
    class RideSecondsSizeMismatch(val routeId: RouteId, val expected: Int, val actual: Int) :
        NetworkValidationException(
            "Route '$routeId' has $actual rideSeconds value(s) but needs $expected (stations - 1)",
        )

    /** A time value (ride, headway or walk) is negative. */
    class NegativeTime(val where: String, val value: Int) :
        NetworkValidationException("Negative time $value in $where")

    /** A transfer names a line that does not serve its station. */
    class TransferLineNotAtStation(val stationId: StationId, val lineId: LineId) :
        NetworkValidationException("Transfer at '$stationId' names line '$lineId' which does not serve that station")
}
