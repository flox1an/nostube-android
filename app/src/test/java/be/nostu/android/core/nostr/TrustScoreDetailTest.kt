package be.nostu.android.core.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrustScoreDetailTest {
    @Test
    fun `percentage truncates and clamps to zero through one hundred`() {
        assertEquals(0, TrustScoreDetail(score = -0.5).percentage)
        assertEquals(12, TrustScoreDetail(score = 0.129).percentage)
        assertEquals(99, TrustScoreDetail(score = 0.999).percentage)
        assertEquals(100, TrustScoreDetail(score = 2.0).percentage)
        assertEquals(0, TrustScoreDetail(score = Double.NaN).percentage)
    }

    @Test
    fun `global score averages only recognized video indicators`() {
        assertNull(TrustScoreDetail(score = 0.5).globalScore)
        assertNull(TrustScoreDetail(score = 0.5, validators = mapOf("other:report_penalty" to 0.2)).globalScore)

        val detail = TrustScoreDetail(
            score = 0.8,
            validators = mapOf(
                "nostube:video_creator_activity" to 0.4,
                "other:video_viewer_engagement" to 0.6,
                "video_creator_comments" to 0.8,
                "nostube:other" to 0.1,
            ),
        )
        assertEquals(0.6, detail.globalScore!!, 1e-9)
        assertNull(detail.reportPenalty)

        val penalized = TrustScoreDetail(
            score = 0.8,
            validators = mapOf(
                "nostube:video_creator_activity" to 0.5,
                "nostube:report_penalty" to 0.25,
            ),
        )
        assertEquals(0.5, penalized.globalScore!!, 1e-9)
        assertEquals(0.25, penalized.reportPenalty!!, 1e-9)
    }
}
