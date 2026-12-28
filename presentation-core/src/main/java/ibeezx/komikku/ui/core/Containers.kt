package ibeezx.komikku.ui.core

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.dp

/** Rounded tonal container for a single row */
@Composable
fun Modifier.tonalCard(color: Color = Color.Unspecified): Modifier = this
    .padding(horizontal = 12.dp, vertical = 2.dp)
    .clip(ForkShapes.card)
    .background(color.takeOrElse { MaterialTheme.colorScheme.surfaceContainer })

/** Rounded tonal container for several rows */
@Composable
fun TonalGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        shape = ForkShapes.group,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp), content = content)
    }
}
