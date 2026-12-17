package com.joel.videodl.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joel.videodl.AppSettings
import com.joel.videodl.LocalAppLanguage

@Immutable
data class PaneloPalette(
    val isDark: Boolean,
    val background: Color,
    val card: Color,
    val muted: Color,
    val foreground: Color,
    val mutedForeground: Color,
    val border: Color,
    val hairline: Color,
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentSoftBg: Color,
    val accentSoftBorder: Color,
    val accentSoftFg: Color,
    val successBg: Color,
    val successBorder: Color,
    val successFg: Color,
    val warningBg: Color,
    val warningBorder: Color,
    val warningFg: Color,
    val destructiveBg: Color,
    val destructiveBorder: Color,
    val destructiveFg: Color
)

private val LightPalette = PaneloPalette(
    isDark = false,
    background = Color(0xFFF5F4F0),
    card = Color(0xFFFFFFFF),
    muted = Color(0xFFEDEBE5),
    foreground = Color(0xFF0A0A0A),
    mutedForeground = Color(0xFF6B6965),
    border = Color(0xFFE0DDD5),
    hairline = Color(0xFFEAE7E0),
    primary = Color(0xFF171717),
    onPrimary = Color(0xFFFAFAFA),
    accent = Color(0xFF335EEA),
    accentSoftBg = Color(0xFFE5EEFF),
    accentSoftBorder = Color(0xFFD0E0FF),
    accentSoftFg = Color(0xFF183C81),
    successBg = Color(0xFFDDF9E4),
    successBorder = Color(0xFFC7F4D3),
    successFg = Color(0xFF065A39),
    warningBg = Color(0xFFFFF3CC),
    warningBorder = Color(0xFFFFEBAD),
    warningFg = Color(0xFF705500),
    destructiveBg = Color(0xFFFFE2E2),
    destructiveBorder = Color(0xFFFFCACA),
    destructiveFg = Color(0xFFBF000F)
)

private val DarkPalette = PaneloPalette(
    isDark = true,
    background = Color(0xFF0C0D10),
    card = Color(0xFF15171C),
    muted = Color(0xFF1E2128),
    foreground = Color(0xFFFAFAFA),
    mutedForeground = Color(0xFFA1A1A8),
    border = Color(0x21FFFFFF),
    hairline = Color(0x14FFFFFF),
    primary = Color(0xFFFAFAFA),
    onPrimary = Color(0xFF0A0A0A),
    accent = Color(0xFF5B8CFF),
    accentSoftBg = Color(0x26407FF2),
    accentSoftBorder = Color(0x4D5B8CFF),
    accentSoftFg = Color(0xFFB8D0FF),
    successBg = Color(0x2411C27B),
    successBorder = Color(0x4711C27B),
    successFg = Color(0xFF62D286),
    warningBg = Color(0x24E0A800),
    warningBorder = Color(0x47E0A800),
    warningFg = Color(0xFFF3B94C),
    destructiveBg = Color(0x24E40014),
    destructiveBorder = Color(0x47FB2C36),
    destructiveFg = Color(0xFFFF6568)
)

val LocalPaneloPalette = staticCompositionLocalOf { LightPalette }

object PaneloTheme {
    val colors: PaneloPalette
        @Composable get() = LocalPaneloPalette.current

    val fonts: PaneloFontSet
        @Composable get() = LocalPaneloFonts.current
}

private val PaneloShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun PaneloTheme(
    themeMode: String = "system",
    fontPreset: String? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val persistedFontPreset by AppSettings.fontPreset.collectAsState()
    val appLanguage by AppSettings.language.collectAsState()
    val resolvedFontPreset = fontPreset ?: persistedFontPreset
    val fontSet = remember(resolvedFontPreset) {
        PaneloFonts.get(context, resolvedFontPreset)
    }
    val paneloTypography = remember(fontSet) {
        PaneloFonts.typography(fontSet)
    }

    val isDark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val palette = if (isDark) DarkPalette else LightPalette
    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            primaryContainer = palette.accentSoftBg,
            onPrimaryContainer = palette.accentSoftFg,
            secondary = palette.accent,
            onSecondary = Color.White,
            background = palette.background,
            onBackground = palette.foreground,
            surface = palette.card,
            onSurface = palette.foreground,
            surfaceVariant = palette.muted,
            onSurfaceVariant = palette.mutedForeground,
            outline = palette.border,
            outlineVariant = palette.hairline,
            error = palette.destructiveFg,
            errorContainer = palette.destructiveBg,
            onErrorContainer = palette.destructiveFg
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            primaryContainer = palette.accentSoftBg,
            onPrimaryContainer = palette.accentSoftFg,
            secondary = palette.accent,
            onSecondary = Color.White,
            background = palette.background,
            onBackground = palette.foreground,
            surface = palette.card,
            onSurface = palette.foreground,
            surfaceVariant = palette.muted,
            onSurfaceVariant = palette.mutedForeground,
            outline = palette.border,
            outlineVariant = palette.hairline,
            error = palette.destructiveFg,
            errorContainer = palette.destructiveBg,
            onErrorContainer = palette.destructiveFg
        )
    }

    CompositionLocalProvider(
        LocalPaneloPalette provides palette,
        LocalPaneloFonts provides fontSet,
        LocalAppLanguage provides appLanguage
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = paneloTypography,
            shapes = PaneloShapes,
            content = content
        )
    }
}

@Composable
fun PaneloCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    backgroundColor: Color = PaneloTheme.colors.card,
    borderColor: Color = PaneloTheme.colors.border,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val baseModifier = if (onClick != null) {
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    } else {
        modifier
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = baseModifier
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
}

enum class BadgeTone {
    NEUTRAL,
    ACCENT,
    SUCCESS,
    WARNING,
    DESTRUCTIVE
}

@Composable
fun PaneloBadge(
    text: String,
    tone: BadgeTone = BadgeTone.NEUTRAL,
    modifier: Modifier = Modifier
) {
    val c = PaneloTheme.colors
    val (bg, border, fg) = when (tone) {
        BadgeTone.NEUTRAL -> Triple(c.muted, c.border, c.mutedForeground)
        BadgeTone.ACCENT -> Triple(c.accentSoftBg, c.accentSoftBorder, c.accentSoftFg)
        BadgeTone.SUCCESS -> Triple(c.successBg, c.successBorder, c.successFg)
        BadgeTone.WARNING -> Triple(c.warningBg, c.warningBorder, c.warningFg)
        BadgeTone.DESTRUCTIVE -> Triple(c.destructiveBg, c.destructiveBorder, c.destructiveFg)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = PaneloTheme.fonts.monoMedium,
                fontSize = 11.sp,
                letterSpacing = 0.2.sp
            ),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun <T> PaneloSegmentedBar(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = PaneloTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(c.muted)
            .border(1.dp, c.border, RoundedCornerShape(8.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) c.card else Color.Transparent)
                    .then(
                        if (active) Modifier.border(1.dp, c.border, RoundedCornerShape(6.dp))
                        else Modifier
                    )
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) c.foreground else c.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun <T> PaneloDropdownBox(
    options: List<Triple<T, String, String?>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    prefixLabel: String? = null
) {
    val c = PaneloTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = options.firstOrNull { it.first == selected }?.second
        ?: options.firstOrNull()?.second.orEmpty()

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(c.muted)
                .border(1.dp, if (expanded) c.accent else c.border, RoundedCornerShape(8.dp))
                .clickable { if (options.isNotEmpty()) expanded = true }
                .padding(horizontal = 11.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                if (!prefixLabel.isNullOrBlank()) {
                    Text(
                        text = prefixLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.mutedForeground,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = currentLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = c.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = c.mutedForeground,
                modifier = Modifier.size(18.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = c.card
        ) {
            options.forEach { (value, title, subtitle) ->
                val active = value == selected
                DropdownMenuItem(
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) c.accent else c.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.mutedForeground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    trailingIcon = if (active) {
                        {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
fun PaneloHairline(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = 1.dp,
        color = PaneloTheme.colors.hairline
    )
}
