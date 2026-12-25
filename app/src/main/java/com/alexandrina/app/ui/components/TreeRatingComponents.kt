package com.alexandrina.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alexandrina.app.ui.theme.FontRegistry
import com.alexandrina.app.ui.theme.LocalAlexandrinaPalette

object TreeRatingMeta {
    fun stageLabel(rating: Int): String = when (rating.coerceIn(0, 5)) {
        1 -> "Rama seca · 1/5"
        2 -> "Primer brote · 2/5"
        3 -> "Arbusto joven · 3/5"
        4 -> "Árbol vigoroso · 4/5"
        5 -> "Árbol frondoso · 5/5"
        else -> "Sin calificar"
    }

    fun shortCaption(rating: Int): String = when (rating.coerceIn(0, 5)) {
        1 -> "No floreció para mí"
        2 -> "Tiene algunos brotes"
        3 -> "Buena lectura, crece"
        4 -> "Muy recomendable"
        5 -> "Obra inolvidable"
        else -> "Toca de 1 a 5 ramas para valorar este libro"
    }
}

/**
 * Custom editorial Canvas illustration of the 5-stage evolutionary rating tree:
 * - 0: Subtle seed & soil line
 * - 1: Dry sapling with 1 bare branch
 * - 2: Trunk with 2 branches & small buds
 * - 3: Balanced trunk with 3 branches & young leaves
 * - 4: Sturdy trunk with 4 branches & rich foliage
 * - 5: Majestic rooted tree with 5 full branches & lush layered canopy
 */
@Composable
fun TreeStageGraphic(
    stage: Int,
    modifier: Modifier = Modifier,
    tintOverride: Color? = null
) {
    val palette = LocalAlexandrinaPalette.current
    val s = stage.coerceIn(0, 5)
    val trunkColor = tintOverride ?: when (s) {
        0 -> palette.outline
        1 -> Color(0xFF7B6251)
        2 -> Color(0xFF6B5342)
        else -> Color(0xFF543C2E)
    }
    val leafColor by animateColorAsState(
        targetValue = tintOverride ?: when (s) {
            0, 1 -> Color.Transparent
            2 -> Color(0xFF8FA36B)
            3 -> Color(0xFF5E8C61)
            4 -> Color(0xFF3F7A52)
            else -> Color(0xFF2B6B46)
        },
        label = "leafColor"
    )
    val highlightLeafColor = tintOverride?.copy(alpha = 0.72f) ?: when (s) {
        5 -> Color(0xFF4D9464)
        4 -> Color(0xFF5E9A6E)
        else -> leafColor.copy(alpha = 0.85f)
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val groundY = h * 0.88f
        val cx = w * 0.5f

        // Ground baseline
        drawLine(
            color = trunkColor.copy(alpha = if (s == 0) 0.55f else 0.75f),
            start = Offset(w * 0.22f, groundY),
            end = Offset(w * 0.78f, groundY),
            strokeWidth = (w * 0.045f).coerceAtLeast(1.5f),
            cap = StrokeCap.Round
        )

        if (s == 0) {
            // Simple resting seed
            drawCircle(
                color = trunkColor.copy(alpha = 0.65f),
                radius = w * 0.085f,
                center = Offset(cx, groundY - w * 0.09f),
                style = Stroke(width = (w * 0.04f).coerceAtLeast(1.3f))
            )
            return@Canvas
        }

        val trunkStroke = (w * (0.055f + s * 0.011f)).coerceAtLeast(2f)
        val branchStroke = (trunkStroke * 0.68f).coerceAtLeast(1.5f)

        // Small root flares for mature trees
        if (s >= 4) {
            drawLine(
                color = trunkColor,
                start = Offset(cx, groundY - h * 0.06f),
                end = Offset(cx - w * 0.14f, groundY),
                strokeWidth = branchStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = trunkColor,
                start = Offset(cx, groundY - h * 0.06f),
                end = Offset(cx + w * 0.14f, groundY),
                strokeWidth = branchStroke,
                cap = StrokeCap.Round
            )
        }

        // Main trunk (slightly bent when dry, upright and sturdy when lush)
        val trunkPath = Path().apply {
            moveTo(cx, groundY)
            when (s) {
                1 -> {
                    quadraticTo(cx - w * 0.06f, h * 0.64f, cx + w * 0.04f, h * 0.42f)
                }
                2 -> {
                    quadraticTo(cx - w * 0.04f, h * 0.62f, cx, h * 0.36f)
                }
                else -> {
                    quadraticTo(cx - w * 0.015f, h * 0.60f, cx, h * (0.34f - (s - 3) * 0.03f))
                }
            }
        }
        drawPath(
            path = trunkPath,
            color = trunkColor,
            style = Stroke(width = trunkStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Branches count strictly matches stage 1..5
        if (s >= 1) {
            // Branch 1 (right lower/mid — bare and dry at stage 1)
            val b1Start = if (s == 1) Offset(cx - w * 0.01f, h * 0.56f) else Offset(cx, h * 0.60f)
            val b1End = if (s == 1) Offset(cx + w * 0.24f, h * 0.43f) else Offset(cx + w * 0.25f, h * 0.44f)
            drawLine(trunkColor, b1Start, b1End, strokeWidth = branchStroke, cap = StrokeCap.Round)
            if (s >= 2) {
                drawCircle(leafColor, radius = w * (if (s == 2) 0.075f else 0.115f), center = b1End)
            }
        }
        if (s >= 2) {
            // Branch 2 (left lower/mid)
            val b2Start = Offset(cx, h * 0.54f)
            val b2End = Offset(cx - w * 0.24f, h * 0.39f)
            drawLine(trunkColor, b2Start, b2End, strokeWidth = branchStroke, cap = StrokeCap.Round)
            drawCircle(leafColor, radius = w * (if (s == 2) 0.068f else 0.118f), center = b2End)
        }
        if (s >= 3) {
            // Branch 3 (top crown center-up)
            val b3Start = Offset(cx, h * 0.37f)
            val b3End = Offset(cx + w * 0.02f, h * 0.21f)
            drawLine(trunkColor, b3Start, b3End, strokeWidth = branchStroke, cap = StrokeCap.Round)
            drawCircle(leafColor, radius = w * (if (s == 3) 0.13f else 0.155f), center = b3End)
        }
        if (s >= 4) {
            // Branch 4 (upper left crown)
            val b4Start = Offset(cx, h * 0.40f)
            val b4End = Offset(cx - w * 0.20f, h * 0.25f)
            drawLine(trunkColor, b4Start, b4End, strokeWidth = branchStroke, cap = StrokeCap.Round)
            drawCircle(highlightLeafColor, radius = w * 0.135f, center = b4End)
        }
        if (s >= 5) {
            // Branch 5 (upper right crown + full layered lush canopy)
            val b5Start = Offset(cx, h * 0.40f)
            val b5End = Offset(cx + w * 0.22f, h * 0.26f)
            drawLine(trunkColor, b5Start, b5End, strokeWidth = branchStroke, cap = StrokeCap.Round)
            drawCircle(highlightLeafColor, radius = w * 0.14f, center = b5End)
            // Inner lush canopy crown uniting all 5 branches
            drawCircle(leafColor.copy(alpha = 0.92f), radius = w * 0.17f, center = Offset(cx, h * 0.26f))
            drawCircle(highlightLeafColor.copy(alpha = 0.78f), radius = w * 0.11f, center = Offset(cx - w * 0.08f, h * 0.20f))
            drawCircle(Color(0xFFD97706).copy(alpha = if (tintOverride != null) 0f else 0.85f), radius = w * 0.026f, center = Offset(cx + w * 0.14f, h * 0.30f))
            drawCircle(Color(0xFF9F1239).copy(alpha = if (tintOverride != null) 0f else 0.82f), radius = w * 0.024f, center = Offset(cx - w * 0.15f, h * 0.32f))
        }
    }
}

@Composable
fun TreeRatingCard(
    rating: Int,
    onRate: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalAlexandrinaPalette.current
    val r = rating.coerceIn(0, 5)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, palette.outline.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.accentContainer.copy(alpha = 0.45f))
                ) {
                    TreeStageGraphic(stage = r, modifier = Modifier.size(46.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = TreeRatingMeta.stageLabel(r),
                        fontFamily = FontRegistry.LiterataFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = TreeRatingMeta.shortCaption(r),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (step in 1..5) {
                    val selected = r == step
                    val active = r >= step
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    selected -> palette.accentContainer
                                    active -> palette.surfaceVariant.copy(alpha = 0.55f)
                                    else -> palette.background
                                }
                            )
                            .border(
                                width = if (selected) 1.5.dp else 0.75.dp,
                                color = if (selected) palette.accent else palette.outline.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onRate(if (selected) 0 else step) }
                            .padding(vertical = 6.dp)
                    ) {
                        TreeStageGraphic(
                            stage = step,
                            modifier = Modifier.size(30.dp),
                            tintOverride = if (active) null else palette.textSecondary.copy(alpha = 0.35f)
                        )
                        Text(
                            text = "$step",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) palette.accent else palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MiniTreeRatingBadge(
    rating: Int,
    modifier: Modifier = Modifier,
    iconSize: Dp = 15.dp
) {
    if (rating <= 0) return
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(0xE8FAF9F6),
        shadowElevation = 2.dp,
        modifier = modifier.border(0.6.dp, Color(0x449F1239), RoundedCornerShape(999.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        ) {
            TreeStageGraphic(stage = rating.coerceIn(1, 5), modifier = Modifier.size(iconSize))
            Spacer(Modifier.width(2.dp))
            Text(
                text = "${rating.coerceIn(1, 5)}",
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF1F1B18)
            )
        }
    }
}
