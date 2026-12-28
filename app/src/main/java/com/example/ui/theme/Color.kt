package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Accents for charts and the listening recap.
val WrappedViolet = Color(0xFF9D4EDD)
val WrappedIndigo = Color(0xFF155A80)
val WrappedMagenta = Color(0xFFFF2E63)
val WrappedCoral = Color(0xFFFF4D6D)
val WrappedLime = Color(0xFF80DCCF)
val WrappedCyan = Color(0xFF8DDEFC)
val WrappedMint = Color(0xFF78DBBF)
val WrappedAmber = Color(0xFFF5BD82)
val WrappedOrange = Color(0xFFFF6D00)

@Immutable
data class WrappedColors(
    val isDark: Boolean,
    val canvasBase: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
    val glassHighlightTop: Color,
    val glassBorder: Color,
    val glassBorderSubtle: Color,
    val primary: Color,
    val onPrimary: Color,
    val secondaryAccent: Color,
    val coralAccent: Color,
    val cyanAccent: Color,
    val amberAccent: Color,
    val liveGreen: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val trackBarBg: Color,
    val divider: Color,
    val goalSurface: Color,
    val navSurface: Color,
    val navInk: Color,
    val tabHighlight: Color = Color(0xFF96DEFF),
    val tabInk: Color = Color(0xFF0C2130),
    val navSelectedPill: Color,
    val sheetSurface: Color,
    val scrim: Color,
)

val DarkWrappedColors = WrappedColors(
    isDark = true,
    canvasBase = Color(0xFF101A23),
    glassSurface = Color(0x9A203646),
    glassSurfaceElevated = Color(0xD51C3242),
    glassHighlightTop = Color(0x19FFFFFF),
    glassBorder = Color(0x1EFFFFFF),
    glassBorderSubtle = Color(0x10FFFFFF),
    primary = Color(0xFF96DEFF),
    onPrimary = Color(0xFF0C2130),
    secondaryAccent = Color(0xFF80DCCF),
    coralAccent = Color(0xFFFF9EAE),
    cyanAccent = Color(0xFF8DDEFC),
    amberAccent = Color(0xFFF5BD82),
    liveGreen = Color(0xFF78DBBF),
    textPrimary = Color(0xFFF4F9FE),
    textSecondary = Color(0xFFBECFDD),
    textMuted = Color(0xFF9FB3C5),
    trackBarBg = Color(0x28FFFFFF),
    divider = Color(0x1EFFFFFF),
    goalSurface = Color(0x9A203646),
    navSurface = Color(0xEB101E2B),
    navInk = Color(0xFFF4F9FE),
    tabHighlight = Color(0xFF96DEFF),
    tabInk = Color(0xFF0C2130),
    navSelectedPill = Color(0x3696DEFF),
    sheetSurface = Color(0xFF172B3C),
    scrim = Color(0x9905050A),
)

val LightWrappedColors = WrappedColors(
    isDark = false,
    canvasBase = Color(0xFFDDE7EF),
    glassSurface = Color(0xC4FFFFFF),
    glassSurfaceElevated = Color(0xE8FFFFFF),
    glassHighlightTop = Color(0xF5FFFFFF),
    glassBorder = Color(0xCCFFFFFF),
    glassBorderSubtle = Color(0x26155A80),
    primary = Color(0xFF155A80),
    onPrimary = Color(0xFFFFFFFF),
    secondaryAccent = Color(0xFF008F7A),
    coralAccent = Color(0xFFE11D48),
    cyanAccent = Color(0xFF0284C7),
    amberAccent = Color(0xFFD97706),
    liveGreen = Color(0xFF0D9488),
    textPrimary = Color(0xFF142C3C),
    textSecondary = Color(0xFF3D5263),
    textMuted = Color(0xFF526777),
    trackBarBg = Color(0x1E2E2B6B),
    divider = Color(0x182E2B6B),
    goalSurface = Color(0xC4FFFFFF),
    navSurface = Color(0xEBFFFFFF),
    navInk = Color(0xFF142C3C),
    tabHighlight = Color(0xFF155A80),
    tabInk = Color(0xFFFFFFFF),
    navSelectedPill = Color(0x22155A80),
    sheetSurface = Color(0xFFE6EFF5),
    scrim = Color(0x6612121F),
)

// Legacy compatibility constants retained for tests and existing references
val BentoBackground = Color(0xFF101A23)
val BentoSurface = Color(0xFF151524)
val BentoSurfaceCard = Color(0xFF1A1A2E)
val BentoHeroContainer = Color(0xFF221D3A)
val BentoHeroOnContainer = Color(0xFFF4F9FE)
val BentoHeroAccent = Color(0xFF332D56)
val BentoPrimary = Color(0xFF96DEFF)
val JournalBackground =
    Brush.verticalGradient(listOf(DarkWrappedColors.canvasBase, DarkWrappedColors.sheetSurface))
val JournalNavigation = Color(0xFF10101D)
val JournalNavigationMuted = Color(0xFFBECFDD)
val JournalPeach = Color(0xFFF5BD82)
val BentoTileBg = Color(0xFF1E1E34)
val BentoTileBorder = Color(0x10FFFFFF)
val BentoStreakBg = Color(0xFF2B1C14)
val BentoStreakBorder = Color(0x44F5BD82)
val BentoStreakIconBg = Color(0xFFF5BD82)
val BentoStreakText = Color(0xFFF5BD82)

val BentoTextPrimary = Color(0xFFF4F9FE)
val BentoTextSecondary = Color(0xFFBECFDD)
val BentoTextMuted = Color(0xFF9FB3C5)

val YtRed = BentoPrimary
val YtRedLight = WrappedViolet
val YtRedDark = WrappedIndigo
val CoralAccent = WrappedCoral
val CyanAccent = WrappedCyan
val GreenSuccess = WrappedMint
val GoldMilestone = WrappedAmber

val ProposalBarTrack = Color(0x28FFFFFF)
val ProposalPlayingContainer = Color(0xFF1A1A2E)
val ProposalPlayingText = BentoTextSecondary
val ProposalArtBg = Color(0xFF252042)
val ProposalArtIcon = WrappedViolet
val ProposalDivider = Color(0x1EFFFFFF)
val ProposalSegment = Color(0x9A203646)
val ProposalSegmentText = BentoTextSecondary
val ProposalPanel = Color(0xD51C3242)
val ProposalLive = WrappedMint
val ProposalBadge = Color(0xFF252042)
val ProposalScrim = Color(0x9905050A)
val ProposalMuted = BentoTextMuted
val ProposalSub = BentoTextSecondary
val ProposalSelectedNav = WrappedViolet
val ProposalRowValue = BentoTextSecondary

val DarkBackground = BentoBackground
val DarkSurface = BentoSurface
val DarkSurfaceElevated = BentoSurfaceCard
val DarkSurfaceVariant = BentoTileBg
val TextPrimary = BentoTextPrimary
val TextSecondary = BentoTextSecondary
val TextMuted = BentoTextMuted
