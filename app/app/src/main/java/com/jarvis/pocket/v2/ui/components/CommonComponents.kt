package com.jarvis.pocket.v2.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = JarvisTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = c.card,
        border = BorderStroke(0.5.dp, c.hairline),
        shadowElevation = 0.dp
    ) {
        val colMod = if (onClick != null) Modifier.clickable { onClick() } else Modifier
        Column(modifier = colMod, content = content)
    }
}

@Composable
fun HairlineDivider() {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = JarvisTheme.colors.hairline,
        modifier = Modifier.padding(start = 52.dp)
    )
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
        shape = RoundedCornerShape(14.dp),
        color = c.card,
        border = BorderStroke(0.5.dp, c.hairline)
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
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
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

@Composable
fun ScoreBadge(score: Int, grade: String, tone: TierTone?) {
    if (score < 0) return
    val color = tierToneColor(tone)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Text(
            text = if (grade.isNotBlank()) "$score · $grade" else "$score",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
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
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = c.textMuted,
            modifier = Modifier.size(36.dp)
        )
        Spacer(Modifier.size(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = c.textSecondary
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted
            )
        }
    }
}
