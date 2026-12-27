package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Accents for charts and the listening recap.
val WrappedViolet = Color(0xFF988AF4)
val WrappedIndigo = Color(0xFF5747C5)
val WrappedMagenta = Color(0xFFE8557D)
val WrappedCoral = Color(0xFFFF92A5)
val WrappedLime = Color(0xFFFFBE98)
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
    val goalSurface: Color,
    val navSurface: Color,
    val navInk: Color,
    val tabHighlight: Color = Color(0xFFFFB78F),
    val tabInk: Color = Color(0xFF39190E),
    val navSelectedPill: Color,
    val sheetSurface: Color,
    val scrim: Color,
)

val DarkWrappedColors = WrappedColors(
    isDark = true,
    goalSurface = Color(0xFF312621),
    canvasBase = Color(0xFF191311),
    glassSurface = Color(0xFF251D19),
    glassSurfaceElevated = Color(0xFF312621),
    glassBorder = Color(0xFF56453B),
    glassBorderSubtle = Color(0xFF42342D),
    primary = Color(0xFFFFB78F),
    onPrimary = Color(0xFF401305),
    secondaryAccent = Color(0xFF80DCC1),
    coralAccent = Color(0xFFFF8FA8),
    cyanAccent = Color(0xFF83D2E5),
    amberAccent = Color(0xFFF1BA73),
    liveGreen = Color(0xFF73DAB5),
    textPrimary = Color(0xFFFFF4EB),
    textSecondary = Color(0xFFE3CFC3),
    textMuted = Color(0xFFC3AB9E),
    trackBarBg = Color(0xFF554238),
    divider = Color(0xFF46362F),
    navSurface = Color(0xFF392B25),
    navInk = Color(0xFFFFF7EF),
    navSelectedPill = Color(0xFF59301F),
    sheetSurface = Color(0xFF291F1A),
    scrim = Color(0x9905050A),
)

val LightWrappedColors = WrappedColors(
    isDark = false,
    navSurface = Color(0xFFFFE0C6),
    navInk = Color(0xFF41232A),
    goalSurface = Color(0xFFFBE4CE),
    canvasBase = Color(0xFFFFF8EE),
    glassSurface = Color(0xFFFFFDF9),
    glassSurfaceElevated = Color(0xFFFFFFFF),
    glassBorder = Color(0xFFE5CBB8),
    glassBorderSubtle = Color(0xFFF1DFD1),
    primary = Color(0xFFA1351E),
    onPrimary = Color(0xFFFFFFFF),
    secondaryAccent = Color(0xFF126D5E),
    coralAccent = Color(0xFFB6204C),
    cyanAccent = Color(0xFF006784),
    amberAccent = Color(0xFF915310),
    liveGreen = Color(0xFF087356),
    textPrimary = Color(0xFF2C1C19),
    textSecondary = Color(0xFF594039),
    textMuted = Color(0xFF73594E),
    trackBarBg = Color(0xFFEDCFBA),
    divider = Color(0xFFEDDBCD),
    navSelectedPill = Color(0xFFFFDCC4),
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
