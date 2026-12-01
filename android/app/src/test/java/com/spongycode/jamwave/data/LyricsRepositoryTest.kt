package com.spongycode.jamwave.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRepositoryTest {

    @Test
    fun `parses lrc timestamps, multi-tag lines, and finds active line`() {
        val lrc = """
            [ar:Arijit Singh]
            [00:09.44] Mujhko itna bataye koi
            [00:13.40]
            [00:19.02][00:45.10] Kaise tujhse dil na lagaye koi
        """.trimIndent()

        val lines = LyricsRepository.parseLrc(lrc)
        assertEquals(4, lines.size)
        assertEquals(9440L, lines[0].timeMs)
        assertEquals("Mujhko itna bataye koi", lines[0].text)
        assertEquals(13400L, lines[1].timeMs)
        assertEquals("", lines[1].text)
        assertEquals(19020L, lines[2].timeMs)
        assertEquals(45100L, lines[3].timeMs)

        assertEquals(-1, LyricsRepository.findActiveLineIndex(lines, 5000L))
        assertEquals(0, LyricsRepository.findActiveLineIndex(lines, 9440L))
        assertEquals(1, LyricsRepository.findActiveLineIndex(lines, 15000L))
        assertEquals(3, LyricsRepository.findActiveLineIndex(lines, 50000L))
    }

    @Test
    fun `selects duration-matched candidate and flags intro mismatch`() {
        val radio = LrcLibCandidateDto(
            id = 1L,
            trackName = "Kesariya",
            artistName = "Arijit Singh",
            duration = 180.0,
            syncedLyrics = "[00:09.00] Line short",
        )
        val album = LrcLibCandidateDto(
            id = 2L,
            trackName = "Kesariya (From \"Brahmastra\")",
            artistName = "Pritam, Arijit Singh",
            duration = 268.0,
            syncedLyrics = "[00:14.00] Line full",
        )

        val exact = LyricsRepository.selectBestCandidate(listOf(radio, album), 268_000L, "Arijit Singh")
        assertNotNull(exact)
        assertTrue(exact!!.isSynced)
        assertFalse(exact.hasDurationMismatch)
        assertEquals(14000L, exact.lines.first().timeMs)

        // Music video is 16s longer than album track -> keeps synced mode but flags mismatch
        val mismatch = LyricsRepository.selectBestCandidate(listOf(album), 284_000L, "")
        assertNotNull(mismatch)
        assertTrue(mismatch!!.isSynced)
        assertTrue(mismatch.hasDurationMismatch)
        assertEquals(16, mismatch.mismatchSeconds)
    }

    @Test
    fun `cleans youtube titles and parses vtt captions`() {
        assertEquals(
            "Kesariya - Brahmastra",
            LyricsRepository.cleanYouTubeTitle("Kesariya - Brahmastra (Official Video) | Ranbir Kapoor, Alia"),
        )

        val vtt = """
            WEBVTT

            00:00:12.500 --> 00:00:15.000
            <c>First caption line</c>

            00:00:16.000 --> 00:00:19.000
            Second caption line
        """.trimIndent()
        val parsed = LyricsRepository.parseSubtitlesVttOrSrt(vtt)
        assertEquals(2, parsed.size)
        assertEquals(12500L, parsed[0].timeMs)
        assertEquals("First caption line", parsed[0].text)

        // Music-video +28s intro offset alignment check
        val syncedOffset = 37_440L - 9_440L
        assertEquals(
            9_440L,
            LyricsRepository.computeEffectivePositionMs(37_440L, syncedOffset),
        )
        assertEquals(
            37_440L,
            LyricsRepository.computeLineSeekPositionMs(9_440L, syncedOffset),
        )
    }

    @Test
    fun `decodes lrclib json safely when duration or metadata fields are null`() {
        val rawJson = """
            [
              {
                "id": 10,
                "trackName": null,
                "artistName": null,
                "duration": null,
                "instrumental": false,
                "hasWordSync": true,
                "syncedLyrics": null,
                "plainLyrics": null
              },
              {
                "id": 5005961,
                "trackName": "Kesariya (From \"Brahmastra\")",
                "artistName": "Arijit Singh",
                "duration": 268.0,
                "hasWordSync": true,
                "syncedLyrics": "[00:09.44] Line 1"
              }
            ]
        """.trimIndent()
        val decoded = LyricsRepository.decodeSearchResponse(rawJson)
        assertEquals(2, decoded.size)
        val matched = LyricsRepository.selectBestCandidate(decoded, 269_000L, "Arijit Singh")
        assertNotNull(matched)
        assertTrue(matched!!.isSynced)
        assertEquals(1, matched.lines.size)
    }

    @Test
    fun `prefers latin then devanagari over other scripts on tied candidates`() {
        val shahmukhi = LrcLibCandidateDto(
            id = 12049050L,
            trackName = "Amplifier",
            artistName = "Imran Khan",
            duration = 233.0,
            syncedLyrics = "[00:36.08] کالیاں باریاں وے گڈیاں نوں میں لاواں\n[00:39.88] Speed میں دو سو وی دی چلاں",
        )
        val hindi = LrcLibCandidateDto(
            id = 200L,
            trackName = "Amplifier",
            artistName = "Imran Khan",
            duration = 233.0,
            syncedLyrics = "[00:36.08] कालियाँ बारियाँ वे गड्डियाँ नूँ मैं लावाँ",
        )
        val romanized = LrcLibCandidateDto(
            id = 25333381L,
            trackName = "Amplifier",
            artistName = "Imran Khan",
            duration = 233.0,
            syncedLyrics = "[00:35.90] Kaaliyan Baariyan Ve Gaddiyaan Nu Main Lawaan",
        )

        // Latin outranks both Devanagari and Shahmukhi/Arabic even when listed last.
        val pickedLatin = LyricsRepository.selectBestCandidate(
            candidates = listOf(shahmukhi, hindi, romanized),
            trackDurationMs = 233_000L,
            artistHint = "Imran Khan",
        )
        assertEquals(
            "Kaaliyan Baariyan Ve Gaddiyaan Nu Main Lawaan",
            pickedLatin?.lines?.first()?.text,
        )

        // Devanagari outranks other scripts (Shahmukhi/Gurmukhi) when no Latin version exists.
        val pickedHindi = LyricsRepository.selectBestCandidate(
            candidates = listOf(shahmukhi, hindi),
            trackDurationMs = 233_000L,
            artistHint = "Imran Khan",
        )
        assertEquals(
            "कालियाँ बारियाँ वे गड्डियाँ नूँ मैं लावाँ",
            pickedHindi?.lines?.first()?.text,
        )

        // Multi-artist separator normalization ensures Baby Doll Romanized beats Gurmukhi.
        val babyDollGurmukhi = LrcLibCandidateDto(
            id = 24603894L,
            trackName = "Baby Doll",
            artistName = "Kanika Kapoor, Meet Bros Anjjan",
            duration = 214.0,
            syncedLyrics = "[00:04.41] ਸੋਨਾ ਸੋਨੇ ਪਟੋਲੇ ਲੱਖਾਂ\n[00:07.09] ਸੋਨਾ ਸੋਨੇ ਪਟੋਲੇ Baby",
        )
        val babyDollLatin = LrcLibCandidateDto(
            id = 16995458L,
            trackName = "Baby Doll",
            artistName = "Meet Bros Anjjan,Kanika Kapoor",
            duration = 214.0,
            syncedLyrics = "[00:04.70] Sona Sone Patole Lakhaan",
        )
        val pickedBabyDoll = LyricsRepository.selectBestCandidate(
            candidates = listOf(babyDollGurmukhi, babyDollLatin),
            trackDurationMs = 214_000L,
            artistHint = "Kanika Kapoor, Meet Bros Anjjan",
        )
        assertEquals("Sona Sone Patole Lakhaan", pickedBabyDoll?.lines?.first()?.text)

        // Unrelated Latin track with large duration mismatch must never beat exact artist+duration track.
        val wrongLatinTrack = LrcLibCandidateDto(
            id = 999L,
            trackName = "Amplifier",
            artistName = "Squeeze",
            duration = 259.0,
            syncedLyrics = "[00:15.45] Sing",
        )
        val fallbackShahmukhi = LyricsRepository.selectBestCandidate(
            candidates = listOf(wrongLatinTrack, shahmukhi),
            trackDurationMs = 233_000L,
            artistHint = "Imran Khan",
        )
        assertTrue(fallbackShahmukhi?.lines?.first()?.text?.contains("کالیاں") == true)
    }
}
