package be.nostu.android.core.nostr

import androidx.compose.runtime.Immutable

/**
 * A single visual row in a mixed landscape + vertical-short timeline.
 * - [LandscapeRow] renders 16:9 cards (`wideColumns` per row).
 * - [ShortsRow] renders 9:16 vertical short cards (`shortColumns` per row) and carries the
 *   starting index into [MixedFeedPlan.allShorts] so tapping any short opens the vertical
 *   Shorts player with the full contextual shorts list.
 */
@Immutable
sealed interface MixedFeedRow {
    val key: String

    @Immutable
    data class LandscapeRow(
        override val key: String,
        val videos: List<VideoItem>
    ) : MixedFeedRow

    @Immutable
    data class ShortsRow(
        override val key: String,
        val shorts: List<VideoItem>,
        val startIndexInAllShorts: Int,
        val isFirstInBlock: Boolean,
        val isLastInBlock: Boolean
    ) : MixedFeedRow
}

@Immutable
data class MixedFeedPlan(
    val rows: List<MixedFeedRow>,
    val allShorts: List<VideoItem>
)

/**
 * Builds interleaved blocks of landscape videos and 9:16 portrait shorts (mirroring nostu.be's
 * `VideoGrid` auto-layout, adapted for mobile with clean 2-landscape / 4-short alternating blocks).
 *
 * - Keeps landscape videos strictly newest-first and shorts strictly newest-first.
 * - Starts with whichever format has the newer leading timestamp so the freshest upload is on top.
 * - Never crops vertical shorts into 16:9 cards.
 */
object MixedFeedLayout {

    fun buildMixedPlan(
        videos: List<VideoItem>,
        wideColumns: Int = 1,
        shortColumns: Int = 2,
        wideRowsPerBlock: Int = 2,
        shortRowsPerBlock: Int = 2
    ): MixedFeedPlan {
        val safeWideCols = wideColumns.coerceAtLeast(1)
        val safeShortCols = shortColumns.coerceAtLeast(2)

        val longVideos = videos.filter { !it.isShort }
        val shorts = videos.filter { it.isShort }

        val wideChunks = longVideos.chunked(safeWideCols)
        val shortChunks = shorts.chunked(safeShortCols)

        val rows = ArrayList<MixedFeedRow>(wideChunks.size + shortChunks.size)
        var wideIdx = 0
        var shortIdx = 0

        // Start with whichever format has the newest top video
        val newestLongTs = longVideos.firstOrNull()?.publishedAt ?: Long.MIN_VALUE
        val newestShortTs = shorts.firstOrNull()?.publishedAt ?: Long.MIN_VALUE
        var nextIsShorts = shortChunks.isNotEmpty() && (wideChunks.isEmpty() || newestShortTs > newestLongTs)

        while (wideIdx < wideChunks.size || shortIdx < shortChunks.size) {
            if (!nextIsShorts && wideIdx < wideChunks.size) {
                var emitted = 0
                while (emitted < wideRowsPerBlock && wideIdx < wideChunks.size) {
                    val chunk = wideChunks[wideIdx]
                    rows.add(
                        MixedFeedRow.LandscapeRow(
                            key = "wide_${safeWideCols}_${chunk.first().id}",
                            videos = chunk
                        )
                    )
                    wideIdx++
                    emitted++
                }
                if (shortIdx < shortChunks.size) nextIsShorts = true
            } else if (shortIdx < shortChunks.size) {
                val blockCount = minOf(shortRowsPerBlock, shortChunks.size - shortIdx)
                for (b in 0 until blockCount) {
                    val chunk = shortChunks[shortIdx]
                    rows.add(
                        MixedFeedRow.ShortsRow(
                            key = "short_${safeShortCols}_${chunk.first().id}",
                            shorts = chunk,
                            startIndexInAllShorts = shortIdx * safeShortCols,
                            isFirstInBlock = b == 0,
                            isLastInBlock = b == blockCount - 1
                        )
                    )
                    shortIdx++
                }
                if (wideIdx < wideChunks.size) nextIsShorts = false
            } else {
                nextIsShorts = !nextIsShorts
            }
        }

        return MixedFeedPlan(rows = rows, allShorts = shorts)
    }
}
