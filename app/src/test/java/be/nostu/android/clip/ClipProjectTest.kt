package be.nostu.android.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipProjectTest {
    private fun segment(
        id: String,
        duration: Double = 5.0,
        start: Double = 0.0,
        end: Double = duration,
        transition: String = "none",
    ) = Segment(id, "src-$id", duration = duration, start = start, end = end, transition = transition)

    @Test
    fun `transitions overlap starts and film length by at most half of either clip`() {
        val fast = Segment("fast", "src", duration = 10.0, speed = 2f)
        val withCut = Segment("cut", "src", duration = 10.0, transition = "whip")
        val shortPrevious = Segment("short", "src", duration = 0.2)
        val afterShort = Segment("after", "src", duration = 10.0, transition = "dissolve")

        assertEquals(0.0, ClipProject.overlapBefore(listOf(fast, withCut), 0), 1e-9)
        assertEquals(0.0, ClipProject.overlapBefore(emptyList(), 1), 1e-9)
        assertEquals(0.0, ClipProject.overlapBefore(listOf(fast, withCut.copy(transition = "none")), 1), 1e-9)
        assertEquals(0.3, ClipProject.overlapBefore(listOf(fast, withCut), 1), 1e-9)
        assertEquals(0.1, ClipProject.overlapBefore(listOf(shortPrevious, afterShort), 1), 1e-9)

        val starts = ClipProject.starts(listOf(fast, withCut, afterShort))
        assertEquals(0.0, starts[0], 1e-9)
        assertEquals(4.7, starts[1], 1e-9)
        assertEquals(14.4, starts[2], 1e-9)

        val project = ClipProject().addSegment(fast).addSegment(withCut).addSegment(afterShort)
        assertEquals(24.4, project.filmLength, 1e-9)
        assertTrue(ClipProject.starts(emptyList()).isEmpty())
    }

    @Test
    fun `undo redo squash and selection handle empty history`() {
        val empty = ClipProject()
        assertEquals(empty, empty.undo())
        assertEquals(empty, empty.redo())
        assertNull(empty.active)

        val before = ClipProject().addSegment(segment("a"))
        val edited = before.addSegment(segment("b")).addSegment(segment("c"))
        val squashed = edited.squashTo(before)

        val undone = squashed.undo()
        assertEquals(listOf("a"), undone.segments.map { it.id })
        assertEquals("a", undone.activeId)
        assertEquals(listOf("a", "b", "c"), undone.redo().segments.map { it.id })

        val selected = before.select("missing")
        assertEquals("missing", selected.activeId)
        assertEquals("a", selected.active?.id)
    }

    @Test
    fun `segment mutations keep trim bounds and active selection consistent`() {
        var project = ClipProject()
            .addSegment(segment("a", duration = 10.0))
            .addSegment(segment("b", duration = 10.0))

        project = project.splitSegment("a", 4.0, "a2")
        assertEquals(listOf("a", "a2", "b"), project.segments.map { it.id })
        assertEquals("a2", project.activeId)
        assertEquals(4.0, project.segments[0].max, 1e-9)
        assertEquals(4.0, project.segments[1].min, 1e-9)

        project = project.trimSegment("a2", 5.0, 8.0)
        assertEquals(3.0, project.segments[1].length, 1e-9)
        assertThrows(IllegalArgumentException::class.java) { project.trimSegment("a2", 2.0, 8.0) }
        assertThrows(IllegalArgumentException::class.java) { project.trimSegment("missing", 0.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { project.splitSegment("a", 4.0, "x") }
        assertThrows(IllegalArgumentException::class.java) { project.splitSegment("a2", 5.0, "a2") }
        assertThrows(IllegalArgumentException::class.java) { project.splitSegment("a2", 9.0, "x") }

        project = project.duplicateSegment("a2", "copy")
        assertEquals("copy", project.activeId)
        assertEquals("none", project.segments[2].transition)
        assertThrows(IllegalArgumentException::class.java) { project.duplicateSegment("missing", "x") }
        assertThrows(IllegalArgumentException::class.java) { project.duplicateSegment("a2", "copy") }

        project = project.removeSegment("copy")
        assertEquals("b", project.active?.id)
        assertThrows(IllegalArgumentException::class.java) { project.removeSegment("missing") }

        project = project.moveSegment("a2", 1)
        assertEquals(listOf("a", "b", "a2"), project.segments.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { project.moveSegment("a2", 1) }
        assertThrows(IllegalArgumentException::class.java) { project.moveSegment("a2", 2) }
    }

    @Test
    fun `addSegment rejects invalid ids trims styles frames transitions and volumes`() {
        val base = ClipProject()
        val good = segment("a")

        assertThrows(IllegalArgumentException::class.java) { base.addSegment(segment("")) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(segment("a").copy(sourceId = "")) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good).addSegment(good) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(segment("a", duration = 5.0, end = 6.0)) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(speed = 1.25f)) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(look = "")) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(strength = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(exposure = -1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(motion = "unknown")) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(motionStrength = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(frame = FrameTransform(scale = 4.5f))) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(transition = "unknown")) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good.copy(volume = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { base.addSegment(good, index = 1) }
    }

    @Test
    fun `style transition volume frame and audio setters validate input`() {
        val project = ClipProject()
            .addSegment(segment("a"))
            .addSegment(segment("b"))

        val styled = project.setStyle(listOf("a", "b"), look = "noir", strength = 0.5f, exposure = 0.2f, motion = "punch", motionStrength = 0.3f)
        assertTrue(styled.segments.all { it.look == "noir" && it.strength == 0.5f && it.exposure == 0.2f && it.motion == "punch" && it.motionStrength == 0.3f })

        assertThrows(IllegalArgumentException::class.java) { project.setStyle(listOf("missing"), look = "noir") }
        assertThrows(IllegalArgumentException::class.java) { project.setStyle(listOf("a"), look = "") }
        assertThrows(IllegalArgumentException::class.java) { project.setStyle(listOf("a"), exposure = 1.1f) }
        assertThrows(IllegalArgumentException::class.java) { project.setStyle(listOf("a"), motion = "unknown") }
        assertThrows(IllegalArgumentException::class.java) { project.setTransition("missing", "whip") }
        assertThrows(IllegalArgumentException::class.java) { project.setTransition("a", "unknown") }
        assertThrows(IllegalArgumentException::class.java) { project.setVolume(listOf("missing"), 0.5f) }
        assertThrows(IllegalArgumentException::class.java) { project.setVolume(listOf("a"), 1.1f) }
        assertThrows(IllegalArgumentException::class.java) { project.setFrame("missing", FrameTransform()) }
        assertThrows(IllegalArgumentException::class.java) { project.setFrame("a", FrameTransform(rotation = 4)) }
        assertThrows(IllegalArgumentException::class.java) { project.setAudio(AudioSettings(musicStart = -1.0)) }
        assertThrows(IllegalArgumentException::class.java) { project.setAudio(AudioSettings(original = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { project.setAudio(AudioSettings(music = -0.1f)) }
        assertThrows(IllegalArgumentException::class.java) { project.setAudio(AudioSettings(voice = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { project.setAudio(AudioSettings(musicId = "")) }

        val audio = AudioSettings(musicId = "track", musicStart = 1.5, original = 0.0f, music = 0.5f, voice = 0.25f)
        assertEquals(audio, project.setAudio(audio).audio)
    }

    @Test
    fun `overlay methods validate kinds layers and updates`() {
        val project = ClipProject().addSegment(segment("a"))
        val text = ClipOverlay("t", OverlayKind.Text, "Hello", start = 0.0, end = 2.0)

        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", text = "  ")) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", style = "unknown")) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", color = "#fff")) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", opacity = 0.01f)) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", start = 2.0, end = 2.0)) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", x = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", kind = OverlayKind.Sticker, text = " ")) }
        assertThrows(IllegalArgumentException::class.java) { project.addOverlay(text.copy(id = "bad", kind = OverlayKind.Image, imagePath = null)) }

        val sticker = ClipOverlay("s", OverlayKind.Sticker, "🔥", start = 0.0, end = 2.0)
        val image = ClipOverlay("i", OverlayKind.Image, "Logo", imagePath = "/tmp/logo.png", start = 0.0, end = 2.0)
        var withOverlays = project.addOverlay(text).addOverlay(sticker).addOverlay(image)
        assertThrows(IllegalArgumentException::class.java) { withOverlays.addOverlay(text) }
        assertThrows(IllegalArgumentException::class.java) { withOverlays.updateOverlay("missing") { it } }
        assertThrows(IllegalArgumentException::class.java) { withOverlays.updateOverlay("t") { it.copy(text = "") } }

        withOverlays = withOverlays.updateOverlay("t") { it.copy(id = "ignored", text = "Changed") }
        assertEquals("t", withOverlays.overlays.first().id)
        assertEquals("Changed", withOverlays.overlays.first().text)

        withOverlays = withOverlays.moveOverlayLayer("t", 1)
        assertEquals(listOf("s", "t", "i"), withOverlays.overlays.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { withOverlays.moveOverlayLayer("missing", 1) }
        assertThrows(IllegalArgumentException::class.java) { withOverlays.moveOverlayLayer("t", 2) }
        assertThrows(IllegalArgumentException::class.java) { withOverlays.moveOverlayLayer("s", -1) }

        withOverlays = withOverlays.removeOverlay("i")
        assertEquals(listOf("s", "t"), withOverlays.overlays.map { it.id })
        assertThrows(IllegalArgumentException::class.java) { withOverlays.removeOverlay("missing") }
    }

    @Test
    fun `voice methods validate takes trim offsets and removal`() {
        val project = ClipProject().addSegment(segment("a"))
        assertThrows(IllegalArgumentException::class.java) { project.addVoice(VoiceTake("", "track", 0.0, 1.0)) }
        assertThrows(IllegalArgumentException::class.java) { project.addVoice(VoiceTake("v", "track", -0.1, 1.0)) }
        assertThrows(IllegalArgumentException::class.java) { project.addVoice(VoiceTake("v", "track", 0.0, 0.0)) }
        assertThrows(IllegalArgumentException::class.java) { project.addVoice(VoiceTake("v", "", 0.0, 1.0)) }

        val take = VoiceTake("v1", "track", at = 1.0, duration = 2.0, offset = 0.5, sourceDuration = 5.0)
        var withVoice = project.addVoice(take)
        assertThrows(IllegalArgumentException::class.java) { withVoice.addVoice(take) }
        assertThrows(IllegalArgumentException::class.java) { withVoice.trimVoice("missing", 0.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { withVoice.trimVoice("v1", -0.1, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { withVoice.trimVoice("v1", 2.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { withVoice.trimVoice("v1", 0.0, 6.0) }

        withVoice = withVoice.trimVoice("v1", 0.5, 2.0)
        val trimmed = withVoice.voices.single()
        assertEquals(0.5, trimmed.at, 1e-9)
        assertEquals(0.0, trimmed.offset, 1e-9)
        assertEquals(1.5, trimmed.duration, 1e-9)

        withVoice = withVoice.removeVoice("v1")
        assertTrue(withVoice.voices.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { withVoice.removeVoice("v1") }
    }

    @Test
    fun `snapCutsToBeats moves the cut to the nearest reachable beat`() {
        val project = ClipProject().addSegment(segment("a")).addSegment(segment("b"))

        assertEquals(project, project.snapCutsToBeats(emptyList()))
        val single = ClipProject().addSegment(segment("a"))
        assertEquals(single, single.snapCutsToBeats(listOf(1.0)))

        val snapped = project.snapCutsToBeats(listOf(1.0, 4.8, 6.0), minLength = 0.3)
        assertEquals(4.8, snapped.segments[0].end, 1e-9)
        assertEquals(5.0, snapped.segments[1].end, 1e-9)

        val unchanged = project.snapCutsToBeats(listOf(0.1, 9.0), minLength = 0.3)
        assertEquals(5.0, unchanged.segments[0].end, 1e-9)

        val overlapProject = project.setTransition("b", "whip")
        // Cut is at 4.7 due to the 0.3s overlap; a beat at 4.4 maps to end = 4.7.
        val overlapSnapped = overlapProject.snapCutsToBeats(listOf(4.4), minLength = 0.3)
        assertEquals(4.7, overlapSnapped.segments[0].end, 1e-9)
    }

    @Test
    fun `validators accept boundaries and reject non-finite values`() {
        ClipProject.validateTrim(0.0, 5.0, 5.0)
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateTrim(Double.NaN, 5.0, 5.0) }
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateTrim(0.0, 5.0, 0.0) }
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateTrim(0.0, 5.0, -1.0) }

        ClipProject.validateSpeed(0.5f)
        ClipProject.validateSpeed(3f)
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateSpeed(0.0f) }
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateSpeed(4f) }

        ClipProject.validateStyle("normal", 0f, -1f, "none", 0f)
        ClipProject.validateStyle("normal", 1f, 1f, "punch", 1f)
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateStyle("", 1f, 0f, "none", 1f) }
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateStyle("normal", 1f, 0f, "punch", 1.1f) }

        assertTrue(FrameTransform().isDefault)
        assertFalse(FrameTransform(scale = 1.1f).isDefault)
        assertFalse(FrameTransform(x = 0.1f).isDefault)
        assertFalse(FrameTransform(y = 0.1f).isDefault)
        assertFalse(FrameTransform(rotation = 1).isDefault)
        ClipProject.validateFrame(FrameTransform(scale = 0.5f, x = -1f, y = 1f, rotation = 3))
        ClipProject.validateFrame(FrameTransform(scale = 4f, x = 1f, y = -1f))
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateFrame(FrameTransform(scale = 0.4f)) }
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateFrame(FrameTransform(x = 1.1f)) }
        assertThrows(IllegalArgumentException::class.java) { ClipProject.validateFrame(FrameTransform(rotation = -1)) }
    }

    @Test
    fun `overlay transform falls back to base values for missing keyframe fields`() {
        val overlay = ClipOverlay(
            id = "o",
            kind = OverlayKind.Text,
            text = "Hi",
            x = 0.4f,
            y = 0.6f,
            size = 0.1f,
            rotation = 0.5f,
            keyframes = listOf(
                OverlayKeyframe(time = 2.0, x = 0.8f, y = 0.2f),
                OverlayKeyframe(time = 0.0, x = 0.2f, y = 0.4f),
            ),
        )

        val before = overlay.transformAt(-1.0)
        assertEquals(0.2f, before.x, 1e-6f)
        assertEquals(0.4f, before.y, 1e-6f)
        assertEquals(0.1f, before.size, 1e-6f)
        assertEquals(0.5f, before.rotation, 1e-6f)

        val mid = overlay.transformAt(1.0)
        assertEquals(0.5f, mid.x, 1e-6f)
        assertEquals(0.3f, mid.y, 1e-6f)
        assertEquals(0.1f, mid.size, 1e-6f)
        assertEquals(0.5f, mid.rotation, 1e-6f)

        val after = overlay.transformAt(3.0)
        assertEquals(0.8f, after.x, 1e-6f)
        assertEquals(0.2f, after.y, 1e-6f)

        val single = overlay.copy(keyframes = listOf(OverlayKeyframe(time = 1.0, x = 0.1f, y = 0.2f)))
        assertEquals(0.1f, single.transformAt(0.0).x, 1e-6f)
        assertEquals(0.2f, single.transformAt(2.0).y, 1e-6f)
    }
}
