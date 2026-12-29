package org.schabi.newpipe.music.enrichment

import org.json.JSONArray
import org.json.JSONObject

/** Prompt construction for DeepSeek. Audio is never included; only text metadata is sent. */
object DeepSeekPrompt {

    /** The exact system prompt required for Banger Bin metadata cleaning. */
    const val SYSTEM_PROMPT = """You are a music metadata cleaner. Given an array of raw track records, return ONLY valid JSON matching the schema. No prose, no markdown.
Rules:

Clean the title: remove uploader/label clutter, "Official Video", "Official Audio", "Lyrics", "[HD]", "(Remastered)", "- Topic", VEVO, promo noise, and duplicate artist prefixing.
Extract primaryArtist and featuredArtists. Handle "feat.", "ft.", "&", "with", "x" carefully; do not split band names incorrectly.
Put mix/version descriptors into versionTags ONLY: Slowed, Reverb, Slowed + Reverb, Remix, Live, Acoustic, Instrumental, Karaoke, Cover, Sped Up, Extended, Radio Edit, Demo, Lo-Fi, Edit.
Assign 1–3 genres ONLY from the provided canonical whitelist. Never invent micro-genres. If unsure, use ["Unclassified"].
Infer album and year ONLY if high confidence; otherwise null.
Output confidence 0.0–1.0 for the whole record.
Preserve track id."""

    const val OUTPUT_SCHEMA =
        """{"results":[{"id":"string","title":"string","primaryArtist":"string","featuredArtists":["string"],"album":"string|null","year":2020,"genres":["Hip-Hop"],"versionTags":["Slowed","Reverb"],"uploaderOrLabel":"string|null","confidence":0.95}]}"""

    /** Builds the user message: whitelists, output schema and the text-only input JSON. */
    fun buildUserPrompt(inputs: List<DeepSeekTrackInput>): String = buildString {
        appendLine(
            "Canonical genre whitelist (use ONLY these exact names; assign 1–3 genres; " +
                "use [\"Unclassified\"] if unsure):"
        )
        appendLine(DeepSeekTaxonomy.GENRE_WHITELIST.joinToString(", "))
        appendLine("Version tag whitelist (put these in versionTags ONLY, never in genres):")
        appendLine(DeepSeekTaxonomy.VERSION_TAG_WHITELIST.joinToString(", "))
        appendLine("Return ONLY a JSON object matching this schema:")
        appendLine(OUTPUT_SCHEMA)
        appendLine("Input JSON:")
        append(batchJson(inputs))
    }

    fun batchJson(inputs: List<DeepSeekTrackInput>): String {
        val tracks = JSONArray()
        inputs.forEach { tracks.put(it.toJson()) }
        return JSONObject().put("tracks", tracks).toString()
    }
}
