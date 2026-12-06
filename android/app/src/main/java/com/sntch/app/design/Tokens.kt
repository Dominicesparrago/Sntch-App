package com.sntch.app.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import com.sntch.app.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The one place colours, type and spacing live. Every value is copied from the
 * final Emerald Liquid reference. Glass and aurora treatments are applied
 * selectively by components; these are the base semantic colors.
 */
object Sn {
    // Surfaces
    val Bg = Color(0xFFECFDF5)
    val Card = Color(0xFFFFFFFF)
    val Line = Color(0xFFA7F3D0)
    val Border = Color(0xFF065F46)
    val Pale = Color(0xFFA7F3D0)

    // Ink
    val Ink = Color(0xFF022C22)
    val Body = Color(0xFF022C22)
    val Muted = Color(0xFF2D5B4E)

    // Brand
    val Forest = Color(0xFF064E3B)
    val Emerald = Color(0xFF10B981)
    val BandSub = Color(0xFFA7F3D0)
    val AnswerSurface = Color(0xFFECFDF5)

    // Feedback
    val WarnText = Color(0xFFB45309)
    val WarnBg = Color(0xFFFEF3C7)
    val Danger = Color(0xFFDC2626)
    val DangerBg = Color(0xFFFEE2E2)

    // Scrim behind sheets: #022C22 at 40%
    val Scrim = Color(0x66022C22)

    // Motion
    const val EaseX1 = 0.16f
    const val EaseY1 = 1f
    const val EaseX2 = 0.3f
    const val EaseY2 = 1f
}

object Space {
    val Side = 20.dp
    val CardPad = 16.dp
    val CardGap = 14.dp
    val ListRow = 56.dp
    val BandPad = 18.dp
    val BottomWithTabs = 120.dp
    val TabBarHeight = 84.dp
    val TopBarHeight = 44.dp
    val TouchTarget = 44.dp
    val PrimaryButton = 50.dp
}

object Radius {
    val Card = 12.dp
    val List = 16.dp
    val Band = 18.dp
    val Control = 12.dp
    val Input = 8.dp
    val Segmented = 10.dp
    val Sheet = 24.dp
    val Toast = 14.dp
}

private val SntchFont = FontFamily(
    Font(R.font.roboto_condensed_300, FontWeight.Light),
    Font(R.font.roboto_condensed_400, FontWeight.Normal),
    Font(R.font.roboto_condensed_500, FontWeight.Medium),
    Font(R.font.roboto_condensed_600, FontWeight.SemiBold),
    Font(R.font.roboto_condensed_700, FontWeight.Bold),
)

object SntchType {
    val PageTitle = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 32.2.sp, // 1.15
        letterSpacing = 0.sp,
        color = Sn.Ink,
    )
    val BandTitle = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp,
        color = Color.White,
    )
    val Subtitle = TextStyle(
        fontFamily = SntchFont,
        fontSize = 14.sp,
        lineHeight = 19.6.sp, // 1.5
        color = Sn.Muted,
    )
    val SectionLabel = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp,
        color = Sn.Forest,
    )
    val RowTitle = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        color = Sn.Body,
    )
    val Secondary = TextStyle(
        fontFamily = SntchFont,
        fontSize = 14.sp,
        lineHeight = 19.6.sp, // 1.45
        color = Sn.Muted,
    )
    val StatNumber = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        letterSpacing = (-0.8).sp,
        fontFeatureSettings = "tnum",
        color = Sn.Forest,
    )
    val Code = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        letterSpacing = 6.sp,
        color = Sn.Forest,
    )
    val TopBarTitle = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        color = Sn.Ink,
    )
    val TabLabel = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
    )
    val Button = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        color = Color.White,
    )
    val FieldLabel = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        color = Sn.Ink,
    )
    val Field = TextStyle(
        fontFamily = SntchFont,
        fontSize = 17.sp,
        color = Sn.Body,
    )
    val SheetTitle = TextStyle(
        fontFamily = SntchFont,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        color = Sn.Ink,
    )
    val Notice = TextStyle(
        fontFamily = SntchFont,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = Sn.WarnText,
    )
    val Toast = TextStyle(
        fontFamily = SntchFont,
        fontSize = 13.sp,
        color = Color.White,
    )
}

private val Scheme = lightColorScheme(
    primary = Sn.Forest,
    onPrimary = Color.White,
    secondary = Sn.Emerald,
    onSecondary = Color.White,
    background = Sn.Bg,
    onBackground = Sn.Body,
    surface = Sn.Card,
    onSurface = Sn.Body,
    surfaceVariant = Sn.Bg,
    onSurfaceVariant = Sn.Muted,
    outline = Sn.Border,
    error = Sn.Danger,
    onError = Color.White,
    errorContainer = Sn.DangerBg,
    onErrorContainer = Sn.Danger,
)

@Composable
fun SntchTheme(content: @Composable () -> Unit) {
    // The prototype is a light, single-theme design: no dark variant.
    MaterialTheme(
        colorScheme = Scheme,
        typography = Typography(
            bodyLarge = SntchType.Field,
            bodyMedium = SntchType.Secondary,
            titleLarge = SntchType.PageTitle,
            labelLarge = SntchType.Button,
        ),
        content = content,
    )
}

internal val Hairline = 1.dp
