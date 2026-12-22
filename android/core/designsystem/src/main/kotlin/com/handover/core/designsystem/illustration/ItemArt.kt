package com.handover.core.designsystem.illustration

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One shape of an illustration on the 100 × 100 grid. */
internal class ArtShape(val path: String, val color: Long, val strokeWidth: Float)

private fun fill(path: String, color: Long) = ArtShape(path, color, 0f)
private fun line(path: String, color: Long, width: Float) = ArtShape(path, color, width)

/**
 * Drawings of the things people hand over, shown until an asset has its own photo. Each has a
 * [ground], the tile colour behind it; both look the same in the light and dark themes. They are
 * decorative: the asset's name next to them carries the meaning.
 */
enum class ItemArt(val ground: Color, internal val shapes: List<ArtShape>) {
    Laptop(
        Color(0xFFCFE0FF),
        listOf(
            fill("M25 22h50a5 5 0 0 1 5 5v32a5 5 0 0 1 -5 5h-50a5 5 0 0 1 -5 -5v-32a5 5 0 0 1 5 -5z", 0xFF1B2A52),
            fill("M26 26h48a2 2 0 0 1 2 2v30a2 2 0 0 1 -2 2h-48a2 2 0 0 1 -2 -2v-30a2 2 0 0 1 2 -2z", 0xFF5B8CFF),
            fill("M24 60 52 26H28q-4 0-4 4z", 0xFF8FB2FF),
            fill("M12 66h76l-5 9H17z", 0xFF33456F),
            fill("M12 66h76l-1 3H13z", 0xFFC7D3EE),
            fill("M43.5 66h13a1.5 1.5 0 0 1 1.5 1.5v0a1.5 1.5 0 0 1 -1.5 1.5h-13a1.5 1.5 0 0 1 -1.5 -1.5v-0a1.5 1.5 0 0 1 1.5 -1.5z", 0xFF33456F),
        ),
    ),
    Tool(
        Color(0xFFFFD9C7),
        listOf(
            fill("M16 28h44q8 0 8 9t-8 9H16q-5 0-5-9t5-9z", 0xFFFF6B3D),
            fill("M14 30h48q4 1 5 4H11q1-3 3-4z", 0xFFFF9A78),
            fill("M68 32h8v10h-8z", 0xFF33456F),
            fill("M76 35h16l3 2-3 2H76z", 0xFF8A96B3),
            fill("M26 46h18l-5 26H24z", 0xFFCF4A20),
            fill("M44 46h6q0 9-8 10z", 0xFF1B2A52),
            fill("M19 70h27v12H19z", 0xFF1B2A52),
            fill("M19 70h27v3H19z", 0xFF4B5D8A),
            line("M22 34h14M22 39h14", 0xFFCF4A20, 2.5f),
        ),
    ),
    Key(
        Color(0xFFFFE9B0),
        listOf(
            fill("M15 38a19 19 0 1 0 38 0a19 19 0 1 0 -38 0z", 0xFFE2A100),
            line("M20 26a19 19 0 0 1 28 0", 0xFFFFD35C, 4f),
            fill("M24 34a6 6 0 1 0 12 0a6 6 0 1 0 -12 0z", 0xFFFFE9B0),
            fill("M45 47l33 32 8-1 1-9-5-1-1-6-6-1-1-6-20-19z", 0xFFE2A100),
            line("M47 45l34 33", 0xFFB27D00, 3f),
        ),
    ),
    Camera(
        Color(0xFFCDEEE3),
        listOf(
            fill("M36 24h22l5 9H31z", 0xFF33456F),
            fill("M20 32h60a8 8 0 0 1 8 8v28a8 8 0 0 1 -8 8h-60a8 8 0 0 1 -8 -8v-28a8 8 0 0 1 8 -8z", 0xFF1B2A52),
            fill("M12 42v-2q0-8 8-8h60q8 0 8 8v2z", 0xFF4B5D8A),
            fill("M32 55a18 18 0 1 0 36 0a18 18 0 1 0 -36 0z", 0xFFE9EEFB),
            fill("M36 55a14 14 0 1 0 28 0a14 14 0 1 0 -28 0z", 0xFF33456F),
            fill("M41 55a9 9 0 1 0 18 0a9 9 0 1 0 -18 0z", 0xFF1FA37A),
            line("M43 52a9 9 0 0 1 9-6", 0xFFB7F0DC, 3f),
            fill("M74 37h5a2 2 0 0 1 2 2v1a2 2 0 0 1 -2 2h-5a2 2 0 0 1 -2 -2v-1a2 2 0 0 1 2 -2z", 0xFFFF6B3D),
        ),
    ),
    Tablet(
        Color(0xFFE4DCFF),
        listOf(
            fill("M34 12h32a8 8 0 0 1 8 8v60a8 8 0 0 1 -8 8h-32a8 8 0 0 1 -8 -8v-60a8 8 0 0 1 8 -8z", 0xFF1B2A52),
            fill("M33 18h34a2 2 0 0 1 2 2v56a2 2 0 0 1 -2 2h-34a2 2 0 0 1 -2 -2v-56a2 2 0 0 1 2 -2z", 0xFF7D6BFF),
            fill("M31 78 69 26V18H31z", 0xFFA498FF),
            fill("M48 83a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z", 0xFF8A96B3),
        ),
    ),
    Phone(
        Color(0xFFCFE0FF),
        listOf(
            fill("M39 10h22a9 9 0 0 1 9 9v62a9 9 0 0 1 -9 9h-22a9 9 0 0 1 -9 -9v-62a9 9 0 0 1 9 -9z", 0xFF1B2A52),
            fill("M38 16h24a4 4 0 0 1 4 4v58a4 4 0 0 1 -4 4h-24a4 4 0 0 1 -4 -4v-58a4 4 0 0 1 4 -4z", 0xFF5B8CFF),
            fill("M34 82 66 30V20q0-4-4-4H38q-4 0-4 4z", 0xFF8FB2FF),
            fill("M45.5 18h9a1.5 1.5 0 0 1 1.5 1.5v0a1.5 1.5 0 0 1 -1.5 1.5h-9a1.5 1.5 0 0 1 -1.5 -1.5v-0a1.5 1.5 0 0 1 1.5 -1.5z", 0xFF1B2A52),
        ),
    ),
    Monitor(
        Color(0xFFE4DCFF),
        listOf(
            fill("M18 18h64a6 6 0 0 1 6 6v38a6 6 0 0 1 -6 6h-64a6 6 0 0 1 -6 -6v-38a6 6 0 0 1 6 -6z", 0xFF1B2A52),
            fill("M19 23h62a2 2 0 0 1 2 2v34a2 2 0 0 1 -2 2h-62a2 2 0 0 1 -2 -2v-34a2 2 0 0 1 2 -2z", 0xFF7D6BFF),
            fill("M17 61 60 23H19q-2 0-2 2z", 0xFFA498FF),
            fill("M42 68h16l3 12H39z", 0xFF4B5D8A),
            fill("M32.5 79h35a2.5 2.5 0 0 1 2.5 2.5v0a2.5 2.5 0 0 1 -2.5 2.5h-35a2.5 2.5 0 0 1 -2.5 -2.5v-0a2.5 2.5 0 0 1 2.5 -2.5z", 0xFF33456F),
        ),
    ),
    Vehicle(
        Color(0xFFFFD9C7),
        listOf(
            fill("M10 34q0-6 6-6h40v40H10z", 0xFFFF6B3D),
            fill("M58 38h16q4 0 6 4l8 12q2 3 2 6v8H58z", 0xFFCF4A20),
            fill("M63 43h10q2 0 3 2l6 10H63z", 0xFFCFE0FF),
            fill("M10 60h80v8H10z", 0xFF33456F),
            fill("M18 70a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", 0xFF1B2A52),
            fill("M24 70a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", 0xFFC7D3EE),
            fill("M62 70a10 10 0 1 0 20 0a10 10 0 1 0 -20 0z", 0xFF1B2A52),
            fill("M68 70a4 4 0 1 0 8 0a4 4 0 1 0 -8 0z", 0xFFC7D3EE),
        ),
    ),
    Headset(
        Color(0xFFCDEEE3),
        listOf(
            fill("M20 56V48a30 30 0 0 1 60 0v8h-8V48a22 22 0 0 0-44 0v8z", 0xFF33456F),
            fill("M24 50h2a8 8 0 0 1 8 8v12a8 8 0 0 1 -8 8h-2a8 8 0 0 1 -8 -8v-12a8 8 0 0 1 8 -8z", 0xFF1B2A52),
            fill("M74 50h2a8 8 0 0 1 8 8v12a8 8 0 0 1 -8 8h-2a8 8 0 0 1 -8 -8v-12a8 8 0 0 1 8 -8z", 0xFF1B2A52),
            fill("M32 54h0a4 4 0 0 1 4 4v12a4 4 0 0 1 -4 4h-0a4 4 0 0 1 -4 -4v-12a4 4 0 0 1 4 -4z", 0xFF1FA37A),
            fill("M68 54h0a4 4 0 0 1 4 4v12a4 4 0 0 1 -4 4h-0a4 4 0 0 1 -4 -4v-12a4 4 0 0 1 4 -4z", 0xFF1FA37A),
        ),
    ),
    Box(
        Color(0xFFFFE9B0),
        listOf(
            fill("M14 34 50 18l36 16v36L50 86 14 70z", 0xFFE2A100),
            fill("M14 34l36 16v36L14 70z", 0xFFC98A00),
            fill("M14 34 50 18l36 16-36 16z", 0xFFFFD35C),
            fill("M30 27l36 16v12l-8 3.500V46.500L22 30.500z", 0xFFFFF3D1),
        ),
    );

    /** Built once per kind, on first use. */
    val vector: ImageVector by lazy {
        ImageVector.Builder("ItemArt$name", 100.dp, 100.dp, 100f, 100f).apply {
            shapes.forEach { shape ->
                val color = SolidColor(Color(shape.color))
                if (shape.strokeWidth > 0f) {
                    addPath(addPathNodes(shape.path), stroke = color, strokeLineWidth = shape.strokeWidth, strokeLineCap = StrokeCap.Round)
                } else {
                    addPath(addPathNodes(shape.path), fill = color)
                }
            }
        }.build()
    }

    companion object {
        /**
         * The drawing for an asset, from the words in its [category] and, when that says nothing,
         * its [name]. Whole words only, so "keyboard" is not a key. Anything unknown is a [Box].
         */
        fun forAsset(category: String?, name: String? = null): ItemArt = match(category) ?: match(name) ?: Box

        private fun match(text: String?): ItemArt? {
            if (text.isNullOrBlank()) return null
            val words = text.lowercase().split(NonWord).filter { it.isNotEmpty() }
            return words.firstNotNullOfOrNull { word -> Words[word] ?: Words[word.removeSuffix("s")] }
        }

        private val NonWord = Regex("[^\\p{L}\\p{N}]+")

        private val Words: Map<String, ItemArt> = buildMap {
            fun put(art: ItemArt, words: String) = words.split(' ').forEach { put(it, art) }
            put(Laptop, "laptop macbook notebook thinkpad chromebook computer pc ultrabook latitude elitebook")
            put(Tool, "drill tool saw grinder hammer hilti bosch makita dewalt screwdriver wrench sander welder ladder machinery equipment")
            put(Key, "key keys keycard fob badge access card lock padlock")
            put(Camera, "camera lens gopro dslr camcorder webcam photo tripod")
            put(Tablet, "tablet ipad kindle ereader pos")
            put(Phone, "phone iphone smartphone mobile galaxy pixel handset radio walkie sim")
            put(Monitor, "monitor screen display tv television projector desktop imac")
            put(Vehicle, "vehicle car van truck forklift trailer scooter bike bicycle motorbike")
            put(Headset, "headset headphone headphones earbuds speaker audio microphone mic")
        }
    }
}
