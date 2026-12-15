@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults

/** Filter-Chip mit gefülltem Hintergrund: auch über hellen Hintergrundbildern gut lesbar. */
@Composable
fun FChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) = FilterChip(
    selected = selected,
    onClick = onClick,
    onLongClick = onLongClick,
    modifier = modifier,
    leadingIcon = leadingIcon,
    colors = FilterChipDefaults.colors(
        containerColor = C.surface2.copy(alpha = 0.94f),
        contentColor = C.ink,
        selectedContainerColor = C.accent,
        selectedContentColor = C.accentInk,
        focusedContainerColor = C.ink,
        focusedContentColor = C.bg,
        focusedSelectedContainerColor = C.ink,
        focusedSelectedContentColor = C.bg,
    ),
    content = content,
)
