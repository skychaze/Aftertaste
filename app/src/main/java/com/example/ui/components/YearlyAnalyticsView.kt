package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.AnalyticsUiState
import com.example.ui.MonthChartItem
import com.example.ui.theme.*
import com.example.util.TimeFormatUtils
import java.util.Locale

@Composable
fun YearlyAnalyticsView(
    state: AnalyticsUiState,
    onSelectYear: (Int) -> Unit,
    onSeedData: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = WrappedTheme.colors
    var yearPickerOpen by remember { mutableStateOf(false) }
    var chosenMonth by rememberSaveable(state.selectedYear) { mutableStateOf<Int?>(null) }
    val selectedMonth =
        chosenMonth
            ?: state.monthlyBreakdown
                .firstOrNull { it.isCurrentMonth && it.totalSeconds > 0L }
                ?.monthNumber
            ?: state.monthlyBreakdown.maxByOrNull { it.totalSeconds }?.monthNumber
            ?: 1

    Column(
        modifier.fillMaxWidth().testTag("yearly_analytics_view"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProposalTitle("Insights", "When music fits into your life.", Modifier.weight(1f))
            Box {
                OutlinedButton(
                    onClick = { yearPickerOpen = true },
                    modifier = Modifier.testTag("year_picker"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text("${state.selectedYear}", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                    Icon(Icons.Default.ExpandMore, "Choose year", tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(
                    expanded = yearPickerOpen,
                    onDismissRequest = { yearPickerOpen = false },
                ) {
                    state.availableYears.forEach { year ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "$year",
                                    fontWeight =
                                        if (year == state.selectedYear) FontWeight.Bold
                                        else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                onSelectYear(year)
                                yearPickerOpen = false
                            },
                            modifier = Modifier.testTag("select_year_$year"),
                        )
                    }
                }
            }
        }

        // Wrapped Yearly Hero Poster Card
        Box(
            Modifier.fillMaxWidth()
                .frostedGlass(shape = RoundedCornerShape(28.dp), tint = colors.primary, elevated = true)
        ) {
            Canvas(Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.primary.copy(alpha = if (colors.isDark) 0.40f else 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.22f),
                        radius = size.width * 0.65f,
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.88f, size.height * 0.22f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.coralAccent.copy(alpha = if (colors.isDark) 0.26f else 0.14f), Color.Transparent),
                        center = Offset(size.width * 0.12f, size.height * 0.90f),
                        radius = size.width * 0.55f,
                    ),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.12f, size.height * 0.90f),
                )
            }
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "TIME WITH MUSIC · ${state.selectedYear}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp,
                    color = colors.primary,
                )
                ProposalTotal(
                    TimeFormatUtils.formatCompactDuration(state.yearTotalSeconds),
                    numberSize = 46.sp,
                    unitSize = 21.sp,
                )
                Text(
                    "Across ${state.yearActiveDays} listening days in ${state.selectedYear}",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                )
            }
        }

        // Frosted-glass Bento Stat Tiles
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(
                Modifier.weight(1f)
                    .frostedGlass(shape = RoundedCornerShape(22.dp), tint = colors.cyanAccent)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "${state.yearAverageMinutesPerDay}m",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.textPrimary,
                )
                Text(
                    "Average on days you listened",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = colors.textSecondary,
                )
            }
            Column(
                Modifier.weight(1f)
                    .frostedGlass(shape = RoundedCornerShape(22.dp), tint = colors.amberAccent)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Default.LocalFireDepartment,
                        null,
                        tint = colors.amberAccent,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        "${state.currentStreakDays} ${if (state.currentStreakDays == 1) "day" else "days"}",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.textPrimary,
                    )
                }
                Text(
                    "Current listening streak",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = colors.textSecondary,
                )
            }
        }

        if (state.yearTotalSeconds == 0L) {
            JournalEmptyState(
                "No history for ${state.selectedYear}",
                "Your listening patterns will appear as you listen. Choose another year or preview with sample history.",
                Modifier.testTag("yearly_empty_state"),
            )
            TextButton(
                onClick = onSeedData,
                modifier = Modifier.semantics { contentDescription = "Seed Sample Data" },
            ) {
                Text("Explore sample history", color = colors.primary, fontWeight = FontWeight.Bold)
            }
        } else {
            if (state.monthlyBreakdown.any { it.totalSeconds > 0L }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .frostedGlass(shape = RoundedCornerShape(24.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProposalSectionHead("Your listening rhythm", "${state.selectedYear}")
                    Text(
                        "Tap a month to inspect its listening time.",
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                    )
                    MonthlyRhythm(
                        state.monthlyBreakdown,
                        state.selectedYear,
                        selectedMonth,
                        { chosenMonth = it },
                    )
                    MonthDetail(
                        state.monthlyBreakdown,
                        state.selectedYear,
                        state.yearTotalSeconds,
                        selectedMonth,
                        { chosenMonth = it },
                    )
                }
            }
            if (state.weekdaySeconds.sum() > 0L) {
                WeekdayListeningView(
                    year = state.selectedYear,
                    seconds = state.weekdaySeconds,
                    listeningDays = state.weekdayListeningDays,
                )
            }
        }
    }
}

@Composable
private fun MonthlyRhythm(
    months: List<MonthChartItem>,
    selectedYear: Int,
    selectedMonth: Int,
    onSelectMonth: (Int) -> Unit,
) {
    val colors = WrappedTheme.colors
    val maximum = months.maxOfOrNull { it.totalSeconds }?.coerceAtLeast(1L) ?: 1L
    val scrollState = rememberScrollState()
    val targetScroll =
        with(LocalDensity.current) {
            (56.dp * (months.indexOfFirst { it.monthNumber == selectedMonth } - 2).coerceAtLeast(0))
                .roundToPx()
        }
    LaunchedEffect(selectedYear, selectedMonth) { scrollState.scrollTo(targetScroll) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        months.forEach { month ->
            val isSelected = month.monthNumber == selectedMonth
            Column(
                Modifier.width(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isSelected) colors.coralAccent.copy(alpha = if (colors.isDark) 0.18f else 0.12f)
                        else Color.Transparent
                    )
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) colors.coralAccent.copy(alpha = 0.45f) else Color.Transparent,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable(role = Role.Button) { onSelectMonth(month.monthNumber) }
                    .padding(vertical = 8.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription =
                            "${month.monthName}, ${TimeFormatUtils.formatCompactDuration(month.totalSeconds)}"
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.width(24.dp).height(88.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .height((4 + 84f * month.totalSeconds / maximum).dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                if (isSelected)
                                    Brush.verticalGradient(listOf(colors.coralAccent, colors.amberAccent))
                                else
                                    Brush.verticalGradient(
                                        listOf(colors.primary.copy(alpha = 0.85f), colors.primary.copy(alpha = 0.4f))
                                    )
                            )
                    )
                }
                Text(
                    month.monthName,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                    color = if (isSelected) colors.textPrimary else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun MonthDetail(
    months: List<MonthChartItem>,
    year: Int,
    total: Long,
    selectedMonth: Int,
    onSelectMonth: (Int) -> Unit,
) {
    val colors = WrappedTheme.colors
    val selected = months.firstOrNull { it.monthNumber == selectedMonth } ?: months.first()
    var pickerOpen by remember { mutableStateOf(false) }
    val share = if (total == 0L) 0f else selected.totalSeconds.toFloat() / total
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            TextButton(
                onClick = { pickerOpen = true },
                modifier = Modifier.testTag("month_picker_field"),
                contentPadding = PaddingValues(horizontal = 0.dp),
            ) {
                Text("${selected.monthName} $year", color = colors.primary, fontWeight = FontWeight.ExtraBold)
                Icon(Icons.Default.ExpandMore, "Choose month", tint = colors.primary, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(pickerOpen, { pickerOpen = false }) {
                months.forEach { month ->
                    DropdownMenuItem(
                        text = { Text(month.monthName) },
                        onClick = {
                            onSelectMonth(month.monthNumber)
                            pickerOpen = false
                        },
                        modifier = Modifier.testTag("select_month_${month.monthNumber}"),
                    )
                }
            }
        }
        if (selected.totalSeconds == 0L) {
            Text(
                "No listening recorded in ${selected.monthName}.",
                fontSize = 14.sp,
                color = colors.textSecondary,
            )
        } else {
            ProposalTotal(
                TimeFormatUtils.formatCompactDuration(selected.totalSeconds),
                numberSize = 30.sp,
                unitSize = 16.sp,
            )
            Text(
                "${selected.activeDays} listening days. ${String.format(Locale.getDefault(), "%.1f%%", share * 100f)} of your $year listening.",
                fontSize = 13.sp,
                color = colors.textSecondary,
            )
        }
    }
}
