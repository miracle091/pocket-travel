package com.pockettravel.feature.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.pockettravel.core.ui.AppIcons
import com.pockettravel.core.ui.Spacing
import com.pockettravel.core.ui.R as UiR

// Ricerca a tutto schermo: campo in alto, sotto "La mia posizione" (solo per la partenza), i recenti a
// campo vuoto e poi i risultati con tipo, distanza e regione.
@Composable
internal fun PlannerSearch(
    field: PlannerField,
    query: String,
    results: List<PlannerResult>,
    recents: List<NavigationPlace>,
    favorites: List<NavigationPlace>,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onUseMyPosition: () -> Unit,
    onChoose: (NavigationPlace) -> Unit,
    onRemoveFavorite: (NavigationPlace) -> Unit,
    shortLink: ShortLinkState?,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column {
            TextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        stringResource(
                            when (field) {
                                PlannerField.FROM -> R.string.planner_search_start
                                PlannerField.TO -> R.string.planner_where_to
                                PlannerField.WAYPOINT -> R.string.planner_search_waypoint
                            },
                        ),
                    )
                },
                leadingIcon = {
                    IconButton(onClick = onBack) {
                        Icon(ImageVector.vectorResource(UiR.drawable.ms_arrow_back), contentDescription = stringResource(R.string.planner_back))
                    }
                },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { onQueryChange("") }) { Icon(AppIcons.Close, contentDescription = stringResource(R.string.planner_clear)) } }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
            )
            HorizontalDivider()
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (field == PlannerField.FROM) {
                    item {
                        ListItem(
                            content = { Text(stringResource(R.string.planner_my_position)) },
                            leadingContent = { Icon(ImageVector.vectorResource(UiR.drawable.ms_my_location), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            modifier = Modifier.clickable(onClick = onUseMyPosition),
                        )
                    }
                }
                if (query.trim().length < 2) {
                    items(favorites) { place ->
                        ListItem(
                            content = { Text(place.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(ImageVector.vectorResource(UiR.drawable.ms_star_fill), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            trailingContent = {
                                IconButton(onClick = { onRemoveFavorite(place) }) {
                                    Icon(AppIcons.Close, contentDescription = stringResource(R.string.planner_favorite_remove_named, place.name))
                                }
                            },
                            modifier = Modifier.clickable { onChoose(place) },
                        )
                    }
                    // Un recente gia' tra i preferiti non si ripete.
                    items(recents.filter { recent -> favorites.none { it.isSamePoint(recent) } }) { place ->
                        ListItem(
                            content = { Text(place.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingContent = { Icon(ImageVector.vectorResource(UiR.drawable.ms_history), contentDescription = null) },
                            modifier = Modifier.clickable { onChoose(place) },
                        )
                    }
                } else if (shortLink != null || results.isEmpty()) {
                    item {
                        Text(
                            noResultsText(query, shortLink),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.l).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                } else {
                    items(results) { result -> ResultRow(result, onClick = { onChoose(result.place) }) }
                }
            }
        }
    }
}

// Un link breve non letto dice cosa fare, non "nessun posto".
@Composable
private fun noResultsText(query: String, shortLink: ShortLinkState?): String = when {
    shortLink?.step == ShortLinkStep.TYPED -> stringResource(R.string.planner_short_link_typed)
    shortLink?.step == ShortLinkStep.READING -> stringResource(R.string.planner_short_link_reading, shortLink.service.displayName)
    shortLink?.step == ShortLinkStep.NO_NETWORK -> stringResource(R.string.planner_short_link_no_network)
    shortLink?.step == ShortLinkStep.FAILED -> stringResource(R.string.planner_short_link_failed)
    shortLink != null -> stringResource(R.string.planner_short_link)
    // HERE con il solo id del posto: non si legge neanche con la rete.
    readPlace(query).let { it is PlaceReading.ShortLink && it.service == null } ->
        stringResource(R.string.planner_short_link_failed)
    else -> stringResource(R.string.planner_no_results)
}

/** Consenso al primo link breve: dice quale servizio si contatta e che cosa riceve. */
@Composable
internal fun ShortLinkConsentDialog(service: ShortLinkService, onAllow: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(stringResource(R.string.planner_short_link_consent_title)) },
        text = { Text(stringResource(R.string.planner_short_link_consent_text, service.displayName)) },
        confirmButton = { TextButton(onClick = onAllow) { Text(stringResource(R.string.planner_short_link_allow)) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(stringResource(R.string.planner_short_link_decline)) } },
    )
}

@Composable
private fun ResultRow(result: PlannerResult, onClick: () -> Unit) {
    val details = listOfNotNull(
        result.typeLabel?.let { stringResource(it) },
        result.distanceMeters?.let { distanceText(it) },
        result.otherRegionName,
    ).joinToString(" · ")
    ListItem(
        content = { Text(result.place.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (details.isNotEmpty()) {
            { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        leadingContent = {
            if (result.isAddress) {
                Icon(ImageVector.vectorResource(UiR.drawable.ms_home_pin), contentDescription = null)
            } else {
                Icon(AppIcons.Place, contentDescription = null)
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
