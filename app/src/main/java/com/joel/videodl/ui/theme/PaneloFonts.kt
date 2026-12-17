package com.joel.videodl.ui.theme

import android.content.Context
import android.graphics.Typeface as AndroidTypeface
import android.graphics.fonts.Font as AndroidFont
import android.graphics.fonts.FontFamily as AndroidFontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface as ComposeTypeface
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.joel.videodl.R
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class PaneloFontSet(
    val preset: String,
    val masthead: FontFamily,
    val mastheadAccent: FontFamily,
    val heading: FontFamily,
    val sansRegular: FontFamily,
    val sansMedium: FontFamily,
    val sansSemiBold: FontFamily,
    val sansBold: FontFamily,
    val monoRegular: FontFamily,
    val monoMedium: FontFamily
)

val LocalPaneloFonts = staticCompositionLocalOf { PaneloFonts.fallback() }

object PaneloFonts {
    private val cache = ConcurrentHashMap<String, PaneloFontSet>()

    fun get(context: Context, @Suppress("UNUSED_PARAMETER") preset: String = "clean"): PaneloFontSet {
        return cache.getOrPut("clean") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { buildApi29(context.applicationContext) }
                    .getOrElse { fallback() }
            } else {
                fallback()
            }
        }
    }

    fun fallback(): PaneloFontSet {
        val geist = FontFamily(
            Font(R.font.geist_regular, FontWeight.Normal),
            Font(R.font.geist_medium, FontWeight.Medium),
            Font(R.font.geist_semibold, FontWeight.SemiBold),
            Font(R.font.geist_bold, FontWeight.Bold)
        )
        val mono = FontFamily(
            Font(R.font.geist_mono_regular, FontWeight.Normal),
            Font(R.font.geist_mono_medium, FontWeight.Medium)
        )
        return PaneloFontSet(
            preset = "clean",
            masthead = geist,
            mastheadAccent = geist,
            heading = geist,
            sansRegular = geist,
            sansMedium = geist,
            sansSemiBold = geist,
            sansBold = geist,
            monoRegular = mono,
            monoMedium = mono
        )
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun buildApi29(context: Context): PaneloFontSet {
        val res = context.resources

        val geistFamily = AndroidFontFamily.Builder(
            AndroidFont.Builder(res, R.font.geist_regular).setWeight(FontStyle.FONT_WEIGHT_NORMAL).build()
        )
            .addFont(AndroidFont.Builder(res, R.font.geist_medium).setWeight(FontStyle.FONT_WEIGHT_MEDIUM).build())
            .addFont(AndroidFont.Builder(res, R.font.geist_semibold).setWeight(FontStyle.FONT_WEIGHT_SEMI_BOLD).build())
            .addFont(AndroidFont.Builder(res, R.font.geist_bold).setWeight(FontStyle.FONT_WEIGHT_BOLD).build())
            .build()

        val geistMonoFamily = AndroidFontFamily.Builder(
            AndroidFont.Builder(res, R.font.geist_mono_regular).setWeight(FontStyle.FONT_WEIGHT_NORMAL).build()
        )
            .addFont(AndroidFont.Builder(res, R.font.geist_mono_medium).setWeight(FontStyle.FONT_WEIGHT_MEDIUM).build())
            .build()

        fun chain(
            primary: AndroidFontFamily,
            systemFallback: String,
            weight: Int = FontStyle.FONT_WEIGHT_NORMAL
        ): FontFamily {
            val builder = AndroidTypeface.CustomFallbackBuilder(primary)
            builder.setSystemFallback(systemFallback)
            builder.setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
            return FontFamily(ComposeTypeface(builder.build()))
        }

        val sansRegular = chain(geistFamily, "sans-serif", FontStyle.FONT_WEIGHT_NORMAL)
        val sansMedium = chain(geistFamily, "sans-serif", FontStyle.FONT_WEIGHT_MEDIUM)
        val sansSemiBold = chain(geistFamily, "sans-serif", FontStyle.FONT_WEIGHT_SEMI_BOLD)
        val sansBold = chain(geistFamily, "sans-serif", FontStyle.FONT_WEIGHT_BOLD)
        val monoRegular = chain(geistMonoFamily, "monospace", FontStyle.FONT_WEIGHT_NORMAL)
        val monoMedium = chain(geistMonoFamily, "monospace", FontStyle.FONT_WEIGHT_MEDIUM)

        return PaneloFontSet(
            preset = "clean",
            masthead = sansSemiBold,
            mastheadAccent = sansBold,
            heading = sansSemiBold,
            sansRegular = sansRegular,
            sansMedium = sansMedium,
            sansSemiBold = sansSemiBold,
            sansBold = sansBold,
            monoRegular = monoRegular,
            monoMedium = monoMedium
        )
    }

    fun typography(fonts: PaneloFontSet): Typography {
        val trimStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both
        )
        val platStyle = PlatformTextStyle(includeFontPadding = false)
        return Typography(
            headlineSmall = TextStyle(
                fontFamily = fonts.heading,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                letterSpacing = (-0.25).sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            titleMedium = TextStyle(
                fontFamily = fonts.heading,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                letterSpacing = (-0.15).sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            titleSmall = TextStyle(
                fontFamily = fonts.sansSemiBold,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            bodyLarge = TextStyle(
                fontFamily = fonts.sansRegular,
                fontWeight = FontWeight.Normal,
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            bodyMedium = TextStyle(
                fontFamily = fonts.sansRegular,
                fontWeight = FontWeight.Normal,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            bodySmall = TextStyle(
                fontFamily = fonts.sansRegular,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            labelLarge = TextStyle(
                fontFamily = fonts.sansMedium,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            labelMedium = TextStyle(
                fontFamily = fonts.monoMedium,
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                fontFeatureSettings = "tnum",
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            ),
            labelSmall = TextStyle(
                fontFamily = fonts.monoMedium,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontFeatureSettings = "tnum",
                platformStyle = platStyle,
                lineHeightStyle = trimStyle
            )
        )
    }
}
