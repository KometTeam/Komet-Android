package pw.komet.app.frontend.auth

import pw.komet.app.frontend.widgets.Haptics
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import pw.komet.app.R
import pw.komet.app.ui.theme.UnboundedFontFamily

private val EaseOutBack = CubicBezierEasing(0.175f, 0.885f, 0.32f, 1.275f)
private val EaseOutCubic = CubicBezierEasing(0.215f, 0.61f, 0.355f, 1f)
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val EaseInCubic = CubicBezierEasing(0.55f, 0.055f, 0.675f, 0.19f)

private val GreetingResources = intArrayOf(
    R.string.login_success_greeting_power,
    R.string.login_success_greeting_hands,
    R.string.login_success_greeting_funny,
)

private fun interval(t: Float, start: Float, end: Float, easing: Easing): Float =
    easing.transform(((t - start) / (end - start)).coerceIn(0f, 1f))

private fun DrawScope.drawShape(
    path: Path,
    color: androidx.compose.ui.graphics.Color,
    center: Offset,
    radius: Float,
    rotationDegrees: Float,
) {
    withTransform({
        translate(center.x, center.y)
        rotate(rotationDegrees, pivot = Offset.Zero)
        scale(radius, radius, pivot = Offset.Zero)
    }) {
        drawPath(path, color)
    }
}

@Composable
fun LoginSuccessScreen(onFinished: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val view = LocalView.current
    val greeting = stringResource(remember { GreetingResources.random() })
    val t = remember { Animatable(0f) }

    val cookieMorph = remember {
        Morph(
            RoundedPolygon.circle(numVertices = 12, radius = 1f),
            RoundedPolygon.star(
                numVerticesPerRadius = 12,
                radius = 1f,
                innerRadius = 0.9f,
                rounding = CornerRounding(0.2f),
            ),
        )
    }
    val cookieAndroidPath = remember { android.graphics.Path() }
    val cookiePath = remember { cookieAndroidPath.asComposePath() }
    val sparklePath = remember {
        RoundedPolygon.star(
            numVerticesPerRadius = 4,
            radius = 1f,
            innerRadius = 0.4f,
            rounding = CornerRounding(0.25f),
        ).toPath().asComposePath()
    }
    val flowerPath = remember {
        RoundedPolygon.star(
            numVerticesPerRadius = 8,
            radius = 1f,
            innerRadius = 0.75f,
            rounding = CornerRounding(0.6f),
        ).toPath().asComposePath()
    }
    val bloomPath = remember {
        RoundedPolygon.star(
            numVerticesPerRadius = 6,
            radius = 1f,
            innerRadius = 0.65f,
            rounding = CornerRounding(0.8f),
        ).toPath().asComposePath()
    }

    LaunchedEffect(Unit) {
        Haptics.perform(view, HapticFeedbackConstants.CONFIRM)
        t.animateTo(1f, tween(1900, easing = LinearEasing))
        onFinished()
    }

    val progress = t.value
    val cookieScale = interval(progress, 0f, 0.22f, EaseOutBack)
    val cookieSpin = interval(progress, 0f, 0.85f, EaseOutCubic)
    val cookieMorphT = interval(progress, 0.1f, 0.42f, EaseOutCubic)
    val ringSweep = interval(progress, 0.08f, 0.45f, EaseOutCubic)
    val checkProgress = interval(progress, 0.22f, 0.48f, EaseOutCubic)
    val haloOpacity = interval(progress, 0.12f, 0.65f, EaseOut)
    val haloScale = interval(progress, 0.12f, 0.85f, EaseOutCubic)
    val particles = interval(progress, 0.32f, 0.78f, EaseOutCubic)
    val bgShapes = interval(progress, 0.05f, 0.5f, EaseOutCubic)
    val titleOpacity = interval(progress, 0.42f, 0.62f, EaseOut)
    val titleOffset = interval(progress, 0.42f, 0.7f, EaseOutCubic)
    val subtitleOpacity = interval(progress, 0.5f, 0.72f, EaseOut)
    val subtitleOffset = interval(progress, 0.5f, 0.78f, EaseOutCubic)
    val fadeOut = interval(progress, 0.88f, 1f, EaseInCubic)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.surface)
            .graphicsLayer { alpha = 1f - fadeOut },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        cs.primaryContainer.copy(alpha = 0.35f * haloOpacity),
                        cs.surface.copy(alpha = 0f),
                    ),
                    center = Offset(size.width / 2, size.height / 2),
                    radius = size.minDimension * 0.9f,
                ),
            )
            if (bgShapes > 0f) {
                drawShape(
                    path = bloomPath,
                    color = cs.tertiaryContainer.copy(alpha = 0.4f * bgShapes),
                    center = Offset(size.width * 0.08f, size.height * 0.16f),
                    radius = size.width * 0.3f * (0.7f + 0.3f * bgShapes),
                    rotationDegrees = -20f + 32f * bgShapes,
                )
                drawShape(
                    path = flowerPath,
                    color = cs.secondaryContainer.copy(alpha = 0.45f * bgShapes),
                    center = Offset(size.width * 0.94f, size.height * 0.78f),
                    radius = size.width * 0.36f * (0.7f + 0.3f * bgShapes),
                    rotationDegrees = 14f - 26f * bgShapes,
                )
                drawShape(
                    path = sparklePath,
                    color = cs.tertiary.copy(alpha = 0.5f * bgShapes * (1f - fadeOut)),
                    center = Offset(size.width * 0.82f, size.height * 0.24f),
                    radius = size.width * 0.045f * bgShapes,
                    rotationDegrees = 45f * bgShapes,
                )
                drawShape(
                    path = sparklePath,
                    color = cs.primary.copy(alpha = 0.35f * bgShapes * (1f - fadeOut)),
                    center = Offset(size.width * 0.14f, size.height * 0.72f),
                    radius = size.width * 0.035f * bgShapes,
                    rotationDegrees = -30f * bgShapes,
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(220.dp)) {
                    val center = Offset(size.width / 2, size.height / 2)

                    val hScale = 0.8f + haloScale * 0.6f
                    val hOpacity = (1f - haloScale) * 0.6f * haloOpacity
                    if (hOpacity > 0f) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    cs.primary.copy(alpha = hOpacity * 0.4f),
                                    cs.primary.copy(alpha = 0f),
                                ),
                                center = center,
                                radius = size.width / 2 * hScale,
                            ),
                            radius = size.width / 2 * hScale,
                            center = center,
                        )
                    }

                    if (particles > 0f && particles < 1f) {
                        val startRadius = 60.dp.toPx()
                        val endRadius = 104.dp.toPx()
                        val radius = startRadius + (endRadius - startRadius) * particles
                        val fade = 1f - particles
                        repeat(10) { i ->
                            val angle = (i / 10f) * 2f * PI.toFloat() + PI.toFloat() / 2f
                            drawShape(
                                path = sparklePath,
                                color = (if (i % 3 == 0) cs.tertiary else cs.primary)
                                    .copy(alpha = fade * 0.9f),
                                center = center + Offset(cos(angle), sin(angle)) * radius,
                                radius = (7f * fade + 2f).dp.toPx(),
                                rotationDegrees = angle * 180f / PI.toFloat() + particles * 120f,
                            )
                        }
                    }

                    if (ringSweep > 0f) {
                        val ringSize = 150.dp.toPx()
                        val inset = 4.dp.toPx()
                        drawArc(
                            color = cs.primary.copy(alpha = 0.55f),
                            startAngle = -90f,
                            sweepAngle = 360f * ringSweep,
                            useCenter = false,
                            topLeft = center - Offset(ringSize / 2 - inset, ringSize / 2 - inset),
                            size = Size(ringSize - inset * 2, ringSize - inset * 2),
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }

                    val cScale = cookieScale.coerceIn(0f, 1.15f)
                    if (cScale > 0f) {
                        val cookieR = 62.dp.toPx() * cScale
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    cs.primary.copy(alpha = 0.4f),
                                    cs.primary.copy(alpha = 0f),
                                ),
                                center = center,
                                radius = cookieR + 24.dp.toPx(),
                            ),
                            radius = cookieR + 24.dp.toPx(),
                            center = center,
                        )
                        cookieMorph.toPath(cookieMorphT, cookieAndroidPath)
                        drawShape(
                            path = cookiePath,
                            color = cs.primary,
                            center = center,
                            radius = cookieR,
                            rotationDegrees = 15f + 45f * cookieSpin,
                        )

                        if (checkProgress > 0f) {
                            val w = 112.dp.toPx() * cScale
                            val topLeft = center - Offset(w / 2, w / 2)
                            val p1 = topLeft + Offset(w * 0.30f, w * 0.52f)
                            val p2 = topLeft + Offset(w * 0.45f, w * 0.67f)
                            val p3 = topLeft + Offset(w * 0.72f, w * 0.38f)
                            val firstLen = (p2 - p1).getDistance()
                            val secondLen = (p3 - p2).getDistance()
                            val drawn = (firstLen + secondLen) * checkProgress
                            val path = Path().apply {
                                moveTo(p1.x, p1.y)
                                if (drawn <= firstLen) {
                                    val k = drawn / firstLen
                                    lineTo(p1.x + (p2.x - p1.x) * k, p1.y + (p2.y - p1.y) * k)
                                } else {
                                    lineTo(p2.x, p2.y)
                                    val k = ((drawn - firstLen) / secondLen).coerceIn(0f, 1f)
                                    lineTo(p2.x + (p3.x - p2.x) * k, p2.y + (p3.y - p2.y) * k)
                                }
                            }
                            drawPath(
                                path = path,
                                color = cs.onPrimary,
                                style = Stroke(
                                    width = 8.dp.toPx() * cScale,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.spoof_dialog_relogin_title),
                color = cs.onSurface,
                fontSize = 26.sp,
                fontWeight = FontWeight.W700,
                letterSpacing = (-0.3).sp,
                fontFamily = UnboundedFontFamily,
                modifier = Modifier.graphicsLayer {
                    alpha = titleOpacity
                    translationY = 18.dp.toPx() * (1f - titleOffset)
                },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = greeting,
                color = cs.onSurfaceVariant,
                fontSize = 15.sp,
                fontWeight = FontWeight.W500,
                lineHeight = 19.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 40.dp)
                    .graphicsLayer {
                        alpha = subtitleOpacity
                        translationY = 14.dp.toPx() * (1f - subtitleOffset)
                    },
            )
        }
    }
}
