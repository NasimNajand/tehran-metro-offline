@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.nacm.tehranmetro.trip

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.toColorInt
import com.nacm.tehranmetro.core.routing.Leg
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import com.nacm.tehranmetro.R

@Composable
fun TripScreen(state: TripUiState, model: TripViewModel, onLanguageChange: (String) -> Unit) {
    CompositionLocalProvider(LocalLineChoices provides state.lines) {
        TripContent(state, model, onLanguageChange)
    }
}

@Composable
private fun TripContent(state: TripUiState, model: TripViewModel, onLanguageChange: (String) -> Unit) {
    val t = tripText()
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            if (maxWidth >= 840.dp) {
                Row(Modifier.fillMaxSize().padding(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    Column(Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Header(onLanguageChange)
                        TripControls(state, model) { picker = it }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Recommendations(state, model)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    Header(onLanguageChange)
                    TripControls(state, model) { picker = it }
                    Recommendations(state, model)
                }
            }
        }
    }
    if (picker != null) {
        StationPicker(if (picker == "origin") t.text(R.string.choose_origin) else t.text(R.string.choose_destination), state.stations,
            onDismiss = { picker = null }, onSelect = { model.chooseStation(picker == "origin", it); picker = null })
    }
}

@Composable
private fun Header(onLanguageChange: (String) -> Unit) {
    val t = tripText()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Text(t.text(R.string.metro_mark), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Black)
            }
            Column {
                Text(t.text(R.string.brand), style = MaterialTheme.typography.labelLarge, letterSpacing = if (t.isPersian) 0.sp else 2.sp)
                Text(t.text(R.string.offline_planner), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics { contentDescription = t.text(R.string.language_picker) }) {
            FilterChip(selected = !t.isPersian, onClick = { onLanguageChange("en") }, label = { Text(t.text(R.string.language_en)) }, modifier = Modifier.testTag("language_en"))
            FilterChip(selected = t.isPersian, onClick = { onLanguageChange("fa") }, label = { Text(t.text(R.string.language_fa)) }, modifier = Modifier.testTag("language_fa"))
        }
        Text(t.text(R.string.headline), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, letterSpacing = if (t.isPersian) 0.sp else (-1).sp)
        Text(t.text(R.string.subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TripControls(state: TripUiState, model: TripViewModel, picker: (String) -> Unit) {
    val t = tripText()
    ElevatedCard(shape = RoundedCornerShape(24.dp), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(18.dp)) {
            Text(t.text(R.string.plan_trip), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, letterSpacing = if (t.isPersian) 0.sp else 1.5.sp)
            Spacer(Modifier.height(12.dp))
            StationField(t.text(R.string.origin), t.text(R.string.origin_mark), state.station(state.origin), !state.loadingData, "origin") { picker("origin") }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = model::swap, enabled = !state.loadingData, modifier = Modifier.semantics { contentDescription = t.text(R.string.swap_description) }) { Text("↑↓  " + t.text(R.string.swap)) }
            }
            StationField(t.text(R.string.destination), t.text(R.string.destination_mark), state.station(state.destination), !state.loadingData, "destination") { picker("destination") }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(t.text(R.string.departure_question), t.text(R.string.tehran_time))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.bucket == null, onClick = { model.chooseBucket(null) }, label = { Text(t.text(R.string.now)) })
            DepartureBucket.entries.forEach { bucket ->
                FilterChip(selected = state.bucket == bucket, onClick = { model.chooseBucket(bucket) }, label = { Text(t.text(bucket.titleRes)) })
            }
        }
        Text(state.bucket?.let { t.interval(it.interval) } ?: t.text(R.string.current_tehran_time), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    PriorityControls(state, model)
    Button(onClick = model::findRoutes, enabled = !state.loadingData && !state.searching && state.weights.sum() > 0f,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp)) {
        if (state.searching) {
            CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(if (state.searching) t.text(R.string.finding_route) else t.text(R.string.find_route), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(8.dp))
        ForwardArrow()
    }
    if (state.weights.sum() == 0f) Text(t.text(R.string.zero_weights), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    Text(t.text(R.string.network_scope), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun StationField(label: String, letter: String, station: StationChoice?, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val t = tripText()
    OutlinedCard(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = t.text(R.string.station_field_description, label, t.station(station)) }, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Text(letter, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t.station(station), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (station != null) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) { station.lines.forEach { LineBadge(it) } }
            }
            Text("⌕", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

@Composable
private fun PriorityControls(state: TripUiState, model: TripViewModel) {
    val t = tripText()
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(t.text(R.string.priority_question), null)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Persona.entries.forEach { persona -> FilterChip(selected = state.persona == persona, onClick = { model.choosePersona(persona) }, label = { Text(t.text(persona.titleRes)) }) }
        }
        OutlinedCard(shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (expanded) t.text(R.string.expanded) else t.text(R.string.collapsed) }) {
                    Column(Modifier.weight(1f)) {
                        Text(state.persona?.let { t.text(it.titleRes) } ?: t.text(R.string.custom_priorities), fontWeight = FontWeight.SemiBold)
                        val sum = state.weights.sum()
                        val top = state.weights.indices.sortedByDescending { state.weights[it] }.take(2)
                        Text(top.joinToString(" · ") { t.text(R.string.priority_summary, t.text(Priority.entries[it].shortTitleRes), t.percent(if (sum > 0) (state.weights[it] / sum).toDouble() else 0.0)) }, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(if (expanded) t.text(R.string.hide_priorities) else t.text(R.string.adjust_priorities))
                }
                AnimatedVisibility(expanded) {
                    Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(t.text(R.string.priorities_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Priority.entries.forEachIndexed { index, priority ->
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(t.text(priority.titleRes), style = MaterialTheme.typography.labelLarge)
                                    Text(t.percent(state.weights[index].toDouble()), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                                Text(t.text(priority.hintRes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Slider(value = state.weights[index], onValueChange = { model.changeWeight(index, it) }, modifier = Modifier.semantics { contentDescription = t.text(priority.titleRes) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Recommendations(state: TripUiState, model: TripViewModel) {
    val t = tripText()
    if (state.loadingData) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp)); Text(t.text(R.string.loading_network)) }
        return
    }
    state.error?.let { message ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp)) {
                Text(t.text(message), color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (state.stations.isEmpty()) TextButton(onClick = model::load) { Text(t.text(R.string.retry_loading)) }
            }
        }
        return
    }
    if (state.dirty || state.searching) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (state.searching) t.text(R.string.connecting) else t.text(R.string.make_trip_yours), style = MaterialTheme.typography.titleLarge)
                Text(if (state.searching) t.text(R.string.comparing_routes) else t.text(R.string.choose_and_find), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    if (state.recommendations.isEmpty()) {
        Text(t.text(R.string.no_route), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionLabel(t.text(R.string.your_routes), t.count(R.plurals.option_count, state.recommendations.size))
        Text(state.resolvedBucket?.let { t.text(R.string.bucket_summary, t.text(it.titleRes), t.interval(it.interval)) }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        state.recommendations.forEachIndexed { index, route -> RecommendationCard(route, index, state.selectedRoute == index) { model.selectRoute(index) } }
        Text(t.text(R.string.ranking_notice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        RouteTimeline(state.recommendations[state.selectedRoute], state)
        Text(t.text(R.string.attribution), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RecommendationCard(route: RouteRecommendation, index: Int, selected: Boolean, onClick: () -> Unit) {
    val t = tripText()
    Card(onClick = onClick, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().semantics { this.selected = selected },
        colors = CardDefaults.cardColors(containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface),
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (index == 0) t.text(R.string.recommended) else t.text(R.string.alternative, t.number(index + 1)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, letterSpacing = if (t.isPersian) 0.sp else 1.sp, modifier = Modifier.weight(1f))
                Text(if (selected) t.text(R.string.route_selected) else t.text(R.string.view_route), style = MaterialTheme.typography.labelSmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t.duration(route.journey.totalSeconds), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(t.count(R.plurals.transfer_count, route.journey.transfers), style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                route.journey.legs.filterIsInstance<Leg.Ride>().forEachIndexed { i, ride -> if (i > 0) ForwardArrow(); LineBadge(ride.lineId) }
                if (route.journey.legs.isEmpty()) Text(t.text(R.string.already_here))
            }
            if (route.journey.legs.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MetricPill(t.text(R.string.crowding_badge, t.crowd(route.crowding)))
                MetricPill(t.text(R.string.seat_boarding_badge, t.percent(route.seatChance ?: 0.0)))
            }
            Text(route.reasons.joinToString(" · ") { t.text(it.labelRes) }, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun RouteTimeline(route: RouteRecommendation, state: TripUiState) {
    val t = tripText()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionLabel(t.text(R.string.your_journey), t.text(R.string.step_by_step))
        if (route.journey.legs.isEmpty()) { Text(t.text(R.string.same_station)); return }
        Text(t.text(R.string.seat_explanation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(20.dp)) {
                route.journey.legs.forEachIndexed { index, leg -> when (leg) {
                    is Leg.Ride -> RideStep(leg, route.rideDetails.getValue(index))
                    is Leg.Transfer -> TimelineStep(MaterialTheme.colorScheme.outline, "↔") {
                        Text(t.text(R.string.change_at, t.station(state.station(leg.at))), style = MaterialTheme.typography.titleSmall)
                        Text(t.text(R.string.walk_wait, t.duration(leg.walkSeconds), t.duration(leg.waitSeconds)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(20.dp))
                    }
                } }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) { Text(t.text(R.string.destination_mark), color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall) }
                    Column {
                        Text(t.text(R.string.arrive_at, t.station(state.station(route.journey.to))), style = MaterialTheme.typography.titleSmall)

                    }
                }
            }
        }
    }
}

@Composable
private fun RideStep(ride: Leg.Ride, details: RideDetails) {
    val t = tripText()
    var expanded by rememberSaveable(ride.routeId, ride.boardAt, ride.alightAt) { mutableStateOf(false) }
    TimelineStep(Color(lineHex(ride.lineId).toColorInt()), t.number(ride.lineId.removePrefix("L").toInt())) {
        LineBadge(ride.lineId)
        Spacer(Modifier.height(8.dp))
        Text(t.station(details.stations.first()), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(t.text(R.string.towards, t.towards(details)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(t.text(R.string.ride_summary, t.duration(ride.seconds), t.count(R.plurals.stop_count, ride.stopsCount), t.station(details.stations.last())), style = MaterialTheme.typography.bodyMedium)
        Text(t.text(R.string.ride_comfort, t.crowd(details.crowding), t.percent(details.seatChance)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(vertical = 4.dp), modifier = Modifier.semantics { stateDescription = if (expanded) t.text(R.string.expanded) else t.text(R.string.collapsed) }) { Text(if (expanded) t.text(R.string.hide_stops) else t.text(R.string.show_stops)) }
        AnimatedVisibility(expanded) {
            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                details.stations.drop(1).forEach { stop -> Text(t.text(R.string.stop_item, t.station(stop)), style = MaterialTheme.typography.bodySmall) }
                Text(t.text(R.string.dwell_estimate, t.duration(details.dwellSeconds)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TimelineStep(color: Color, marker: String, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(28.dp).fillMaxHeight().drawBehind { drawLine(color.copy(alpha = .6f), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 3.dp.toPx()) }) {
            Box(Modifier.size(28.dp).background(color, CircleShape), contentAlignment = Alignment.Center) { Text(marker, color = if (color.luminance() > .179f) Color.Black else Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.weight(1f), content = content)
    }
}

@Composable
private fun StationPicker(title: String, stations: List<StationChoice>, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    val t = tripText()
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(stations, query, t.locale) { t.sorted(stations.filter { it.matches(query) }) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(.92f).imePadding().padding(16.dp), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(t.text(R.string.close)) }
                }
                OutlinedTextField(query, { query = it }, label = { Text(t.text(R.string.search_stations)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text(t.text(R.string.clear)) } })
                Text(t.count(R.plurals.station_count, filtered.size), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 12.dp))
                if (filtered.isEmpty()) Text(t.text(R.string.no_stations), modifier = Modifier.padding(16.dp))
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(filtered, key = { it.id }) { station ->
                        Surface(onClick = { onSelect(station.id) }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = t.text(R.string.select_station, t.station(station)) }, shape = RoundedCornerShape(12.dp)) {
                            Row(Modifier.padding(vertical = 14.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(t.station(station), style = MaterialTheme.typography.bodyLarge)

                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { station.lines.forEach { LineBadge(it) } }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun LineBadge(id: String) {
    val t = tripText()
    val color = Color(lineHex(id).toColorInt())
    val lineLabel = t.line(id, LocalLineChoices.current)
    Surface(color = color, contentColor = if (color.luminance() > .179f) Color.Black else Color.White, shape = RoundedCornerShape(6.dp), modifier = Modifier.semantics { contentDescription = lineLabel }) {
        Text(lineLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
    }
}

@Composable
private fun MetricPill(label: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(8.dp)) { Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) }
}

@Composable
private fun SectionLabel(title: String, aside: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (aside != null) Text(aside, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}



// Only travel-direction arrows mirror. Search, clock text, line numbers and vertical swap do not.
private val RouteArrow = ImageVector.Builder(
    name = "RouteDirection", defaultWidth = 20.dp, defaultHeight = 20.dp,
    viewportWidth = 24f, viewportHeight = 24f, autoMirror = true,
).apply {
    path(fill = SolidColor(Color.Black)) { moveTo(4f, 11f); lineTo(16f, 11f); lineTo(11f, 6f); lineTo(12.4f, 4.6f); lineTo(20f, 12f); lineTo(12.4f, 19.4f); lineTo(11f, 18f); lineTo(16f, 13f); lineTo(4f, 13f); close() }
}.build()

@Composable
private fun ForwardArrow() { Icon(RouteArrow, contentDescription = null, modifier = Modifier.size(20.dp)) }
