package pw.komet.app.frontend.stories

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.PreviewActivity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import pw.komet.app.data.stories.StoryOwner
import pw.komet.app.data.stories.StoryPreview

@RunWith(AndroidJUnit4::class)
class StoriesFoldTest {
    private data class Fold(val expandedCount: Int, val items: List<FoldingStory>, val toolbarWidth: Int)

    @Test
    fun onlyPublishedVisibleStoriesKeepTheirRowPositionsAndOccupyTheToolbar() = runBlocking {
        val own = StoryPreview(StoryOwner(42))
        val publishedOwn = own.copy(totalCount = 1)
        val first = StoryPreview(StoryOwner(7), totalCount = 1)
        val second = StoryPreview(StoryOwner(9), totalCount = 1)
        var rings by mutableStateOf(listOf(own))
        val frames = Channel<Fold>(Channel.CONFLATED)

        suspend fun expect(expected: Fold) {
            var actual: Fold? = null
            withTimeoutOrNull(5_000) {
                frames.receiveAsFlow().first { frame ->
                    actual = frame
                    frame == expected
                }
            }
            assertEquals(expected, actual)
        }

        ActivityScenario.launch(PreviewActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f), LocalLayoutDirection provides LayoutDirection.Ltr) {
                        val row = rememberLazyListState()
                        val folded = rememberFoldingStories(rings, row)
                        var toolbarWidth by remember { mutableIntStateOf(-1) }
                        Column {
                            LazyRow(
                                modifier = Modifier.width(300.dp), state = row,
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(rings, key = { it.owner.ownerId }) { ring ->
                                    Box(Modifier.size(if (ring == publishedOwn) 82.dp else 62.dp, 62.dp))
                                }
                            }
                            Box(Modifier.onSizeChanged { toolbarWidth = it.width }) { FoldRoom(folded) { 1f } }
                        }
                        LaunchedEffect(folded) {
                            snapshotFlow { Fold(row.layoutInfo.totalItemsCount, folded.value, toolbarWidth) }
                                .collect { frames.trySend(it) }
                        }
                    }
                }
            }
            expect(Fold(1, emptyList(), 0))
            scenario.onActivity { rings = listOf(own, first, second) }
            expect(Fold(3, listOf(FoldingStory(first, 88), FoldingStory(second, 162)), 56))
            scenario.onActivity { rings = listOf(publishedOwn, first, second) }
            expect(Fold(3, listOf(FoldingStory(publishedOwn, 14), FoldingStory(first, 108), FoldingStory(second, 182)), 74))
            scenario.onActivity { rings = listOf(own) }
            expect(Fold(1, emptyList(), 0))
        }
    }
}
