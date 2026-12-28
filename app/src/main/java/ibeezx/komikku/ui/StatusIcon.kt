package ibeezx.komikku.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.ui.graphics.vector.ImageVector
import eu.kanade.tachiyomi.source.model.SManga

fun statusIcon(status: Long): ImageVector = when (status) {
    SManga.ONGOING.toLong() -> Icons.Outlined.Schedule
    SManga.COMPLETED.toLong() -> Icons.Outlined.DoneAll
    SManga.LICENSED.toLong() -> Icons.Outlined.AttachMoney
    SManga.PUBLISHING_FINISHED.toLong() -> Icons.Outlined.Done
    SManga.CANCELLED.toLong() -> Icons.Outlined.Close
    SManga.ON_HIATUS.toLong() -> Icons.Outlined.Pause
    else -> Icons.Outlined.Block
}
