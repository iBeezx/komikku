package ibeezx.komikku.ui.core

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Corner tokens of the fork. Change them here instead of in each screen. */
object ForkShapes {
    val extraSmall = RoundedCornerShape(8.dp)
    val small = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(16.dp)
    val cardLarge = RoundedCornerShape(24.dp)
    val group = RoundedCornerShape(28.dp)

    /** Rows of a group: large outer corners, small inner ones */
    fun segment(index: Int, lastIndex: Int): RoundedCornerShape {
        val top = if (index == 0) SEGMENT_OUTER else SEGMENT_INNER
        val bottom = if (index == lastIndex) SEGMENT_OUTER else SEGMENT_INNER
        return RoundedCornerShape(top, top, bottom, bottom)
    }

    private val SEGMENT_OUTER = 20.dp
    private val SEGMENT_INNER = 4.dp
}
