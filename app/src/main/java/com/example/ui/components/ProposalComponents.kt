package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.WrappedTheme

@Composable
fun ProposalTitle(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    status: (@Composable () -> Unit)? = null,
) {
    val colors = WrappedTheme.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                modifier = Modifier.weight(1f).semantics { heading() },
                color = colors.textPrimary,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                fontSize = 32.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = (-1.1).sp,
            )
            status?.invoke()
        }
        Spacer(Modifier.height(2.dp))
        if (subtitle.isNotEmpty()) Text(subtitle, color = colors.textSecondary, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
fun ProposalTotal(
    text: String,
    modifier: Modifier = Modifier,
    numberSize: TextUnit = 56.sp,
    unitSize: TextUnit = 24.sp,
    color: Color = WrappedTheme.colors.textPrimary,
    unitColor: Color = WrappedTheme.colors.textSecondary,
) {
    val styled =
        remember(text, numberSize, unitSize, color, unitColor) {
            buildAnnotatedString {
                text.split(" ").forEachIndexed { index, token ->
                    if (index > 0) append(" ")
                    val digits = token.takeWhile { it.isDigit() || it == '<' }
                    val unit = token.drop(digits.length)
                    withStyle(
                        androidx.compose.ui.text.SpanStyle(
                            fontSize = numberSize,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-1).sp,
                            color = color,
                        )
                    ) {
                        append(digits)
                    }
                    if (unit.isNotEmpty()) {
                        withStyle(
                            androidx.compose.ui.text.SpanStyle(
                                fontSize = unitSize,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = (-0.5).sp,
                                color = unitColor,
                            )
                        ) {
                            append(unit)
                        }
                    }
                }
            }
        }
    Text(styled, modifier = modifier, lineHeight = numberSize)
}

@Composable
fun ProposalProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 7.dp,
    color: Color = WrappedTheme.colors.primary,
    trackColor: Color = WrappedTheme.colors.trackBarBg,
) {
    LinearProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2)),
        color = color,
        trackColor = trackColor,
        drawStopIndicator = {},
    )
}

@Composable
fun ProposalSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    optionTestTag: ((Int) -> String)? = null,
) {
    val colors = WrappedTheme.colors
    val containerShape = RoundedCornerShape(14.dp)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .frostedGlass(shape = containerShape)
                .selectableGroup()
                .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, option ->
            val chosen = index == selectedIndex
            val shape = RoundedCornerShape(10.dp)
            var box =
                Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(shape)
                    .background(if (chosen) colors.navSelectedPill else Color.Transparent)
                    .selectable(selected = chosen, role = Role.Tab, onClick = { onSelect(index) })
            val tag = optionTestTag?.invoke(index)
            if (tag != null) box = box.testTag(tag)
            Box(
                modifier = box,
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option,
                    color = if (chosen) colors.primary else colors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun ProposalSectionHead(
    title: String,
    count: String,
    modifier: Modifier = Modifier,
) {
    val colors = WrappedTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
            color = colors.textPrimary,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
            fontSize = 22.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = (-0.4).sp,
        )
        Text(count, color = colors.textMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun SlimTrackRow(
    title: String,
    artist: String,
    duration: String,
    plays: String,
    modifier: Modifier = Modifier,
    artworkUrl: String? = null,
    artColor: Color = WrappedTheme.colors.primary,
    genreTag: String? = null,
    genreColor: Color? = null,
    onClick: (() -> Unit)? = null,
    isLiked: Boolean = false,
    onLikeChanged: ((Boolean) -> Unit)? = null,
) {
    val colors = WrappedTheme.colors
    val shape = RoundedCornerShape(14.dp)
    var row = modifier.fillMaxWidth().clip(shape)
    if (onClick != null) row = row.clickable(onClick = onClick)
    Row(
        modifier = row.padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (genreColor != null && !genreTag.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(genreColor)
            )
            Spacer(Modifier.width(9.dp))
        }
        TrackArtwork(title, artist, artworkUrl, Modifier.size(60.dp, 40.dp), color = artColor.copy(alpha = 0.22f))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                artist,
                color = colors.textSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(duration, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text(plays, color = colors.textMuted, fontSize = 12.sp, maxLines = 1)
        }
        onLikeChanged?.let {
            TrackLikeButton(title, isLiked, it)
        }
    }
}

@Composable
internal fun TrackLikeButton(title: String, isLiked: Boolean, onLikeChanged: (Boolean) -> Unit) {
    val colors = WrappedTheme.colors
    IconToggleButton(checked = isLiked, onCheckedChange = onLikeChanged, modifier = Modifier.size(48.dp)) {
        Icon(
            if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            if (isLiked) "Unlike $title" else "Like $title",
            tint = if (isLiked) colors.coralAccent else colors.textMuted,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun ProposalDetailPanel(
    title: String,
    helper: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = WrappedTheme.colors
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .frostedGlass(shape = RoundedCornerShape(20.dp), elevated = true)
                .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            TextButton(
                onClick = onClose,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                Text("Close", color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(helper, color = colors.textSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        content()
    }
}

@Composable
fun ProposalDividerLine(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(WrappedTheme.colors.divider))
}
