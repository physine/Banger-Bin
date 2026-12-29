package org.schabi.newpipe.music.ui.components

import androidx.compose.ui.graphics.Color

/** Colour pairs for the generic, brand-less tiles used on the Home and Search pages. */
object TileStyle {

    private val playlistPalette = listOf(
        listOf(Color(0xFF5B2B82), Color(0xFFB65BFF)),
        listOf(Color(0xFF1F5D50), Color(0xFF3DDC97)),
        listOf(Color(0xFF8A3B12), Color(0xFFFF884B)),
        listOf(Color(0xFF80445A), Color(0xFFFF6FA5)),
        listOf(Color(0xFF3D3F87), Color(0xFF7B86FF)),
        listOf(Color(0xFF7A5A1C), Color(0xFFFFC857)),
        listOf(Color(0xFF184A6E), Color(0xFF4DA3FF)),
        listOf(Color(0xFF6E2B2B), Color(0xFFFF6B6B))
    )

    private val servicePalette = listOf(
        listOf(Color(0xFF9F1C1C), Color(0xFFE53935)),
        listOf(Color(0xFFB45309), Color(0xFFFF8800)),
        listOf(Color(0xFF9D245B), Color(0xFFFB7299)),
        listOf(Color(0xFF0B5F72), Color(0xFF17B5C9)),
        listOf(Color(0xFF4C1D95), Color(0xFF9B6CFF)),
        listOf(Color(0xFF0E5A70), Color(0xFF1DA0C3)),
        listOf(Color(0xFF7D2043), Color(0xFFE94E77))
    )

    fun playlistColors(seed: Long): List<Color> =
        playlistPalette[(seed.mod(playlistPalette.size.toLong())).toInt()]

    fun serviceColors(index: Int, shortName: String): List<Color> {
        val lower = shortName.lowercase()
        return when {
            "youtube" in lower -> servicePalette[0]
            "soundcloud" in lower -> servicePalette[1]
            "bilibili" in lower -> servicePalette[2]
            "ccc" in lower -> servicePalette[3]
            "peertube" in lower -> servicePalette[4]
            "bandcamp" in lower -> servicePalette[5]
            "nico" in lower -> servicePalette[6]
            else -> playlistPalette[index.mod(playlistPalette.size)]
        }
    }
}
