package be.nostu.android.ui.theme

import androidx.compose.ui.graphics.Color

// Nostube Brand Violet Palette (matched directly from packages/widgets/src/theme.css & nostube.svg)
val NostubeViolet = Color(0xFF8E51FF)        // Primary fill (dark & logo midpoint)
val NostubeVioletDeep = Color(0xFF7524FF)    // Primary gradient end / light scheme primary
val NostubeVioletBright = Color(0xFF9E51FF)  // Logo gradient start
val NostubeVioletText = Color(0xFFB88CFF)    // High-contrast violet for text/icons on dark ground
val NostubeVioletContainer = Color(0xFF2A1B4E)

// Dark Scheme Surfaces (violet-tinted deep obsidian from oklch(0.135 0.014 292))
val ObsidianGround = Color(0xFF0E0D14)
val ObsidianSurface = Color(0xFF14121C)
val ObsidianSurfaceContainer = Color(0xFF1A1724)
val ObsidianSurfaceContainerHigh = Color(0xFF231F30)
val ObsidianSurfaceContainerHighest = Color(0xFF2E293E)
val ObsidianOutline = Color(0xFF3E3852)
val ObsidianOutlineVariant = Color(0xFF262235)

val ArchivalOffWhite = Color(0xFFF6F4FA)
val WarmAsh = Color(0xFFADA7BA)
val WarmSlate = Color(0xFF726C80)

// Keep ProjectionVermilion alias mapped to NostubeViolet so every player/progress accent is unified!
val ProjectionVermilion = NostubeViolet
val ProjectionVermilionDark = NostubeVioletDeep
val ProjectionVermilionContainer = NostubeVioletContainer
val OnProjectionVermilion = Color(0xFFFFFFFF)

// Monochrome neutral zap/status accents (no yellow/gold second accent; Nostube Violet is the sole brand accent)
val LightningGold = Color(0xFFE4E1EC)        // Crisp monochrome off-white for Zap badges/markers
val LightningGoldContainer = Color(0xFF262333)
val RelayEmerald = Color(0xFF34D399)
val RelayAmber = Color(0xFF9E99AD)           // Neutral slate for connecting state
val LiveCrimson = Color(0xFFEF4444)

// Light Scheme Surfaces (from oklch(0.982 0.002 286))
val PaperGround = Color(0xFFFAFAFC)
val PaperSurface = Color(0xFFF3F2F7)
val PaperSurfaceContainer = Color(0xFFECEAF3)
val PaperSurfaceContainerHigh = Color(0xFFE3E0ED)
val PaperSurfaceContainerHighest = Color(0xFFD9D5E6)
val PaperInk = Color(0xFF18171F)
val PaperSecondaryInk = Color(0xFF5D596B)
val PaperOutline = Color(0xFFC7C2D4)
val PaperOutlineVariant = Color(0xFFE1DDEB)
val PaperVermilionContainer = Color(0xFFEDE4FF)
