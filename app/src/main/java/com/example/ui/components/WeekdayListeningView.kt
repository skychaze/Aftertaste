package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.WrappedTheme
import com.example.util.TimeFormatUtils

/** Weekday totals for the selected year, with details only for the selected weekday. */
@Composable
fun WeekdayListeningView(
    year: Int,
    seconds: List<Long>,
    listeningDays: List<Int>,
    modifier: Modifier = Modifier,
) {
    val colors = WrappedTheme.colors
    val names = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    val totals = names.indices.map { seconds.getOrElse(it) { 0L }.coerceAtLeast(0L) }
    var chosenDay by rememberSaveable(year) { mutableStateOf<Int?>(null) }
    var explanationOpen by remember(year) { mutableStateOf(false) }
    val selectedDay = chosenDay ?: totals.indices.maxByOrNull { totals[it] } ?: 0
    val maximum = totals.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val dayCount = listeningDays.getOrElse(selectedDay) { 0 }.coerceAtLeast(0)
    val dayName = names[selectedDay]
    val duration = weekdayDuration(totals[selectedDay])

    Column(
        modifier
            .fillMaxWidth()
            .frostedGlass(shape = RoundedCornerShape(24.dp))
            .padding(18.dp)
            .testTag("weekday_listening"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Listening by weekday", fontFamily = com.example.ui.theme.JournalTypeface, fontSize = 22.sp, fontWeight = FontWeight.Normal, color = colors.textPrimary)
        Text("Total listening time in $year", fontSize = 13.sp, color = colors.textSecondary)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val dayWidth = maxOf(48.dp, (maxWidth - 24.dp) / 7)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                totals.forEachIndexed { day, total ->
                    val isSelected = selectedDay == day
                    Column(
                        Modifier.width(dayWidth)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected) colors.primary.copy(alpha = if (colors.isDark) 0.20f else 0.14f)
                                else Color.Transparent
                            )
                            .border(
                                width = if (isSelected) 1.dp else 0.dp,
                                color = if (isSelected) colors.primary.copy(alpha = 0.5f) else Color.Transparent,
                                shape = RoundedCornerShape(14.dp),
                            )
                            .clickable(role = Role.Button) { chosenDay = day }
                            .padding(vertical = 8.dp)
                            .testTag("weekday_$day")
                            .semantics(mergeDescendants = true) {
                                selected = isSelected
                                contentDescription = "${names[day]}, ${weekdayDuration(total)} total listening in $year"
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            weekdayDuration(total),
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            minLines = 2,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Normal,
                            color = if (isSelected) colors.primary else colors.textSecondary,
                        )
                        Box(Modifier.width(22.dp).height(76.dp), contentAlignment = Alignment.BottomCenter) {
                            if (total > 0L) {
                                Box(
                                    Modifier.fillMaxWidth()
                                        .height(maxOf(3.dp, (76f * total / maximum).dp))
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(
                                            if (isSelected)
                                                Brush.verticalGradient(listOf(colors.primary, colors.primary))
                                            else
                                                Brush.verticalGradient(
                                                    listOf(colors.primary.copy(alpha = 0.50f), colors.primary.copy(alpha = 0.22f))
                                                )
                                        )
                                )
                            }
                        }
                        Text(
                            names[day].take(3),
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                        )
                    }
                }
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .frostedGlass(shape = RoundedCornerShape(18.dp), tint = colors.primary, elevated = true)
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
                .testTag("weekday_detail"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("$dayName · $duration total", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = colors.textPrimary)
            if (totals[selectedDay] == 0L) {
                Text("No listening recorded on ${dayName}s in $year.", fontSize = 13.sp, color = colors.textSecondary)
            } else if (dayCount > 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val average = weekdayDuration(totals[selectedDay] / dayCount)
                    Text(
                        "Listened on $dayCount ${if (dayCount == 1) dayName else "${dayName}s"} · $average average",
                        Modifier.weight(1f),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = colors.textSecondary,
                    )
                    IconButton(onClick = { explanationOpen = true }, modifier = Modifier.testTag("weekday_average_info")) {
                        Icon(Icons.Outlined.Info, "How the weekday average is calculated", Modifier.size(18.dp), tint = colors.textSecondary)
                    }
                }
            }
        }
    }
    if (explanationOpen) {
        AlertDialog(
            onDismissRequest = { explanationOpen = false },
            modifier = Modifier.liquidModalSurface(RoundedCornerShape(28.dp)),
            containerColor = Color.Transparent,
            titleContentColor = colors.textPrimary,
            textContentColor = colors.textSecondary,
            title = { Text("Average listening time", color = colors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Total listening time on ${dayName}s in $year divided by the number of ${dayName}s with recorded listening. Days without recorded listening do not count.",
                    color = colors.textSecondary,
                )
            },
            confirmButton = { TextButton(onClick = { explanationOpen = false }) { Text("Got it", color = colors.primary) } },
        )
    }
}

private fun weekdayDuration(seconds: Long): String =
    TimeFormatUtils.formatCompactDuration(seconds).removeSuffix(" 0m")
