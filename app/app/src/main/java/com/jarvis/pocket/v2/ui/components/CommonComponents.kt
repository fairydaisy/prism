package com.jarvis.pocket.v2.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.pocket.v2.domain.scoring.TierTone
import com.jarvis.pocket.v2.ui.theme.JarvisTheme

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = JarvisTheme.colors.textMuted,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 6.dp)
    )
}

/**
 * 画廊式柔和分组面：无重外框，靠色阶与留白建立层级。
 */
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = JarvisTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = c.card,
        shadowElevation = 0.dp
    ) {
        val colMod = if (onClick != null) Modifier.clickable { onClick() } else Modifier
        Column(modifier = colMod, content = content)
    }
}

@Composable
fun HairlineDivider(startPaddingDp: Int = 52) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = JarvisTheme.colors.hairline,
        modifier = Modifier.padding(start = startPaddingDp.dp)
    )
}

@Composable
fun FullHairlineDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = JarvisTheme.colors.hairline
    )
}

/**
 * 极简画廊编辑风标签栏：无边框、无对勾、底部 2dp 蓝紫指示条 + 全宽发丝底线。
 */
@Composable
fun EditorialTabStrip(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = JarvisTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            tabs.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) c.textPrimary else c.textMuted,
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                    label = "tabColor"
                )
                val barHeight by animateDpAsState(
                    targetValue = if (selected) 2.dp else 0.dp,
                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                    label = "tabBar"
                )
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .clickable { onSelect(idx) }
                        .padding(top = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(9.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (barHeight > 0.dp) c.accent else Color.Transparent)
                    )
                }
            }
        }
        FullHairlineDivider()
    }
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    value: String = "",
    onClick: () -> Unit,
    accentValue: Boolean = false
) {
    val c = JarvisTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = c.textSecondary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = c.textPrimary,
            maxLines = 1
        )
        if (value.isNotBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = if (accentValue) c.accent else c.textMuted,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = c.textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun StatusDotBar(
    modelReady: Boolean,
    a11yReady: Boolean,
    orbReady: Boolean,
    onFixModel: () -> Unit,
    onFixA11y: () -> Unit,
    onFixOrb: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = JarvisTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = c.card
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusDotPill("模型", modelReady, onFixModel)
            StatusDotPill("读屏", a11yReady, onFixA11y)
            StatusDotPill("悬浮球", orbReady, onFixOrb)
        }
    }
}

@Composable
private fun StatusDotPill(label: String, ready: Boolean, onClick: () -> Unit) {
    val c = JarvisTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (ready) c.toneExcellent else c.toneNeutral)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (ready) c.textPrimary else c.textSecondary,
            fontWeight = if (ready) FontWeight.Medium else FontWeight.Normal
        )
    }
}

@Composable
fun tierToneColor(tone: TierTone?): Color {
    val c = JarvisTheme.colors
    return when (tone) {
        TierTone.EXCELLENT -> c.toneExcellent
        TierTone.GOOD -> c.toneGood
        TierTone.NEUTRAL -> c.toneNeutral
        TierTone.LOW -> c.toneLow
        null -> c.textMuted
    }
}

/**
 * 纯排版等宽数字评分列：无背景胶囊，用于画廊杂志目录右侧。
 */
@Composable
fun EditorialScoreColumn(
    score: Int,
    grade: String,
    tone: TierTone?,
    modifier: Modifier = Modifier
) {
    if (score < 0) return
    val color = tierToneColor(tone)
    Column(
        modifier = modifier.width(IntrinsicSize.Min),
        horizontalAlignment = Alignment.End
    ) {
        Text(
            text = "$score",
            fontSize = 22.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum")
        )
        if (grade.isNotBlank()) {
            Text(
                text = grade,
                style = MaterialTheme.typography.labelSmall,
                color = color.copy(alpha = 0.85f),
                maxLines = 1
            )
        }
    }
}

@Composable
fun ScoreBadge(score: Int, grade: String, tone: TierTone?) {
    if (score < 0) return
    val color = tierToneColor(tone)
    Text(
        text = if (grade.isNotBlank()) grade else "$score",
        style = MaterialTheme.typography.labelMedium,
        color = color,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
fun EmptyPlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier
) {
    val c = JarvisTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = c.textMuted.copy(alpha = 0.7f),
            modifier = Modifier.size(34.dp)
        )
        Spacer(Modifier.size(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.size(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}
