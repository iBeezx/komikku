package ibeezx.komikku.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMerge
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Phone actions under the cover: one centered pill split in segments
 * (status, update interval, tracking) and the WebView button apart.
 */
@Composable
fun MangaQuickActions(
    status: Long,
    tracking: Boolean,
    onTrackingClick: () -> Unit,
    onIntervalClick: (() -> Unit)?,
    onWebViewClick: (() -> Unit)?,
    onWebViewLongClick: (() -> Unit)?,
    onMergeClick: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    // Two columns that line up with the cover and the info above
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 12.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (onWebViewClick != null) {
            // Same width as the cover
            Surface(color = colors.primary, shape = CircleShape) {
                Row(
                    modifier = Modifier
                        .combinedClickable(onClick = onWebViewClick, onLongClick = onWebViewLongClick)
                        .size(width = 140.dp, height = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(imageVector = Icons.Outlined.Public, contentDescription = null)
                    Text(
                        text = stringResource(MR.strings.action_web_view),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Segment(
                icon = statusIcon(status),
                contentDescription = stringResource(MR.strings.status),
                start = true,
            )
            Segment(
                icon = Icons.Outlined.HourglassEmpty,
                contentDescription = stringResource(MR.strings.pref_library_update_interval),
                onClick = onIntervalClick,
            )
            Segment(
                icon = if (tracking) Icons.Outlined.Done else Icons.Outlined.Sync,
                contentDescription = stringResource(MR.strings.action_track),
                container = if (tracking) colors.primaryContainer else colors.surfaceContainerHigh,
                end = onMergeClick == null,
                onClick = onTrackingClick,
            )
            if (onMergeClick != null) {
                Segment(
                    icon = Icons.AutoMirrored.Outlined.CallMerge,
                    contentDescription = stringResource(SYMR.strings.merge),
                    end = true,
                    onClick = onMergeClick,
                )
            }
        }
    }
}

@Composable
private fun RowScope.Segment(
    icon: ImageVector,
    contentDescription: String?,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    start: Boolean = false,
    end: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    // Round outer corners, small inner ones
    val left = if (start) 24.dp else 6.dp
    val right = if (end) 24.dp else 6.dp
    Surface(
        modifier = Modifier.weight(1f),
        color = container,
        shape = RoundedCornerShape(left, right, right, left),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier
                .combinedClickable(enabled = onClick != null, onClick = { onClick?.invoke() }, onLongClick = onLongClick)
                .fillMaxWidth()
                .height(48.dp)
                .padding(vertical = 13.dp),
        )
    }
}
