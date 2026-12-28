package ibeezx.komikku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/** Phone header: a fixed-size cover next to an info column of the same height */
@Composable
fun CoverInfoRow(
    cover: @Composable () -> Unit,
    info: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            cover()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), content = info)
        },
    ) { (coverMeasurable, infoMeasurable), constraints ->
        // Every cover has the same size, a long title is cut with "..."
        val coverWidth = COVER_WIDTH.roundToPx()
        val coverHeight = COVER_HEIGHT.roundToPx()
        val spacing = 16.dp.roundToPx()
        val infoWidth = (constraints.maxWidth - coverWidth - spacing).coerceAtLeast(0)
        // Allow info column to grow past coverHeight for large fonts without leaving an oversized gap
        val infoPlaceable = infoMeasurable.measure(
            Constraints(minWidth = infoWidth, maxWidth = infoWidth, minHeight = coverHeight, maxHeight = Constraints.Infinity),
        )
        val height = maxOf(coverHeight, infoPlaceable.height)
        val coverPlaceable = coverMeasurable.measure(Constraints.fixed(coverWidth, coverHeight))
        layout(constraints.maxWidth, height) {
            coverPlaceable.placeRelative(0, height - coverHeight)
            infoPlaceable.placeRelative(coverWidth + spacing, 0)
        }
    }
}

private val COVER_WIDTH = 140.dp
private val COVER_HEIGHT = 210.dp

@Composable
fun InfoPill(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun MangaFavoriteButton(
    favorite: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (favorite) colors.onPrimary else colors.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(CircleShape)
            .background(if (favorite) colors.primary else colors.surfaceContainerHigh)
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(if (favorite) MR.strings.in_library else MR.strings.add_to_library),
            style = MaterialTheme.typography.titleSmall,
            color = contentColor,
        )
    }
}
