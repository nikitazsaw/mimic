package app.mimic.vpn.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color

private const val QR_N = 25
private const val QR_CELL = 7f
private const val QR_PAD = 1

private fun qrMatrix(): List<Pair<Int, Int>> {
    val m = Array(QR_N) { IntArray(QR_N) }
    fun finder(x: Int, y: Int) {
        for (i in 0 until 7) {
            for (j in 0 until 7) {
                if (i == 0 || i == 6 || j == 0 || j == 6 || (i in 2..4 && j in 2..4)) {
                    m[y + i][x + j] = 1
                }
            }
        }
    }
    finder(0, 0)
    finder(QR_N - 7, 0)
    finder(0, QR_N - 7)
    var seed = 20261229L
    fun rnd(): Double {
        seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
        return seed.toDouble() / 0x7fffffffL.toDouble()
    }
    for (y in 0 until QR_N) {
        for (x in 0 until QR_N) {
            val inFinder = (x < 8 && y < 8) || (x > QR_N - 9 && y < 8) || (x < 8 && y > QR_N - 9)
            if (!inFinder && rnd() > 0.52) m[y][x] = 1
        }
    }
    val out = ArrayList<Pair<Int, Int>>()
    for (y in 0 until QR_N) {
        for (x in 0 until QR_N) {
            if (m[y][x] == 1) out.add(x to y)
        }
    }
    return out
}

@Composable
fun QrArt(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val modules = remember { qrMatrix() }
    Canvas(modifier) {
        val total = (QR_N + QR_PAD * 2) * QR_CELL
        val scale = size.minDimension / total
        val cell = QR_CELL * scale
        val gap = 1f * scale
        val radius = CornerRadius(1.8f * scale, 1.8f * scale)
        modules.forEach { (x, y) ->
            drawRoundRect(
                color = color,
                topLeft = Offset((x + QR_PAD) * cell, (y + QR_PAD) * cell),
                size = Size(cell - gap, cell - gap),
                cornerRadius = radius,
            )
        }
    }
}
