package moe.styx.styx2m.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.utils.LocalIsTv

enum class ActionButtonStyle {
    Filled,
    Tonal,
    Outlined
}

@Composable
fun TvAwareActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isTv: Boolean = LocalIsTv.current,
    style: ActionButtonStyle = ActionButtonStyle.Filled,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    focusedBorderColor: Color = when (style) {
        ActionButtonStyle.Filled -> MaterialTheme.colorScheme.onSurface
        ActionButtonStyle.Tonal -> MaterialTheme.colorScheme.secondary
        ActionButtonStyle.Outlined -> MaterialTheme.colorScheme.primary
    },
    unfocusedBorderColor: Color = MaterialTheme.colorScheme.outline.copy(
        alpha = when (style) {
            ActionButtonStyle.Filled -> 0.24f
            ActionButtonStyle.Tonal -> 0.35f
            ActionButtonStyle.Outlined -> 0.5f
        }
    ),
    focusedBorderWidth: Dp = if (style == ActionButtonStyle.Filled) 3.dp else 2.dp,
    unfocusedBorderWidth: Dp = if (style == ActionButtonStyle.Filled) 1.dp else 2.dp,
    dimUnfocusedOnTv: Boolean = style == ActionButtonStyle.Filled,
    alwaysBold: Boolean = false
) {
    var isFocused by remember { mutableStateOf(false) }
    val tvModifier = if (isTv) {
        Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .border(
                if (isFocused) focusedBorderWidth else unfocusedBorderWidth,
                if (isFocused) focusedBorderColor else unfocusedBorderColor,
                AppShapes.large
            )
            .heightIn(min = 48.dp)
    } else {
        Modifier
    }
    val labelWeight = if (alwaysBold || (isTv && isFocused)) FontWeight.SemiBold else FontWeight.Medium

    when (style) {
        ActionButtonStyle.Filled -> {
            val resolvedContainerColor = if (isTv && dimUnfocusedOnTv && !isFocused) {
                Color(
                    red = (containerColor.red * 0.82f) + (MaterialTheme.colorScheme.surface.red * 0.18f),
                    green = (containerColor.green * 0.82f) + (MaterialTheme.colorScheme.surface.green * 0.18f),
                    blue = (containerColor.blue * 0.82f) + (MaterialTheme.colorScheme.surface.blue * 0.18f),
                    alpha = 1f
                )
            } else {
                containerColor
            }
            val resolvedContentColor = if (isTv && dimUnfocusedOnTv && !isFocused) {
                contentColor.copy(alpha = 0.92f)
            } else {
                contentColor
            }
            Button(
                onClick = onClick,
                modifier = modifier.then(tvModifier),
                enabled = enabled,
                shape = AppShapes.large,
                colors = ButtonDefaults.buttonColors(
                    containerColor = resolvedContainerColor,
                    contentColor = resolvedContentColor
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 0.dp,
                    focusedElevation = 0.dp,
                    pressedElevation = 0.dp
                )
            ) {
                Text(text, fontWeight = labelWeight)
            }
        }

        ActionButtonStyle.Tonal -> {
            FilledTonalButton(
                onClick = onClick,
                modifier = modifier.then(tvModifier),
                enabled = enabled,
                shape = AppShapes.large,
                elevation = ButtonDefaults.filledTonalButtonElevation(
                    defaultElevation = 0.dp,
                    focusedElevation = 0.dp,
                    pressedElevation = 0.dp
                )
            ) {
                Text(text, fontWeight = labelWeight)
            }
        }

        ActionButtonStyle.Outlined -> {
            OutlinedButton(
                onClick = onClick,
                modifier = modifier.then(tvModifier),
                enabled = enabled,
                shape = AppShapes.large,
                border = ButtonDefaults.outlinedButtonBorder(enabled = enabled)
            ) {
                Text(text, fontWeight = labelWeight)
            }
        }
    }
}
