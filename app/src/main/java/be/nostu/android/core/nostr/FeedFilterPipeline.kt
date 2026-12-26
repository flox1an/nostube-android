package be.nostu.android.core.nostr

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class FeedFilterResult(
    val videos: List<VideoItem>,
    val groupedHiddenCount: Int,
    val trustHiddenCount: Int
)

/**
 * Pure Kotlin feed filtering pipeline mirroring nostu.be's `daily-grouping.ts` and `useTrustFilter.tsx`.
 */
object FeedFilterPipeline {
    /** Minimum personalized trust score (0–1) to pass the trust filter. */
    const val MIN_PERSONAL_SCORE = 0.4

    /** Minimum global NosTube video indicator score (0–1) to pass the trust filter. */
    const val MIN_GLOBAL_SCORE = 0.2

    private val UTC_DAY_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC)

    /**
     * Sorts videos with active live streams pinned first and newest-first by `publishedAt`.
     * When `enabled` is true, keeps at most one long-form video, one short, and one live stream per creator per UTC day.
     */
    fun applyDailyGrouping(videos: List<VideoItem>, enabled: Boolean): List<VideoItem> {
        val sorted = videos.sortedWith(
            compareByDescending<VideoItem> { it.isLive }.thenByDescending { it.publishedAt }
        )
        if (!enabled) return sorted

        val seen = HashSet<String>(sorted.size)
        val kept = ArrayList<VideoItem>(sorted.size)
        for (video in sorted) {
            val typeKey = when {
                video.isLive -> "live"
                video.isShort -> "shorts"
                else -> "videos"
            }
            val day = UTC_DAY_FORMAT.format(Instant.ofEpochSecond(video.publishedAt))
            val key = "$typeKey:${video.creatorPubkey}:$day"
            if (seen.add(key)) {
                kept.add(video)
            }
        }
        return kept
    }

    /**
     * Checks whether an author passes the NosTube trust filter:
     * - Current logged-in user always passes
     * - Followed creators (kind 10020) always pass
     * - Otherwise requires both personal score >= 40% and global video score >= 20%
     */
    fun passesTrustFilter(
        authorPubkey: String,
        currentUserPubkey: String?,
        followedPubkeys: Set<String>,
        trustDetail: TrustScoreDetail?
    ): Boolean {
        if (currentUserPubkey != null && authorPubkey == currentUserPubkey) return true
        if (authorPubkey in followedPubkeys) return true
        if (trustDetail == null) return false
        val globalScore = trustDetail.globalScore ?: return false
        return trustDetail.score >= MIN_PERSONAL_SCORE && globalScore >= MIN_GLOBAL_SCORE
    }

    /**
     * Applies daily grouping (optional) followed by trust filtering (optional),
     * matching the exact HomePage pipeline order in nostu.be.
     */
    fun filterFeed(
        videos: List<VideoItem>,
        groupPerDay: Boolean,
        trustFilterEnabled: Boolean,
        trustScoresLoaded: Boolean,
        currentUserPubkey: String?,
        followedPubkeys: Set<String>,
        trustDetails: Map<String, TrustScoreDetail>
    ): FeedFilterResult {
        val grouped = applyDailyGrouping(videos, groupPerDay)
        val groupedHidden = (videos.size - grouped.size).coerceAtLeast(0)

        if (!trustFilterEnabled || !trustScoresLoaded) {
            return FeedFilterResult(
                videos = grouped,
                groupedHiddenCount = groupedHidden,
                trustHiddenCount = 0
            )
        }

        val trusted = grouped.filter { video ->
            val author = video.creatorPubkey
            passesTrustFilter(
                authorPubkey = author,
                currentUserPubkey = currentUserPubkey,
                followedPubkeys = followedPubkeys,
                trustDetail = trustDetails[author]
            )
        }
        val trustHidden = (grouped.size - trusted.size).coerceAtLeast(0)

        return FeedFilterResult(
            videos = trusted,
            groupedHiddenCount = groupedHidden,
            trustHiddenCount = trustHidden
        )
    }
}
