package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Accents for charts and the listening recap.
val WrappedViolet = Color(0xFF988AF4)
val WrappedIndigo = Color(0xFF5747C5)
val WrappedMagenta = Color(0xFFE8557D)
val WrappedCoral = Color(0xFFFF92A5)
val WrappedLime = Color(0xFFBFB5FF)
val WrappedCyan = Color(0xFF81DBDB)
val WrappedMint = Color(0xFF65D6AF)
val WrappedAmber = Color(0xFFF3BB70)
val WrappedOrange = Color(0xFFE58D57)

@Immutable
data class WrappedColors(
    val isDark: Boolean,
    val canvasBase: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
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
    val navSurface: Color,
    val navSelectedPill: Color,
    val sheetSurface: Color,
    val scrim: Color,
)

val DarkWrappedColors = WrappedColors(
    isDark = true,
    canvasBase = Color(0xFF101116),
    glassSurface = Color(0xFF1A1C24),
    glassSurfaceElevated = Color(0xFF222530),
    glassBorder = Color(0xFF353844),
    glassBorderSubtle = Color(0xFF2B2E38),
    primary = Color(0xFFBCB1FF),
    onPrimary = Color(0xFF221954),
    secondaryAccent = Color(0xFF80DCC1),
    coralAccent = Color(0xFFFF8FA8),
    cyanAccent = Color(0xFF83D2E5),
    amberAccent = Color(0xFFF1BA73),
    liveGreen = Color(0xFF73DAB5),
    textPrimary = Color(0xFFF6F6FA),
    textSecondary = Color(0xFFC4C6D3),
    textMuted = Color(0xFFA3A7B9),
    trackBarBg = Color(0xFF373A48),
    divider = Color(0xFF30333D),
    navSurface = Color(0xFF171920),
    navSelectedPill = Color(0xFF353052),
    sheetSurface = Color(0xFF191B23),
    scrim = Color(0x9905050A),
)

val LightWrappedColors = WrappedColors(
    isDark = false,
    canvasBase = Color(0xFFF4F5F8),
    glassSurface = Color(0xFFFFFFFF),
    glassSurfaceElevated = Color(0xFFFFFFFF),
    glassBorder = Color(0xFFD6D8E3),
    glassBorderSubtle = Color(0xFFE3E4EC),
    primary = Color(0xFF5544BB),
    onPrimary = Color(0xFFFFFFFF),
    secondaryAccent = Color(0xFF126D5E),
    coralAccent = Color(0xFFB6204C),
    cyanAccent = Color(0xFF006784),
    amberAccent = Color(0xFF915310),
    liveGreen = Color(0xFF087356),
    textPrimary = Color(0xFF181A23),
    textSecondary = Color(0xFF464B60),
    textMuted = Color(0xFF60657A),
    trackBarBg = Color(0xFFE4E5EF),
    divider = Color(0xFFE1E3ED),
    navSurface = Color(0xFFFFFFFF),
    navSelectedPill = Color(0xFFEAE6FF),
    sheetSurface = Color(0xFFFFFFFF),
    scrim = Color(0x6612121F),
)

// Legacy compatibility constants retained for tests and existing references
val BentoBackground = Color(0xFF090911)
val BentoSurface = Color(0xFF151524)
val BentoSurfaceCard = Color(0xFF1A1A2E)
val BentoHeroContainer = Color(0xFF221D3A)
val BentoHeroOnContainer = Color(0xFFF8F9FF)
val BentoHeroAccent = Color(0xFF332D56)
val BentoPrimary = Color(0xFFA855F7)
val JournalBackground =
    Brush.verticalGradient(listOf(DarkWrappedColors.canvasBase, DarkWrappedColors.glassSurface))
val JournalNavigation = Color(0xFF10101D)
val JournalNavigationMuted = Color(0xFFB6BBD8)
val JournalPeach = Color(0xFFF3BB70)
val BentoTileBg = Color(0xFF1E1E34)
val BentoTileBorder = Color(0x36FFFFFF)
val BentoStreakBg = Color(0xFF2B1C14)
val BentoStreakBorder = Color(0x44FFB703)
val BentoStreakIconBg = Color(0xFFF3BB70)
val BentoStreakText = Color(0xFFF3BB70)

val BentoTextPrimary = Color(0xFFF8F9FF)
val BentoTextSecondary = Color(0xFFB6BBD8)
val BentoTextMuted = Color(0xFF8389AD)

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
val ProposalSegment = Color(0xB8161626)
val ProposalSegmentText = BentoTextSecondary
val ProposalPanel = Color(0xDB1F1F36)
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
