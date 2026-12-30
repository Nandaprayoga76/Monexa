/**
 * Ilustrasi vektor Canvas (logo gelombang, avatar demo, ilustrasi Goals dan sampul Academy).
 */
package com.cashflow.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun AppWaveLogo(
    color: Color,
    modifier: Modifier = Modifier,
    width: Dp = 40.dp,
    strokeWidthFactor: Float = 5.2f
) {
    val height = width * 0.54f
    Canvas(
        modifier = modifier
            .size(width = width, height = height)
            .clearAndSetSemantics { }
    ) {
        val sx = size.width / 56f
        val sy = size.height / 28f
        val path = Path().apply {
            moveTo(3f * sx, 23f * sy)
            cubicTo(12f * sx, 20f * sy, 18f * sx, 2f * sy, 25f * sx, 5f * sy)
            cubicTo(32f * sx, 8f * sy, 18f * sx, 21f * sy, 26f * sx, 22f * sy)
            cubicTo(34f * sx, 23f * sy, 38f * sx, 5f * sy, 46f * sx, 10f * sy)
            lineTo(53f * sx, 17f * sy)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(
                width = strokeWidthFactor * ((sx + sy) / 2f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

@Composable
fun ProfileAvatar(
    size: Dp,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(2.dp, Color.White, CircleShape)
            .clearAndSetSemantics { }
    ) {
        val sx = this.size.width / 80f
        val sy = this.size.height / 80f
        drawRect(color = Color(0xFFCEF1ED))

        val shoulders = Path().apply {
            moveTo(10f * sx, 80f * sy)
            quadraticTo(12f * sx, 56f * sy, 40f * sx, 56f * sy)
            quadraticTo(68f * sx, 56f * sy, 70f * sx, 80f * sy)
            close()
        }
        drawPath(shoulders, color = Color(0xFF0A938D))

        val neck = Path().apply {
            moveTo(33f * sx, 46f * sy)
            lineTo(47f * sx, 46f * sy)
            lineTo(47f * sx, 61f * sy)
            quadraticTo(40f * sx, 69f * sy, 33f * sx, 61f * sy)
            close()
        }
        drawPath(neck, color = Color(0xFFE9A679))

        drawOval(
            color = Color(0xFFF6BA8E),
            topLeft = Offset(22f * sx, 12f * sy),
            size = Size(36f * sx, 44f * sy)
        )

        val hair = Path().apply {
            moveTo(22f * sx, 35f * sy)
            quadraticTo(16f * sx, 8f * sy, 38f * sx, 8f * sy)
            quadraticTo(63f * sx, 5f * sy, 58f * sx, 34f * sy)
            lineTo(53f * sx, 22f * sy)
            quadraticTo(44f * sx, 26f * sy, 30f * sx, 21f * sy)
            close()
        }
        drawPath(hair, color = Color(0xFF112E3C))

        val browStyle = Stroke(width = 2f * sx, cap = StrokeCap.Round)
        val leftBrow = Path().apply {
            moveTo(29f * sx, 30f * sy)
            quadraticTo(32f * sx, 28f * sy, 35f * sx, 30f * sy)
        }
        val rightBrow = Path().apply {
            moveTo(45f * sx, 30f * sy)
            quadraticTo(48f * sx, 28f * sy, 51f * sx, 30f * sy)
        }
        drawPath(leftBrow, color = Color(0xFF183649), style = browStyle)
        drawPath(rightBrow, color = Color(0xFF183649), style = browStyle)

        drawCircle(color = Color(0xFF122D39), radius = 1.7f * sx, center = Offset(33f * sx, 35f * sy))
        drawCircle(color = Color(0xFF122D39), radius = 1.7f * sx, center = Offset(47f * sx, 35f * sy))

        val smile = Path().apply {
            moveTo(35f * sx, 44f * sy)
            quadraticTo(40f * sx, 49f * sy, 45f * sx, 44f * sy)
        }
        drawPath(smile, color = Color(0xFF9F4F42), style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round))
    }
}

@Composable
fun GoalMountainIllustration(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.clearAndSetSemantics { }) {
        val sx = size.width / 360f
        val sy = size.height / 245f

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFD4F4F5), Color(0xFFB7E6EC))
            )
        )
        drawCircle(
            color = Color(0xFFFF9E8A),
            radius = 17f * minOf(sx, sy),
            center = Offset(304f * sx, 43f * sy)
        )

        val farHill = Path().apply {
            moveTo(110f * sx, 158f * sy)
            quadraticTo(159f * sx, 110f * sy, 203f * sx, 121f * sy)
            quadraticTo(247f * sx, 132f * sy, 274f * sx, 91f * sy)
            quadraticTo(315f * sx, 60f * sy, 360f * sx, 80f * sy)
            lineTo(360f * sx, 203f * sy)
            lineTo(110f * sx, 203f * sy)
            close()
        }
        drawPath(farHill, color = Color(0xFF90D7DD))

        val mountain = Path().apply {
            moveTo(116f * sx, 167f * sy)
            quadraticTo(177f * sx, 148f * sy, 208f * sx, 107f * sy)
            lineTo(252f * sx, 57f * sy)
            quadraticTo(257f * sx, 52f * sy, 263f * sx, 57f * sy)
            lineTo(308f * sx, 97f * sy)
            quadraticTo(331f * sx, 117f * sy, 360f * sx, 125f * sy)
            lineTo(360f * sx, 182f * sy)
            lineTo(116f * sx, 182f * sy)
            close()
        }
        drawPath(
            mountain,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF78B7DC), Color(0xFF0B839E)),
                start = Offset(150f * sx, 55f * sy),
                end = Offset(310f * sx, 180f * sy)
            )
        )

        val snowCap = Path().apply {
            moveTo(218f * sx, 95f * sy)
            lineTo(252f * sx, 57f * sy)
            quadraticTo(257f * sx, 52f * sy, 263f * sx, 57f * sy)
            lineTo(299f * sx, 89f * sy)
            lineTo(277f * sx, 80f * sy)
            lineTo(278f * sx, 91f * sy)
            lineTo(262f * sx, 75f * sy)
            lineTo(256f * sx, 87f * sy)
            lineTo(253f * sx, 73f * sy)
            lineTo(237f * sx, 93f * sy)
            lineTo(239f * sx, 81f * sy)
            close()
        }
        drawPath(snowCap, color = Color.White)

        val midHill = Path().apply {
            moveTo(118f * sx, 166f * sy)
            quadraticTo(148f * sx, 148f * sy, 180f * sx, 155f * sy)
            quadraticTo(210f * sx, 162f * sy, 228f * sx, 146f * sy)
            quadraticTo(260f * sx, 130f * sy, 287f * sx, 136f * sy)
            quadraticTo(320f * sx, 130f * sy, 360f * sx, 112f * sy)
            lineTo(360f * sx, 197f * sy)
            lineTo(118f * sx, 197f * sy)
            close()
        }
        drawPath(midHill, color = Color(0xFF36B3B0))

        val frontHill = Path().apply {
            moveTo(178f * sx, 174f * sy)
            quadraticTo(206f * sx, 158f * sy, 231f * sx, 165f * sy)
            quadraticTo(266f * sx, 172f * sy, 299f * sx, 151f * sy)
            quadraticTo(330f * sx, 145f * sy, 360f * sx, 139f * sy)
            lineTo(360f * sx, 188f * sy)
            lineTo(178f * sx, 188f * sy)
            close()
        }
        drawPath(frontHill, color = Color(0xFF008F91))

        val water = Path().apply {
            moveTo(0f, 182f * sy)
            quadraticTo(126f * sx, 165f * sy, 200f * sx, 174f * sy)
            quadraticTo(280f * sx, 184f * sy, 360f * sx, 170f * sy)
            lineTo(360f * sx, 245f * sy)
            lineTo(0f, 245f * sy)
            close()
        }
        drawPath(water, color = Color(0xFFD0F2F2))

        val rippleStyle = Stroke(width = 3f * sy, cap = StrokeCap.Round)
        drawLine(Color(0xFF9EE1E4), Offset(183f * sx, 201f * sy), Offset(273f * sx, 201f * sy), rippleStyle.width, cap = StrokeCap.Round)
        drawLine(Color(0xFF9EE1E4), Offset(237f * sx, 211f * sy), Offset(313f * sx, 211f * sy), rippleStyle.width, cap = StrokeCap.Round)
        drawLine(Color(0xFF9EE1E4), Offset(275f * sx, 221f * sy), Offset(310f * sx, 221f * sy), rippleStyle.width, cap = StrokeCap.Round)

        val flightPath = Path().apply {
            moveTo(151f * sx, 86f * sy)
            quadraticTo(177f * sx, 38f * sy, 221f * sx, 37f * sy)
        }
        drawPath(
            flightPath,
            color = Color(0xFF143D54),
            style = Stroke(
                width = 1.8f * sx,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * sx, 5f * sx))
            )
        )

        withTransform({
            translate(left = 224f * sx, top = 36f * sy)
            rotate(degrees = 57f, pivot = Offset.Zero)
        }) {
            val plane = Path().apply {
                moveTo(-2f * sx, -11f * sy)
                quadraticTo(0f, -17f * sy, 2f * sx, -11f * sy)
                lineTo(2f * sx, -3f * sy)
                lineTo(15f * sx, 3f * sy)
                lineTo(15f * sx, 6f * sy)
                lineTo(2f * sx, 3f * sy)
                lineTo(2f * sx, 11f * sy)
                lineTo(6f * sx, 14f * sy)
                lineTo(-6f * sx, 14f * sy)
                lineTo(-2f * sx, 11f * sy)
                lineTo(-2f * sx, 3f * sy)
                lineTo(-15f * sx, 6f * sy)
                lineTo(-15f * sx, 3f * sy)
                lineTo(-2f * sx, -3f * sy)
                close()
            }
            drawPath(plane, color = Color(0xFF113D55))
        }

        val branch = Path().apply {
            moveTo(360f * sx, 214f * sy)
            quadraticTo(339f * sx, 194f * sy, 338f * sx, 162f * sy)
            moveTo(345f * sx, 193f * sy)
            lineTo(321f * sx, 185f * sy)
            moveTo(344f * sx, 187f * sy)
            lineTo(355f * sx, 167f * sy)
        }
        drawPath(branch, color = Color(0xFF925D61), style = Stroke(width = 3f * sx, cap = StrokeCap.Round))

        val petalScale = minOf(sx, sy)
        listOf(
            Triple(338f, 161f, 7f),
            Triple(348f, 173f, 8f),
            Triple(329f, 183f, 7f),
            Triple(319f, 184f, 6f),
            Triple(355f, 161f, 7f),
            Triple(342f, 187f, 6f)
        ).forEach { (cx, cy, r) ->
            drawCircle(Color(0xFFFFB9C7), r * petalScale, Offset(cx * sx, cy * sy))
        }
        listOf(
            Triple(331f, 155f, 5f),
            Triple(343f, 168f, 5f),
            Triple(324f, 177f, 5f),
            Triple(354f, 180f, 6f)
        ).forEach { (cx, cy, r) ->
            drawCircle(Color(0xFFFFE2E8), r * petalScale, Offset(cx * sx, cy * sy))
        }
    }
}

@Composable
fun AcademyCoverIllustration(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.clearAndSetSemantics { }) {
        val sx = size.width / 360f
        val sy = size.height / 200f

        drawRect(color = Color(0xFFC4E9FC))

        val hillBack = Path().apply {
            moveTo(0f, 126f * sy)
            quadraticTo(73f * sx, 166f * sy, 141f * sx, 116f * sy)
            quadraticTo(200f * sx, 85f * sy, 253f * sx, 93f * sy)
            quadraticTo(310f * sx, 90f * sy, 360f * sx, 49f * sy)
            lineTo(360f * sx, 200f * sy)
            lineTo(0f, 200f * sy)
            close()
        }
        drawPath(hillBack, color = Color(0xFF9ED7EE))

        val hillFront = Path().apply {
            moveTo(0f, 170f * sy)
            quadraticTo(67f * sx, 134f * sy, 142f * sx, 164f * sy)
            quadraticTo(205f * sx, 188f * sy, 261f * sx, 140f * sy)
            quadraticTo(315f * sx, 124f * sy, 360f * sx, 132f * sy)
            lineTo(360f * sx, 200f * sy)
            lineTo(0f, 200f * sy)
            close()
        }
        drawPath(hillFront, color = Color(0xFF88CCE8))

        val arcPath = Path().apply {
            moveTo(47f * sx, 113f * sy)
            quadraticTo(65f * sx, 48f * sy, 108f * sx, 58f * sy)
            quadraticTo(145f * sx, 68f * sy, 171f * sx, 52f * sy)
            quadraticTo(204f * sx, 48f * sy, 226f * sx, 63f * sy)
            quadraticTo(255f * sx, 76f * sy, 277f * sx, 86f * sy)
        }
        drawPath(
            arcPath,
            color = Color(0xFF135271),
            style = Stroke(
                width = 2f * sx,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * sx, 5f * sx))
            )
        )

        listOf(
            Triple(42f, 111f, -44f),
            Triple(122f, 47f, -25f),
            Triple(202f, 40f, 18f)
        ).forEach { (tx, ty, angle) ->
            withTransform({
                translate(left = tx * sx, top = ty * sy)
                rotate(degrees = angle, pivot = Offset.Zero)
            }) {
                drawOval(
                    color = Color(0xFF118D8C),
                    topLeft = Offset(-21f * sx, -5f * sy),
                    size = Size(42f * sx, 20f * sy)
                )
                drawOval(
                    color = Color(0xFF0B636C),
                    topLeft = Offset(-21f * sx, -5f * sy),
                    size = Size(42f * sx, 20f * sy),
                    style = Stroke(width = 2f * sx)
                )
                drawOval(
                    color = Color(0xFF64D8C0),
                    topLeft = Offset(-21f * sx, -10f * sy),
                    size = Size(42f * sx, 20f * sy)
                )
                drawOval(
                    color = Color(0xFF0B636C),
                    topLeft = Offset(-21f * sx, -10f * sy),
                    size = Size(42f * sx, 20f * sy),
                    style = Stroke(width = 2f * sx)
                )
                drawOval(
                    color = Color(0xFFD6FFF7),
                    topLeft = Offset(-15f * sx, -6f * sy),
                    size = Size(30f * sx, 12f * sy),
                    style = Stroke(width = 1.6f * sx)
                )
            }
        }

        drawRoundRect(
            color = Color(0xFF367CC4),
            topLeft = Offset(224f * sx, 90f * sy),
            size = Size(113f * sx, 80f * sy),
            cornerRadius = CornerRadius(8f * sx, 8f * sy)
        )
        val topFlap = Path().apply {
            moveTo(224f * sx, 93f * sy)
            lineTo(280f * sx, 138f * sy)
            lineTo(337f * sx, 93f * sy)
            close()
        }
        drawPath(topFlap, color = Color(0xFFF1FBFF))

        val bottomFlap = Path().apply {
            moveTo(224f * sx, 169f * sy)
            lineTo(280f * sx, 126f * sy)
            lineTo(337f * sx, 169f * sy)
            close()
        }
        drawPath(bottomFlap, color = Color(0xFF559CDA))
    }
}

@Composable
fun LagoonWelcomeIllustration(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.clearAndSetSemantics { }) {
        val sx = size.width / 360f
        val sy = size.height / 230f

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF0D4EA6),
                    Color(0xFF0B7285),
                    Color(0xFF0A7A70)
                ),
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )
        )

        drawCircle(
            color = Color(0xFFFFD8A8),
            radius = 18f * minOf(sx, sy),
            center = Offset(282f * sx, 56f * sy)
        )

        // Ombak belakang.
        val backWave = Path().apply {
            moveTo(0f, 152f * sy)
            cubicTo(78f * sx, 118f * sy, 150f * sx, 178f * sy, 232f * sx, 144f * sy)
            cubicTo(286f * sx, 122f * sy, 326f * sx, 134f * sy, 360f * sx, 146f * sy)
            lineTo(360f * sx, 230f * sy)
            lineTo(0f, 230f * sy)
            close()
        }
        drawPath(backWave, color = Color(0x55FFFFFF))

        // Perahu kertas putih di atas ombak.
        val hull = Path().apply {
            moveTo(132f * sx, 146f * sy)
            lineTo(222f * sx, 142f * sy)
            lineTo(202f * sx, 168f * sy)
            lineTo(148f * sx, 168f * sy)
            close()
        }
        drawPath(hull, color = Color(0xFFF3FBFC))

        val sailLeft = Path().apply {
            moveTo(176f * sx, 84f * sy)
            lineTo(142f * sx, 142f * sy)
            lineTo(176f * sx, 142f * sy)
            close()
        }
        drawPath(sailLeft, color = Color.White)

        val sailRight = Path().apply {
            moveTo(176f * sx, 94f * sy)
            lineTo(212f * sx, 140f * sy)
            lineTo(176f * sx, 142f * sy)
            close()
        }
        drawPath(sailRight, color = Color(0xFFDCEEF2))

        // Ombak depan.
        val frontWave = Path().apply {
            moveTo(0f, 176f * sy)
            cubicTo(86f * sx, 152f * sy, 164f * sx, 196f * sy, 250f * sx, 168f * sy)
            cubicTo(298f * sx, 154f * sy, 332f * sx, 166f * sy, 360f * sx, 174f * sy)
            lineTo(360f * sx, 230f * sy)
            lineTo(0f, 230f * sy)
            close()
        }
        drawPath(frontWave, color = Color(0xFF9DE0DF))

        val crest = Path().apply {
            moveTo(0f, 198f * sy)
            cubicTo(100f * sx, 180f * sy, 200f * sx, 212f * sy, 360f * sx, 190f * sy)
            lineTo(360f * sx, 230f * sy)
            lineTo(0f, 230f * sy)
            close()
        }
        drawPath(crest, color = Color(0xFFF5FAFC))
    }
}
