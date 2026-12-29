package app.mimic.vpn.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import app.mimic.vpn.ui.model.ProtocolGlyph

internal class IconSpec(
    val data: String,
    val stroke: Boolean = true,
    val fill: Boolean = false,
    val width: Float = 1.8f,
)

internal fun buildVector(
    name: String,
    viewport: Float = 24f,
    sizeDp: Float = 24f,
    fillType: PathFillType = PathFillType.NonZero,
    specs: List<IconSpec>,
): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = sizeDp.dp,
        defaultHeight = sizeDp.dp,
        viewportWidth = viewport,
        viewportHeight = viewport,
    )
    specs.forEach { spec ->
        builder.addPath(
            pathData = addPathNodes(spec.data),
            pathFillType = fillType,
            fill = if (spec.fill) SolidColor(Color.Black) else null,
            stroke = if (spec.stroke) SolidColor(Color.Black) else null,
            strokeLineWidth = spec.width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r $r v${h - 2 * r}" +
        "a$r $r 0 0 1 ${-r} $r h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}" +
        "v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

private fun stroke(data: String, width: Float = 1.8f) = IconSpec(data = data, stroke = true, fill = false, width = width)
private fun fill(data: String) = IconSpec(data = data, stroke = false, fill = true)

object MimicIcons {
    val Back: ImageVector by lazy {
        buildVector("Back", specs = listOf(stroke("M14.5 5.5 8 12l6.5 6.5", 2f)))
    }
    val ChevR: ImageVector by lazy {
        buildVector("ChevR", specs = listOf(stroke("M9.5 5.5 16 12l-6.5 6.5", 2.2f)))
    }
    val ChevD: ImageVector by lazy {
        buildVector("ChevD", specs = listOf(stroke("M5.5 9.5 12 16l6.5-6.5", 2f)))
    }
    val Plus: ImageVector by lazy {
        buildVector("Plus", specs = listOf(stroke("M12 5v14M5 12h14", 2.2f)))
    }
    val Minus: ImageVector by lazy {
        buildVector("Minus", specs = listOf(stroke("M5 12h14", 2.2f)))
    }
    val Close: ImageVector by lazy {
        buildVector("Close", specs = listOf(stroke("M6 6l12 12M18 6 6 18", 2f)))
    }
    val Check: ImageVector by lazy {
        buildVector("Check", specs = listOf(stroke("M5 12.6 10 17.4 19 7.2", 2.6f)))
    }
    val Search: ImageVector by lazy {
        buildVector("Search", specs = listOf(stroke(circle(11f, 11f, 6.6f)), stroke("M16 16l4 4")))
    }
    val Home: ImageVector by lazy {
        buildVector(
            "Home",
            specs = listOf(
                stroke("M4 11.4 12 4.6l8 6.8v7.1a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2z"),
                stroke("M9.6 20.5v-6h4.8v6"),
            ),
        )
    }
    val Profiles: ImageVector by lazy {
        buildVector(
            "Profiles",
            specs = listOf(
                stroke(roundRect(3.5f, 5.5f, 17f, 13f, 4f)),
                stroke(circle(9f, 11f, 2f)),
                stroke("M6.6 15.6c.5-1.5 1.4-2.1 2.4-2.1s1.9.6 2.4 2.1M14 10.2h3.4M14 13.6h3.4"),
            ),
        )
    }
    val Logs: ImageVector by lazy {
        buildVector(
            "Logs",
            specs = listOf(
                stroke(roundRect(3.5f, 4.5f, 17f, 15f, 4f)),
                stroke("m7.6 9.4 3.3 2.9-3.3 2.9M12.6 15.4h3.8"),
            ),
        )
    }
    val Settings: ImageVector by lazy {
        buildVector(
            "Settings",
            specs = listOf(
                stroke("M4 7h10M18 7h2M4 17h2M10 17h10M4 12h2M10 12h10"),
                stroke(circle(16f, 7f, 2f)),
                stroke(circle(8f, 17f, 2f)),
                stroke(circle(8f, 12f, 2f)),
            ),
        )
    }
    val Refresh: ImageVector by lazy {
        buildVector(
            "Refresh",
            specs = listOf(
                stroke("M19.5 12a7.5 7.5 0 1 1-2.2-5.3"),
                stroke("M19.8 4.2v4.6h-4.6"),
            ),
        )
    }
    val Trash: ImageVector by lazy {
        buildVector(
            "Trash",
            specs = listOf(
                stroke(
                    "M4.5 7h15M9.5 7V5.6c0-.6.5-1.1 1.1-1.1h2.8c.6 0 1.1.5 1.1 1.1V7" +
                        "M6.7 7l.8 11.6c.1.9.8 1.6 1.8 1.6h5.4c1 0 1.7-.7 1.8-1.6L17.3 7" +
                        "M10 11v5.4M14 11v5.4",
                ),
            ),
        )
    }
    val Edit: ImageVector by lazy {
        buildVector(
            "Edit",
            specs = listOf(
                stroke("M4 20l.8-3.8L15.8 5.2a1.8 1.8 0 0 1 2.6 0l.4.4a1.8 1.8 0 0 1 0 2.6L7.8 19.2z"),
                stroke("M14 7l3 3"),
            ),
        )
    }
    val More: ImageVector by lazy {
        buildVector(
            "More",
            specs = listOf(
                fill(circle(6f, 12f, 1.5f)),
                fill(circle(12f, 12f, 1.5f)),
                fill(circle(18f, 12f, 1.5f)),
            ),
        )
    }
    val Download: ImageVector by lazy {
        buildVector(
            "Download",
            specs = listOf(
                stroke("M12 4v11M7.6 10.8 12 15.2l4.4-4.4M5 19.5h14", 1.9f),
            ),
        )
    }
    val Link: ImageVector by lazy {
        buildVector(
            "Link",
            specs = listOf(
                stroke("M9.5 14.5 14.5 9.5"),
                stroke("M11 6.6 12.4 5.2a4.2 4.2 0 0 1 5.9 5.9L16.9 12.5"),
                stroke("M13 17.4 11.6 18.8a4.2 4.2 0 0 1-5.9-5.9l1.4-1.4"),
            ),
        )
    }
    val Qr: ImageVector by lazy {
        buildVector(
            "Qr",
            specs = listOf(
                stroke(roundRect(4f, 4f, 6.5f, 6.5f, 1.6f)),
                stroke(roundRect(13.5f, 4f, 6.5f, 6.5f, 1.6f)),
                stroke(roundRect(4f, 13.5f, 6.5f, 6.5f, 1.6f)),
                fill(roundRect(13.6f, 13.6f, 2.9f, 2.9f, 0.7f)),
                fill(roundRect(17.3f, 17.3f, 2.9f, 2.9f, 0.7f)),
                fill(roundRect(17.3f, 13.6f, 2.9f, 2.9f, 0.7f)),
                fill(roundRect(13.6f, 17.3f, 2.9f, 2.9f, 0.7f)),
            ),
        )
    }
    val Copy: ImageVector by lazy {
        buildVector(
            "Copy",
            specs = listOf(
                stroke(roundRect(8.5f, 8.5f, 11f, 11f, 2.5f)),
                stroke("M5.5 15.5v-10A2.5 2.5 0 0 1 8 3h10"),
            ),
        )
    }
    val Eye: ImageVector by lazy {
        buildVector(
            "Eye",
            specs = listOf(
                stroke("M2.8 12C5.2 7.2 8.5 5.2 12 5.2s6.8 2 9.2 6.8c-2.4 4.8-5.7 6.8-9.2 6.8S5.2 16.8 2.8 12Z"),
                stroke(circle(12f, 12f, 2.8f)),
            ),
        )
    }
    val EyeOff: ImageVector by lazy {
        buildVector(
            "EyeOff",
            specs = listOf(
                stroke(
                    "M4 4l16 16M9.9 5.6A9.6 9.6 0 0 1 12 5.2c3.5 0 6.8 2 9.2 6.8" +
                        "a13.6 13.6 0 0 1-2.6 3.6M6.4 7.3A13.7 13.7 0 0 0 2.8 12" +
                        "c2.4 4.8 5.7 6.8 9.2 6.8 1.3 0 2.6-.3 3.8-.8",
                ),
            ),
        )
    }
    val Globe: ImageVector by lazy {
        buildVector(
            "Globe",
            specs = listOf(
                stroke(circle(12f, 12f, 8.2f)),
                stroke("M3.8 12h16.4M12 3.8c2.6 2.6 2.6 13.8 0 16.4-2.6-2.6-2.6-13.8 0-16.4Z"),
            ),
        )
    }
    val Info: ImageVector by lazy {
        buildVector(
            "Info",
            specs = listOf(
                stroke(circle(12f, 12f, 8.4f)),
                stroke("M12 11v5.4"),
                fill(circle(12f, 7.9f, 1.1f)),
            ),
        )
    }
    val Alert: ImageVector by lazy {
        buildVector(
            "Alert",
            specs = listOf(
                stroke("M12 4.2 21 19.4H3z"),
                stroke("M12 9.6v4.4"),
                fill(circle(12f, 16.6f, 1f)),
            ),
        )
    }
    val Bolt: ImageVector by lazy {
        buildVector("Bolt", specs = listOf(stroke("M13.2 3.5 5.6 13.4h5.2l-1 7.1 7.6-9.9h-5.2z")))
    }
    val Lan: ImageVector by lazy {
        buildVector(
            "Lan",
            specs = listOf(
                stroke(roundRect(3.5f, 14f, 7f, 6f, 2f)),
                stroke(roundRect(13.5f, 14f, 7f, 6f, 2f)),
                stroke("M7 14V9h10v5M12 9V4"),
            ),
        )
    }
    val Pulse: ImageVector by lazy {
        buildVector("Pulse", specs = listOf(stroke("M3 12h4l2.5-6 4 12 2.5-6H21")))
    }
    val Bell: ImageVector by lazy {
        buildVector(
            "Bell",
            specs = listOf(stroke("M6 16v-5a6 6 0 1 1 12 0v5l1.6 2H4.4zM10 20.5a2.2 2.2 0 0 0 4 0")),
        )
    }
    val Volume: ImageVector by lazy {
        buildVector(
            "Volume",
            specs = listOf(
                stroke("M4 9.5v5h3.5L12 18V6L7.5 9.5zM15.5 9a4.2 4.2 0 0 1 0 6M18 6.6a7.6 7.6 0 0 1 0 10.8"),
            ),
        )
    }
    val Contrast: ImageVector by lazy {
        buildVector(
            "Contrast",
            specs = listOf(
                stroke(circle(12f, 12f, 8.2f)),
                fill("M12 3.8a8.2 8.2 0 0 1 0 16.4z"),
            ),
        )
    }
    val ArrowDown: ImageVector by lazy {
        buildVector("ArrowDown", specs = listOf(stroke("M12 5v14M6.5 13.5 12 19l5.5-5.5", 2f)))
    }
    val Key: ImageVector by lazy {
        buildVector(
            "Key",
            specs = listOf(
                stroke(circle(8f, 15.5f, 3.6f), 2.2f),
                stroke("M10.6 12.9 19 4.5M15.6 7.9l2.5 2.5M12.9 10.6l2.2 2.2", 2.2f),
            ),
        )
    }

    val Octopus: ImageVector by lazy {
        buildVector(
            name = "Octopus",
            viewport = 120f,
            sizeDp = 84f,
            specs = listOf(
                fill("M60 18C77.5 18 89 30 89 46.5C89 57.5 82 65.5 72 68H48C38 65.5 31 57.5 31 46.5C31 30 42.5 18 60 18Z"),
                stroke("M47 69C43 75 37 79 33.5 84C30.5 88 32 93 37 92.5", 8.5f),
                stroke("M53.5 70C51.5 77 49 83 48 90", 8.5f),
                stroke("M60 70V92", 8.5f),
                stroke("M66.5 70C68.5 77 71 83 72 90", 8.5f),
                stroke("M73 69C77 75 83 79 86.5 84C89.5 88 88 93 83 92.5", 8.5f),
            ),
        )
    }
}

object MimicGlyphs {
    private val WDTT: ImageVector by lazy {
        buildVector(
            "GlyphWDTT",
            specs = listOf(
                fill(circle(12f, 12f, 2.3f)),
                stroke("M8.3 8.4a5.1 5.1 0 0 0 0 7.2M15.7 8.4a5.1 5.1 0 0 1 0 7.2M5.4 5.6a9.3 9.3 0 0 0 0 12.8M18.6 5.6a9.3 9.3 0 0 1 0 12.8", 1.8f),
            ),
        )
    }
    private val QWDTT: ImageVector by lazy {
        buildVector(
            "GlyphQWDTT",
            specs = listOf(stroke("M5 5.8 12 12l-7 6.2M12 5.8 19 12l-7 6.2", 2f)),
        )
    }
    private val CSQTT: ImageVector by lazy {
        buildVector(
            "GlyphCSQTT",
            specs = listOf(stroke("M5 9.8v4.4M8.5 6.4v11.2M12 4v16M15.5 8v8M19 10.4v3.2", 2f)),
        )
    }
    private val ROVS: ImageVector by lazy {
        buildVector(
            "GlyphRoVS",
            specs = listOf(
                stroke("M19.6 12a7.6 7.6 0 1 1-2.2-5.4", 1.9f),
                stroke("M19.9 4.2v4.7h-4.7", 1.9f),
            ),
        )
    }
    private val SOAR: ImageVector by lazy {
        buildVector(
            "GlyphSoar",
            specs = listOf(
                stroke("M20.5 3.5 3.5 10.3l6.4 2.8 2.8 6.4z"),
                stroke("M20.5 3.5 9.9 13.1"),
            ),
        )
    }
    private val JOREY: ImageVector by lazy {
        buildVector(
            "GlyphJorey",
            specs = listOf(
                stroke("M9.5 14.5 14.5 9.5"),
                stroke("M11 6.6 12.4 5.2a4.2 4.2 0 0 1 5.9 5.9L16.9 12.5"),
                stroke("M13 17.4 11.6 18.8a4.2 4.2 0 0 1-5.9-5.9l1.4-1.4"),
            ),
        )
    }
    private val MRTT: ImageVector by lazy {
        buildVector(
            "GlyphMRTT",
            specs = listOf(
                stroke(
                    "M7.4 4.8 9.5 7.1c.5.5.5 1.2.1 1.8l-.9 1.3a10.6 10.6 0 0 0 5.1 5.1" +
                        "l1.3-.9c.6-.4 1.3-.4 1.8.1l2.3 2.1c.6.6.6 1.5 0 2.1l-1.1 1.1" +
                        "c-.7.7-1.7 1-2.7.8C9.6 19.4 4.6 14.4 3.4 8.6c-.2-1 .1-2 .8-2.7" +
                        "l1.1-1.1c.6-.6 1.5-.6 2.1 0Z",
                ),
            ),
        )
    }
    private val TOTS_VB: ImageVector by lazy {
        buildVector(
            "GlyphToTSVB",
            specs = listOf(
                stroke(
                    "M4 6.5a2.7 2.7 0 0 1 2.7-2.7h10.6A2.7 2.7 0 0 1 20 6.5v6.4" +
                        "a2.7 2.7 0 0 1-2.7 2.7h-6.1L6.6 19.8v-4.2A2.7 2.7 0 0 1 4 12.9z",
                ),
                fill(circle(8.6f, 9.7f, 1.15f)),
                fill(circle(12f, 9.7f, 1.15f)),
                fill(circle(15.4f, 9.7f, 1.15f)),
            ),
        )
    }
    private val TOTS_MAX: ImageVector by lazy {
        buildVector(
            "GlyphToTSMax",
            specs = listOf(
                stroke(roundRect(4f, 4f, 6.8f, 6.8f, 2f)),
                stroke(roundRect(13.2f, 4f, 6.8f, 6.8f, 2f)),
                stroke(roundRect(4f, 13.2f, 6.8f, 6.8f, 2f)),
                fill(roundRect(13.2f, 13.2f, 6.8f, 6.8f, 2f)),
            ),
        )
    }

    fun vector(glyph: ProtocolGlyph): ImageVector = when (glyph) {
        ProtocolGlyph.WDTT -> WDTT
        ProtocolGlyph.QWDTT -> QWDTT
        ProtocolGlyph.CSQTT -> CSQTT
        ProtocolGlyph.ROVS -> ROVS
        ProtocolGlyph.SOAR -> SOAR
        ProtocolGlyph.JOREY -> JOREY
        ProtocolGlyph.MRTT -> MRTT
        ProtocolGlyph.TOTS_VB -> TOTS_VB
        ProtocolGlyph.TOTS_MAX -> TOTS_MAX
    }
}
