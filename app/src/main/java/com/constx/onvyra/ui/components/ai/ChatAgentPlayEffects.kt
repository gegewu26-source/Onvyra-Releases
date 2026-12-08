package com.constx.onvyra.ui.components.ai

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun AgentChoreographyEffect(modifier: Modifier, pose: () -> AgentCharacterPose?) {
    Canvas(modifier) {
        val frame = pose() ?: return@Canvas
        val effect = frame.effect ?: return@Canvas
        val anchorY = when (effect) {
            AgentCharacterEffect.BALL, AgentCharacterEffect.GIFT, AgentCharacterEffect.TEAR -> .53f
            AgentCharacterEffect.STARS, AgentCharacterEffect.PUFF, AgentCharacterEffect.IMPACT -> .21f
            else -> .25f
        }
        val center = Offset(size.width * .5f + frame.translationX, size.height * anchorY + frame.translationY) +
            frame.effectOffset
        when (effect) {
            AgentCharacterEffect.STARS -> drawAgentStars(center)
            AgentCharacterEffect.PUFF -> drawAgentPuff(center)
            AgentCharacterEffect.IMPACT -> drawAgentImpact(center)
            AgentCharacterEffect.HEART -> drawAgentHeart(center)
            AgentCharacterEffect.BALL -> drawAgentBall(center)
            AgentCharacterEffect.SPARKLES -> drawAgentSparkles(center)
            AgentCharacterEffect.SNOOZE -> drawAgentSnooze(center)
            AgentCharacterEffect.GIFT -> drawAgentGift(center)
            AgentCharacterEffect.LIGHTNING -> drawAgentLightning(center)
            AgentCharacterEffect.TEAR -> drawAgentTear(center)
        }
    }
}

private fun DrawScope.drawAgentStars(center: Offset) {
    for (index in -1..1) {
        val starCenter = center + Offset(size.width * .23f * index, size.height * .10f * abs(index))
        drawAgentSymbol(AgentEffectPaths.star, starCenter, size.width * .11f, Color(0xFFE9A52A))
    }
}

private fun DrawScope.drawAgentPuff(center: Offset) {
    for (index in -1..1) {
        val cloud = center + Offset(size.width * .15f * index, size.height * (.20f + abs(index) * .065f))
        val radius = size.width * if (index == 0) .20f else .13f
        drawCircle(Color(0xFF918498).copy(alpha = .62f), radius, cloud)
        drawCircle(Color(0xFFF9EEFC).copy(alpha = .92f), radius * .88f, cloud)
    }
}

private fun DrawScope.drawAgentImpact(center: Offset) {
    for (index in -1..1) {
        val reach = Offset(size.width * .10f * index, -size.height * .13f)
        val start = center + Offset(size.width * .15f * index, 0f)
        drawLine(Color(0xFFF09852), start, start + reach, size.width * .033f, StrokeCap.Round)
    }
}

private fun DrawScope.drawAgentHeart(center: Offset) {
    val unit = size.minDimension * .17f
    drawAgentSymbol(AgentEffectPaths.heart, center, unit, Color(0xFFD84E77), Stroke(.13f))
    drawAgentSymbol(AgentEffectPaths.heart, center, unit, Color(0xFFFF789D))
    drawCircle(Color(0xFFFFC6D7), unit * .19f, center + Offset(-unit * .51f, -unit * .36f))
    drawCircle(Color(0xFFFFB13F), unit * .19f, center + Offset(unit * 1.45f, -unit * .52f))
    drawCircle(Color(0xFFFFB13F), unit * .13f, center + Offset(-unit * 1.35f, unit * .44f))
}

private fun DrawScope.drawAgentBall(center: Offset) {
    val radius = size.minDimension * .13f
    drawCircle(Color(0xFF335CB6), radius * 1.10f, center)
    drawCircle(Color(0xFF79D9FF), radius, center)
    drawOval(
        color = Color(0xFFFFBD62),
        topLeft = center - Offset(radius * .34f, radius),
        size = Size(radius * .68f, radius * 2f),
    )
    drawCircle(Color.White, radius * .24f, center + Offset(-radius * .36f, -radius * .42f))
}

private fun DrawScope.drawAgentSparkles(center: Offset) {
    val unit = size.minDimension
    for (index in -1..1) {
        val point = center + Offset(unit * index * .18f, unit * .12f * abs(index))
        val ray = unit * if (index == 0) .115f else .075f
        val color = if (index == 0) Color(0xFFF0A73C) else Color(0xFFAA71F0)
        drawAgentSymbol(AgentEffectPaths.sparkle, point, ray, color)
    }
}

private fun DrawScope.drawAgentSnooze(center: Offset) {
    val unit = size.minDimension
    for (index in 0..1) {
        val origin = center + Offset(unit * (.03f + index * .14f), -unit * index * .085f)
        val width = unit * (.090f + index * .025f)
        drawAgentSymbol(
            AgentEffectPaths.snooze, origin, width, Color(0xFF7266B8),
            Stroke(unit * .022f / width, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawAgentGift(center: Offset) {
    val unit = size.minDimension * .16f
    val box = Size(unit * 2f, unit * 1.62f)
    val top = center - Offset(unit, unit * .68f)
    drawRoundRect(Color(0xFF7E5BC4), top, box, CornerRadius(unit * .20f))
    drawRoundRect(
        Color(0xFFAE8DF1), top - Offset(unit * .10f, unit * .22f),
        Size(box.width + unit * .20f, unit * .54f), CornerRadius(unit * .16f),
    )
    drawRect(Color(0xFFFFD773), Offset(center.x - unit * .18f, top.y - unit * .20f), Size(unit * .36f, box.height + unit * .20f))
    drawAgentSymbol(
        AgentEffectPaths.bow, Offset(center.x, top.y), unit, Color(0xFFFFD773),
        Stroke(.19f, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawAgentLightning(center: Offset) {
    val unit = size.minDimension * .19f
    drawAgentSymbol(AgentEffectPaths.bolt, center, unit, Color(0xFF7460D0), Stroke(.20f))
    drawAgentSymbol(AgentEffectPaths.bolt, center, unit, Color(0xFFFFE56F))
    drawCircle(Color(0xFF9C77F0), unit * .19f, center + Offset(unit, -unit * .43f))
    drawCircle(Color(0xFF9C77F0), unit * .16f, center + Offset(-unit, unit * .37f))
}

private fun DrawScope.drawAgentTear(center: Offset) {
    val unit = size.minDimension
    for (side in -1..1 step 2) {
        val dropCenter = center + Offset(unit * .12f * side, unit * .08f)
        val radius = unit * .055f
        drawAgentSymbol(AgentEffectPaths.tear, dropCenter, radius, Color(0xFF5EBFF4))
        drawCircle(Color(0xFFCBF3FF), radius * .27f, dropCenter - Offset(radius * .30f, radius * .10f))
    }
}

private fun DrawScope.drawAgentSymbol(
    path: Path,
    center: Offset,
    unit: Float,
    color: Color,
    style: DrawStyle = Fill,
) {
    withTransform({
        translate(center.x, center.y)
        scale(unit, unit, Offset.Zero)
    }) {
        drawPath(path, color, style = style)
    }
}

// Reuse small unit paths across avatars rather than rebuilding them on each animation frame.
private object AgentEffectPaths {
    val star = Path().apply {
        repeat(10) { point ->
            val angle = (point * PI / 5.0 - PI / 2.0).toFloat()
            val radius = if (point % 2 == 0) 1f else .445f
            val x = cos(angle) * radius
            val y = sin(angle) * radius
            if (point == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    val heart = Path().apply {
        moveTo(0f, 1f)
        cubicTo(-2f, -.20f, -.63f, -1.7f, 0f, -.57f)
        cubicTo(.63f, -1.7f, 2f, -.20f, 0f, 1f)
        close()
    }
    val sparkle = Path().apply {
        moveTo(0f, -1f)
        lineTo(.29f, -.28f)
        lineTo(.76f, 0f)
        lineTo(.29f, .28f)
        lineTo(0f, 1f)
        lineTo(-.29f, .28f)
        lineTo(-.76f, 0f)
        lineTo(-.29f, -.28f)
        close()
    }
    val snooze = Path().apply {
        moveTo(0f, 0f)
        lineTo(1f, 0f)
        lineTo(0f, 1f)
        lineTo(1f, 1f)
    }
    val bow = Path().apply {
        moveTo(0f, -.14f)
        cubicTo(-1.48f, -.20f, -.68f, -1.35f, 0f, -.14f)
        cubicTo(.68f, -1.35f, 1.48f, -.20f, 0f, -.14f)
    }
    val bolt = Path().apply {
        moveTo(.35f, -1f)
        lineTo(-.68f, .09f)
        lineTo(-.09f, .09f)
        lineTo(-.32f, 1f)
        lineTo(.71f, -.19f)
        lineTo(.12f, -.19f)
        close()
    }
    val tear = Path().apply {
        moveTo(0f, -1.8f)
        quadraticTo(2f, 1f, 0f, 1f)
        quadraticTo(-2f, 1f, 0f, -1.8f)
        close()
    }
}
