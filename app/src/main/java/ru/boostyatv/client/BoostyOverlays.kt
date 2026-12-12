package ru.boostyatv.client


import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun BoostyOverlaySheet(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    footer: (@Composable () -> Unit)? = null,
    initialFocus: FocusRequester? = null,
    scrollContent: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val firstControl = remember { FocusRequester() }
        LaunchedEffect(isTv, initialFocus) {
            if (isTv) {
                // Request focus after the dialog's own composition has attached its controls.
                // A track list may disappear while its menu is opening.
                val selected = initialFocus?.let { runCatching { it.requestFocus() }.getOrDefault(false) }
                if (selected != true) firstControl.requestFocus()
            }
        }
        Box(
            modifier = Modifier.fillMaxSize().background(palette.scrim),
            contentAlignment = if (isTv) Alignment.CenterEnd else Alignment.Center,
        ) {
            // Keep the tap target behind the Surface and out of D-pad navigation.
            Box(
                Modifier.matchParentSize()
                    .focusProperties { canFocus = false }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = stringResource(R.string.nav_close),
                        onClick = onDismiss,
                    ),
            )
            val containerShape = if (isTv) {
                RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            } else {
                SheetShape
            }
            Surface(
                shape = containerShape,
                color = palette.surface,
                border = BorderStroke(1.dp, palette.hairline),
                modifier = if (isTv) {
                    Modifier
                        .fillMaxHeight()
                        .width(380.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 32.dp)
                        .widthIn(max = 460.dp)
                },
            ) {
                Column(
                    modifier = Modifier.focusRequester(firstControl).padding(
                        horizontal = if (isTv) 24.dp else 20.dp,
                        vertical = if (isTv) 28.dp else 20.dp,
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = palette.ink,
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                        if (!isTv) {
                            Spacer(Modifier.width(8.dp))
                            BoostyIconButton(
                                iconRes = R.drawable.ic_close,
                                contentDescription = stringResource(R.string.nav_close),
                                onClick = onDismiss,
                                size = 36.dp,
                                iconSize = 18.dp,
                                containerColor = palette.surfaceElevated,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = isTv)
                            .then(if (scrollContent) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = content,
                    )
                    if (footer != null) {
                        Spacer(Modifier.height(16.dp))
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) { footer() }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BoostySheetOption(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    subtitle: String? = null,
    @DrawableRes iconRes: Int? = null,
    trailingText: String? = null,
    danger: Boolean = false,
    focusRequester: FocusRequester? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    val palette = BoostyTheme.palette
    var focused by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            focused -> palette.surfaceFocused
            selected -> palette.accentSoft
            else -> palette.surfaceElevated.copy(alpha = 0.72f)
        },
        animationSpec = tween(120),
        label = "sheetOptBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .heightIn(min = 48.dp)
            .clip(ControlShape)
            .background(bg)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> palette.focusRing
                    selected -> palette.accent.copy(alpha = 0.45f)
                    else -> Color.Transparent
                },
                shape = ControlShape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        } else if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = when {
                    danger -> palette.danger
                    selected || focused -> palette.accent
                    else -> palette.muted
                },
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = when {
                    danger -> palette.danger
                    selected -> palette.accent
                    else -> palette.ink
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailingText,
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted,
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun BoostyConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String? = stringResource(R.string.cancel),
    danger: Boolean = false,
    errorText: String? = null,
    busy: Boolean = false,
) {
    val palette = BoostyTheme.palette
    BoostyOverlaySheet(
        title = title,
        onDismiss = onDismiss,
        footer = {
            if (dismissLabel != null) {
                BoostyButton(
                    text = dismissLabel,
                    onClick = onDismiss,
                    primary = false,
                    enabled = !busy,
                )
            }
            BoostyButton(
                text = confirmLabel,
                onClick = onConfirm,
                primary = !danger,
                enabled = !busy,
            )
        },
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.ink.copy(alpha = 0.9f),
        )
        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
internal fun BoostyTextInputDialog(
    title: String,
    initialValue: String,
    placeholder: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    onReset: (() -> Unit)? = null,
    errorText: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    submitting: Boolean = false,
) {
    val palette = BoostyTheme.palette
    var text by rememberSaveable(initialValue) { mutableStateOf(initialValue) }
    BoostyOverlaySheet(
        title = title,
        onDismiss = { if (!submitting) onDismiss() },
        footer = {
            if (onReset != null) {
                BoostyButton(
                    text = stringResource(R.string.feed_tags_reset),
                    onClick = onReset,
                    primary = false,
                )
            }
            BoostyButton(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
                primary = false,
                enabled = !submitting,
            )
            BoostyButton(
                text = if (submitting) stringResource(R.string.loading) else confirmLabel,
                onClick = { onConfirm(text.trim()) },
                primary = true,
                enabled = !submitting,
            )
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            readOnly = submitting,
            singleLine = true,
            placeholder = { Text(placeholder, color = palette.muted) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.ink),
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { if (!submitting) onConfirm(text.trim()) }),
            shape = ControlShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.accent,
                unfocusedBorderColor = palette.hairline,
                focusedContainerColor = palette.background,
                unfocusedContainerColor = palette.background,
                cursorColor = palette.accent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (!errorText.isNullOrBlank()) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = palette.danger,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

