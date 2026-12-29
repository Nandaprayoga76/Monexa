/**
 * Palet warna antarmuka Lagoon dengan penyesuaian kontras minimum WCAG AA.
 */
package com.cashflow.app.ui.theme

import androidx.compose.ui.graphics.Color

object LagoonColors {
    val Background = Color(0xFFF5FAFC)
    val ElevatedSurface = Color(0xFFFBFDFE)
    val CardWhite = Color(0xFFFFFFFF)
    val Line = Color(0xFFDCE8EE)
    val ComposerBorder = Color(0xFFCADDE5)
    val QuickDivider = Color(0xFFC6DBE3)

    val Ink = Color(0xFF0C2A33)
    val Muted = Color(0xFF647585)
    val Placeholder = Color(0xFF596877)
    val NavInactive = Color(0xFF647687)
    val NavActiveText = Color(0xFF007E76)
    val NavActiveIcon = Color(0xFF006963)
    val NavActivePill = Color(0xFFDEF3F1)

    // Digelapkan sedikit dari #008C83 -> #007A72 agar teks putih lolos kontras AA (5.22:1).
    val Primary = Color(0xFF007A72)
    val PrimaryBright = Color(0xFF19B3A2)
    val LinkText = Color(0xFF007069)
    val SecondarySurface = Color(0xFFE0F4F5)
    val SecondaryText = Color(0xFF08776E)
    val UserBubble = Color(0xFFDEF3F3)
    val NoticeSurface = Color(0xFFE4F4F5)
    val ChipSurface = Color(0xFFE8F1F5)
    val InputSurface = Color(0xFFEDF5F8)
    val TrackBackground = Color(0xFFCDE8EF)
    val RingBackground = Color(0xFFDBEAF0)
    val SwitchOff = Color(0xFFC4D3D9)
    val SheetHandle = Color(0xFFD0DDE4)
    val OverlayScrim = Color(0x60102F41)
    val DurationBackdrop = Color(0xD9102F43)

    // Akhir gradien hero digelapkan ke #0A7A70 agar teks putih lolos kontras AA (5.21:1).
    val HeroStart = Color(0xFF0D4EA6)
    val HeroMid = Color(0xFF0B7285)
    val HeroEnd = Color(0xFF0A7A70)

    val GoalHeroStart = Color(0xFFD4F4F5)
    val GoalHeroEnd = Color(0xFFE4F8F7)
    val GoalHeroTrack = Color(0xFFBCE3ED)
    val GoalDeadlineText = Color(0xFF466979)

    val DangerSurface = Color(0xFFFFEDF0)
    val DangerText = Color(0xFFB4374B)

    val CategoryMakan = Color(0xFF0B5FD7)
    val CategoryTransport = Color(0xFF00958D)
    val CategoryBelanja = Color(0xFF4EA3DB)
    val CategoryTagihan = Color(0xFF668AAB)
    val CategoryHiburan = Color(0xFF70C5B5)
    val CategoryPendidikan = Color(0xFF667BD3)
    val CategoryKesehatan = Color(0xFFEEA59B)
    val CategoryLainnya = Color(0xFFB7C6D4)
    val CategoryIncome = Color(0xFF007A72)

    val LessonBgBlue = Color(0xFFD1EDF9)
    val LessonBgMint = Color(0xFFD4F2ED)
    val LessonBgSky = Color(0xFFD6EDFC)
    val LessonBgAqua = Color(0xFFDEF2F5)
}
