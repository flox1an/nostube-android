package be.nostu.android.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipCoreTest {

    @Test
    fun timelineEditsAndUndo() {
        var project = ClipProject()
        project = project.addSegment(Segment("s1", "src1", duration = 10.0))
        project = project.addSegment(Segment("s2", "src2", duration = 8.0))
        assertEquals(18.0, project.filmLength, 1e-6)
        assertEquals("s2", project.activeId)

        project = project.trimSegment("s1", 2.0, 6.0)
        assertEquals(12.0, project.filmLength, 1e-6)

        project = project.setSpeed("s1", 2f)
        assertEquals(10.0, project.filmLength, 1e-6)

        project = project.splitSegment("s2", 4.0, "s3")
        assertEquals(3, project.segments.size)
        assertEquals("s3", project.activeId)
        assertEquals(4.0, project.segments[1].end, 1e-6)
        assertEquals(4.0, project.segments[2].start, 1e-6)

        project = project.moveSegment("s3", -1)
        assertEquals(listOf("s1", "s3", "s2"), project.segments.map { it.id })

        project = project.setLook(listOf("s1", "s3"), "noir", strength = 0.8f, exposure = 0.25f)
        assertEquals("noir", project.segments[0].look)
        assertEquals(0.25f, project.segments[0].exposure, 1e-6f)
        assertEquals("normal", project.segments[2].look)

        project = project.setAudio(AudioSettings(musicId = "m1", musicStart = 12.5, original = 0.3f, music = 0.9f))
        assertEquals("m1", project.audio.musicId)
        assertEquals(12.5, project.audio.musicStart, 1e-6)

        project = project.removeSegment("s3")
        assertEquals(listOf("s1", "s2"), project.segments.map { it.id })

        // Undo restores the removed segment
        project = project.undo()
        assertEquals(listOf("s1", "s3", "s2"), project.segments.map { it.id })
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidTrimThrows() {
        ClipProject.validateTrim(5.0, 4.0, 10.0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidSpeedThrows() {
        val project = ClipProject().addSegment(Segment("s1", "src1", duration = 5.0))
        project.setSpeed("s1", 1.25f)
    }

    @Test
    fun formatDurationFormatsMinutesAndSeconds() {
        assertEquals("00:00", formatDuration(0.0))
        assertEquals("00:09", formatDuration(9.9))
        assertEquals("01:05", formatDuration(65.2))
        assertEquals("--:--", formatDuration(-1.0))
        assertEquals("--:--", formatDuration(Double.NaN))
    }

    @Test
    fun looksMatchClipCatalog() {
        assertEquals(12, LOOKS.size)
        assertEquals(17, MOTIONS.size)
        assertEquals(7, TRANSITIONS.size)
        assertEquals(4, TEMPLATES.size)
        assertEquals("normal", lookById("unknown").id)
        val noir = lookById("noir")
        assertTrue(noir.curve > 0f)
        assertTrue(noir.vignette > 0f)
        assertTrue(noir.fade > 0f)
        val split = lookById("split")
        assertTrue(split.shift > 0f)
    }

    @Test
    fun v0110FeaturesRedoTransitionsOverlaysVoiceAndBeats() {
        var project = ClipProject()
            .addSegment(Segment("s1", "src1", duration = 5.0))
            .addSegment(Segment("s2", "src2", duration = 5.0))

        // Transition overlap shortens filmLength by TRANSITION_SECONDS
        project = project.setTransition("s2", "whip")
        assertEquals(10.0 - TRANSITION_SECONDS, project.filmLength, 1e-6)

        // Undo & Redo
        val undone = project.undo()
        assertEquals("none", undone.segments[1].transition)
        project = undone.redo()
        assertEquals("whip", project.segments[1].transition)

        // Motion + Frame + Volume + Duplicate
        project = project.setStyle(listOf("s1"), motion = "punch", motionStrength = 0.7f)
        assertEquals("punch", project.segments[0].motion)
        project = project.setFrame("s1", FrameTransform(scale = 1.5f, rotation = 1))
        assertEquals(1, project.segments[0].frame.rotation)
        project = project.setVolume(listOf("s1"), 0f)
        assertEquals(0f, project.segments[0].volume, 1e-6f)
        project = project.duplicateSegment("s2", "s3")
        assertEquals(3, project.segments.size)
        assertEquals("none", project.segments[2].transition)

        // Text overlay with independent color + outline background
        project = project.addOverlay(
            ClipOverlay("o1", OverlayKind.Text, "Hello", style = "outline", color = "#ffd60a", background = "#fe2c55", start = 1.0, end = 4.0)
        )
        assertEquals(1, project.overlays.size)
        assertEquals("#ffd60a", project.overlays[0].color)
        assertEquals("#fe2c55", project.overlays[0].background)

        // Voiceover trim preserves source offset
        project = project.addVoice(VoiceTake("v1", "vt1", at = 1.0, duration = 4.0))
        project = project.trimVoice("v1", 2.0, 4.5)
        assertEquals(2.0, project.voices[0].at, 1e-6)
        assertEquals(1.0, project.voices[0].offset, 1e-6)
        assertEquals(2.5, project.voices[0].duration, 1e-6)

        // Snap cuts to beats
        val snapped = project.snapCutsToBeats(listOf(1.0, 2.0, 3.0, 4.0, 4.2))
        assertTrue(snapped.segments[0].end <= 5.0)
    }

    @Test
    fun eventBuilderProducesNip71ShortWithImetaAndOptions() {
        val parsedTags = ClipEvent.parseTags("#Nostr, bitcoin  #NOSTR  #clip")
        assertEquals(listOf("nostr", "bitcoin", "clip"), parsedTags)

        val video = UploadedVideo(
            url = "https://blossom.primal.net/abc.mp4",
            sha256 = "0123456789abcdef",
            size = 1_234_567L,
            type = "video/mp4",
            image = "https://blossom.primal.net/thumb.jpg",
            fallbacks = listOf("https://cdn.satellite.earth/abc.mp4"),
        )
        val event = ClipEvent.build(
            pubkey = "deadbeef",
            identifier = "clip-id-1",
            fields = PublishFields(
                title = " My Short ",
                description = " Hello Nostr ",
                tags = parsedTags,
                contentWarning = "flashing lights",
                expiresIn = 86400L,
            ),
            video = video,
            width = 1080,
            height = 1920,
            durationSeconds = 12.6,
            timestamp = 1_700_000_000L,
        )

        assertEquals(34236, event.kind)
        assertEquals("Hello Nostr", event.content)
        assertTrue(event.tags.contains(listOf("d", "clip-id-1")))
        assertTrue(event.tags.contains(listOf("title", "My Short")))
        assertTrue(event.tags.contains(listOf("duration", "13")))
        assertTrue(event.tags.contains(listOf("content-warning", "flashing lights")))
        assertTrue(event.tags.contains(listOf("expiration", "1700086400")))
        assertTrue(event.tags.contains(listOf("client", "clip")))
        val imeta = event.tags.first { it.firstOrNull() == "imeta" }
        assertTrue(imeta.contains("dim 1080x1920"))
        assertTrue(imeta.contains("image https://blossom.primal.net/thumb.jpg"))
        assertTrue(imeta.contains("fallback https://cdn.satellite.earth/abc.mp4"))

        // Horizontal video gets kind 34235
        val landscape = ClipEvent.build(
            pubkey = "deadbeef",
            identifier = "clip-id-2",
            fields = PublishFields(title = "Wide", contentWarning = null, expiresIn = 0L),
            video = video,
            width = 1920,
            height = 1080,
            durationSeconds = 5.0,
            timestamp = 1_700_000_000L,
        )
        assertEquals(34235, landscape.kind)
        assertNull(landscape.tags.firstOrNull { it.firstOrNull() == "content-warning" })
        assertNull(landscape.tags.firstOrNull { it.firstOrNull() == "expiration" })
    }

    @Test
    fun overlayFontsBlendsAnimationsAndKeyframeInterpolation() {
        var project = ClipProject().addSegment(Segment("s1", "src1", duration = 6.0))
        val textOverlay = ClipOverlay(
            id = "t1",
            kind = OverlayKind.Text,
            text = "Cinema",
            style = "neon",
            font = "playfair",
            blend = "exclusion",
            animation = "pop",
            align = "left",
            opacity = 0.85f,
            start = 0.0,
            end = 4.0,
            keyframes = listOf(
                OverlayKeyframe(time = 1.0, x = 0.2f, y = 0.3f, size = 0.08f, rotation = 0f),
                OverlayKeyframe(time = 3.0, x = 0.8f, y = 0.7f, size = 0.16f, rotation = 1f),
            ),
        )
        project = project.addOverlay(textOverlay)
        assertEquals(1, project.overlays.size)

        // Interpolation at midpoint (t = 2.0)
        val mid = project.overlays[0].transformAt(2.0)
        assertEquals(0.5f, mid.x, 1e-4f)
        assertEquals(0.5f, mid.y, 1e-4f)
        assertEquals(0.12f, mid.size, 1e-4f)
        assertEquals(0.5f, mid.rotation, 1e-4f)

        // Clamping before first and after last keyframe
        assertEquals(0.2f, project.overlays[0].transformAt(0.0).x, 1e-4f)
        assertEquals(0.8f, project.overlays[0].transformAt(4.0).x, 1e-4f)

        // Image overlay validation
        val imgOverlay = ClipOverlay(
            id = "img1",
            kind = OverlayKind.Image,
            text = "Logo",
            imagePath = "/tmp/logo.png",
            blend = "difference",
            animation = "fade",
            start = 0.5,
            end = 3.5,
        )
        project = project.addOverlay(imgOverlay)
        assertEquals(2, project.overlays.size)

        // Z-order layer reordering
        assertEquals(listOf("t1", "img1"), project.overlays.map { it.id })
        project = project.moveOverlayLayer("t1", +1)
        assertEquals(listOf("img1", "t1"), project.overlays.map { it.id })
        project = project.moveOverlayLayer("t1", -1)
        assertEquals(listOf("t1", "img1"), project.overlays.map { it.id })
    }
}
