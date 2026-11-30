package moe.styx.styx2m.components.player

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.styx.common.compose.components.AppShapes
import moe.styx.common.compose.components.darkScheme

internal val topPlayerScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Black.copy(alpha = 0.78f),
        0.58f to Color.Black.copy(alpha = 0.34f),
        1f to Color.Transparent
    )
)

internal val bottomPlayerScrimBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0f to Color.Transparent,
        0.42f to Color.Black.copy(alpha = 0.43f),
        1f to Color.Black.copy(alpha = 0.86f)
    )
)

@Composable
internal fun SpecialChapterBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    Surface(
        modifier = modifier,
        color = darkScheme.secondary.copy(alpha = 0.22f),
        shape = AppShapes.small
    ) {
        Text(
            text = "OP/ED",
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            style = if (compact) {
                TextStyle(fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = darkScheme.secondary)
            } else {
                MaterialTheme.typography.labelSmall.copy(color = darkScheme.secondary)
            }
        )
    }
}
