package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Core Spotify Wrapped Electric Accents
val WrappedViolet = Color(0xFF9D4EDD)
val WrappedIndigo = Color(0xFF5B3CE8)
val WrappedMagenta = Color(0xFFFF2E63)
val WrappedCoral = Color(0xFFFF4D6D)
val WrappedLime = Color(0xFFC8FF00)
val WrappedCyan = Color(0xFF00E5FF)
val WrappedMint = Color(0xFF06D6A0)
val WrappedAmber = Color(0xFFFFB703)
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
    val navSurface: Color,
    val navSelectedPill: Color,
    val sheetSurface: Color,
    val scrim: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val orbTertiary: Color,
    val orbWarm: Color,
)

val DarkWrappedColors = WrappedColors(
    isDark = true,
    canvasBase = Color(0xFF090911),
    glassSurface = Color(0xB8161626),
    glassSurfaceElevated = Color(0xDB1F1F36),
    glassHighlightTop = Color(0x22FFFFFF),
    glassBorder = Color(0x36FFFFFF),
    glassBorderSubtle = Color(0x1CFFFFFF),
    primary = Color(0xFFA855F7),
    onPrimary = Color(0xFFFFFFFF),
    secondaryAccent = Color(0xFFC8FF00),
    coralAccent = Color(0xFFFF3D7F),
    cyanAccent = Color(0xFF00E5FF),
    amberAccent = Color(0xFFFFB703),
    liveGreen = Color(0xFF06D6A0),
    textPrimary = Color(0xFFF8F9FF),
    textSecondary = Color(0xFFB6BBD8),
    textMuted = Color(0xFF8389AD),
    trackBarBg = Color(0x28FFFFFF),
    divider = Color(0x1EFFFFFF),
    navSurface = Color(0xEB10101D),
    navSelectedPill = Color(0x36A855F7),
    sheetSurface = Color(0xFF121221),
    scrim = Color(0x9905050A),
    orbPrimary = Color(0x529D4EDD),
    orbSecondary = Color(0x42FF2E63),
    orbTertiary = Color(0x3600E5FF),
    orbWarm = Color(0x2EFF9F1C),
)

val LightWrappedColors = WrappedColors(
    isDark = false,
    canvasBase = Color(0xFFF3F2FA),
    glassSurface = Color(0xC4FFFFFF),
    glassSurfaceElevated = Color(0xE8FFFFFF),
    glassHighlightTop = Color(0xF5FFFFFF),
    glassBorder = Color(0xCCFFFFFF),
    glassBorderSubtle = Color(0x265B3CE8),
    primary = Color(0xFF5B3CE8),
    onPrimary = Color(0xFFFFFFFF),
    secondaryAccent = Color(0xFF008F7A),
    coralAccent = Color(0xFFE11D48),
    cyanAccent = Color(0xFF0284C7),
    amberAccent = Color(0xFFD97706),
    liveGreen = Color(0xFF0D9488),
    textPrimary = Color(0xFF14142B),
    textSecondary = Color(0xFF4E5270),
    textMuted = Color(0xFF6B7090),
    trackBarBg = Color(0x1E2E2B6B),
    divider = Color(0x182E2B6B),
    navSurface = Color(0xEBFFFFFF),
    navSelectedPill = Color(0x225B3CE8),
    sheetSurface = Color(0xFFF7F6FC),
    scrim = Color(0x6612121F),
    orbPrimary = Color(0x3D9D4EDD),
    orbSecondary = Color(0x30FF4D6D),
    orbTertiary = Color(0x3000D4FF),
    orbWarm = Color(0x33FFB703),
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
    Brush.verticalGradient(listOf(Color(0xFF16102B), Color(0xFF090911), Color(0xFF170D1F)))
val JournalNavigation = Color(0xFF10101D)
val JournalNavigationMuted = Color(0xFFB6BBD8)
val JournalPeach = Color(0xFFFFB703)
val BentoTileBg = Color(0xFF1E1E34)
val BentoTileBorder = Color(0x36FFFFFF)
val BentoStreakBg = Color(0xFF2B1C14)
val BentoStreakBorder = Color(0x44FFB703)
val BentoStreakIconBg = Color(0xFFFFB703)
val BentoStreakText = Color(0xFFFFB703)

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
