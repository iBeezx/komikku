package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import eu.kanade.presentation.category.visualName
import ibeezx.komikku.ui.PillTabRow
import tachiyomi.domain.category.model.Category

@Composable
internal fun LibraryTabs(
    categories: List<Category>,
    pagerState: PagerState,
    hasNewChapters: (Category) -> Boolean,
    onTabItemClick: (Int) -> Unit,
) {
    val titles = categories.map { it.visualName }
    val badges = remember(categories.size) { List<Int?>(categories.size) { null } }
    val dots = remember(categories, hasNewChapters) { categories.map(hasNewChapters) }
    Column(modifier = Modifier.zIndex(2f)) {
        PillTabRow(
            titles = titles,
            badges = badges,
            dots = dots,
            selectedIndex = pagerState.targetPage.coerceAtMost(categories.lastIndex),
            onClick = onTabItemClick,
        )
    }
}
