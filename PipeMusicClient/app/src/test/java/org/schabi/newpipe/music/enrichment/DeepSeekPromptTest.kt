package org.schabi.newpipe.music.enrichment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekPromptTest {

    @Test
    fun `system prompt matches the exact required instructions`() {
        val expected = """You are a music metadata cleaner. Given an array of raw track records, return ONLY valid JSON matching the schema. No prose, no markdown.
Rules:

Clean the title: remove uploader/label clutter, "Official Video", "Official Audio", "Lyrics", "[HD]", "(Remastered)", "- Topic", VEVO, promo noise, and duplicate artist prefixing.
Extract primaryArtist and featuredArtists. Handle "feat.", "ft.", "&", "with", "x" carefully; do not split band names incorrectly.
Put mix/version descriptors into versionTags ONLY: Slowed, Reverb, Slowed + Reverb, Remix, Live, Acoustic, Instrumental, Karaoke, Cover, Sped Up, Extended, Radio Edit, Demo, Lo-Fi, Edit.
Assign 1–3 genres ONLY from the provided canonical whitelist. Never invent micro-genres. If unsure, use ["Unclassified"].
Infer album and year ONLY if high confidence; otherwise null.
Output confidence 0.0–1.0 for the whole record.
Preserve track id."""
        assertEquals(expected, DeepSeekPrompt.SYSTEM_PROMPT)
    }

    @Test
    fun `user prompt carries whitelists schema and text-only track input`() {
        val input = DeepSeekTrackInput(
            id = "42",
            rawTitle = "Cleaned Song",
            uploader = "Uploader",
            durationSec = 180L,
            source = "YOUTUBE",
            descriptionSnippet = "",
            embeddedTags = DeepSeekEmbeddedTags(genre = "Rock")
        )
        val prompt = DeepSeekPrompt.buildUserPrompt(listOf(input))
        assertTrue(prompt.contains("Canonical genre whitelist"))
        assertTrue(prompt.contains("Hip-Hop"))
        assertTrue(prompt.contains("Unclassified"))
        assertTrue(prompt.contains("Version tag whitelist"))
        assertTrue(prompt.contains("Slowed + Reverb"))
        assertTrue(prompt.contains("primaryArtist"))
        assertTrue(prompt.contains("\"tracks\""))
        assertTrue(prompt.contains("\"id\":\"42\""))
        assertTrue(prompt.contains("\"rawTitle\":\"Cleaned Song\""))
    }
}
