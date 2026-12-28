package app.malachite.player.ui.theme

import app.malachite.core.i18n.tr
import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import app.malachite.player.data.AccentPreset
import app.malachite.player.data.AppSettings
import app.malachite.player.data.FontChoice
import app.malachite.player.data.FontPlace
import app.malachite.player.data.ThemeMode
import app.malachite.player.data.fontOf
import app.malachite.player.data.manyFonts
import java.io.File

enum class Shade { DARK, AMOLED, LIGHT }

internal fun hslColor(h: Float, s: Float, l: Float): Color {
    val arr = floatArrayOf(((h % 360) + 360) % 360, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    return Color(ColorUtils.HSLToColor(arr))
}

private fun hsl(h: Float, s: Float, l: Float): Color = hslColor(h, s, l)

private fun toHsl(c: Color): FloatArray = FloatArray(3).also { ColorUtils.colorToHSL(c.toArgb(), it) }

/**
 * Builds a complete Material colour scheme from one accent colour.
 * Dark: dark background with accent-tinted surfaces; AMOLED: pure black; Light: soft white.
 */
fun schemeFromSeed(seed: Color, shade: Shade, background: Color? = null, surface: Color? = null, colourful: Float = 1f): ColorScheme {
    // every tint scaled by how colourful the source is: a black-and-white cover gives greys
    val k = colourful.coerceIn(0f, 1f)
    fun hsl(h: Float, s: Float, l: Float) = app.malachite.player.ui.theme.hslColor(h, s * k, l)
    val (h, s0, _) = toHsl(seed).let { Triple(it[0], it[1], it[2]) }
    val s = s0.coerceIn(0.15f, 0.85f)
    // A black-and-white cover gives a black-and-white theme, not a grey one: its accent is nearly
    // white on a dark background (nearly black on a light one), as far as the cover has no colour.
    // A grey accent looked dull, and the sung words of the lyrics were as grey as the waiting ones.
    val grey = 1f - k
    return when (shade) {
        Shade.LIGHT -> {
            val bg = background ?: hsl(h, 0.25f, 0.97f)
            lightColorScheme(
                primary = hsl(h, s, 0.34f - 0.22f * grey), onPrimary = Color.White,
                primaryContainer = hsl(h, s * 0.6f, 0.86f), onPrimaryContainer = hsl(h, 0.6f, 0.12f),
                secondary = hsl(h, s * 0.4f, 0.38f - 0.20f * grey), onSecondary = Color.White,
                secondaryContainer = hsl(h, s * 0.35f, 0.89f), onSecondaryContainer = hsl(h, 0.4f, 0.14f),
                tertiary = hsl(h + 40, 0.4f, 0.38f - 0.20f * grey), onTertiary = Color.White,
                tertiaryContainer = hsl(h + 40, 0.35f, 0.88f), onTertiaryContainer = hsl(h + 40, 0.4f, 0.14f),
                background = bg, onBackground = hsl(h, 0.12f, 0.10f),
                surface = surface ?: bg, onSurface = hsl(h, 0.12f, 0.10f),
                surfaceVariant = hsl(h, 0.18f, 0.90f), onSurfaceVariant = hsl(h, 0.10f, 0.32f),
                surfaceContainerLowest = Color.White, surfaceContainerLow = hsl(h, 0.22f, 0.95f),
                surfaceContainer = hsl(h, 0.2f, 0.93f), surfaceContainerHigh = hsl(h, 0.18f, 0.91f),
                surfaceContainerHighest = hsl(h, 0.16f, 0.88f),
                outline = hsl(h, 0.10f, 0.50f), outlineVariant = hsl(h, 0.14f, 0.80f),
            )
        }
        Shade.DARK, Shade.AMOLED -> {
            val amoled = shade == Shade.AMOLED
            val bg = background ?: if (amoled) Color.Black else hsl(h, 0.22f, 0.055f)
            fun cont(l: Float) = if (amoled) hsl(h, 0.12f, l * 0.75f) else hsl(h, 0.20f, l)
            darkColorScheme(
                primary = hsl(h, minOf(s, 0.62f), 0.55f + 0.37f * grey), onPrimary = hsl(h, 0.5f, 0.09f),
                primaryContainer = hsl(h, s * 0.75f, 0.20f), onPrimaryContainer = hsl(h, 0.5f, 0.86f),
                secondary = hsl(h, s * 0.45f, 0.62f + 0.18f * grey), onSecondary = hsl(h, 0.4f, 0.10f),
                secondaryContainer = hsl(h, s * 0.40f, 0.17f), onSecondaryContainer = hsl(h, 0.3f, 0.86f),
                tertiary = hsl(h + 40, 0.42f, 0.64f + 0.18f * grey), onTertiary = hsl(h + 40, 0.4f, 0.10f),
                tertiaryContainer = hsl(h + 40, 0.3f, 0.19f), onTertiaryContainer = hsl(h + 40, 0.3f, 0.86f),
                background = bg, onBackground = hsl(h, 0.10f, 0.91f),
                surface = surface ?: bg, onSurface = hsl(h, 0.10f, 0.91f),
                surfaceVariant = cont(0.15f), onSurfaceVariant = hsl(h, 0.12f, 0.72f),
                surfaceContainerLowest = if (amoled) Color.Black else hsl(h, 0.22f, 0.04f),
                surfaceContainerLow = cont(0.075f), surfaceContainer = cont(0.095f),
                surfaceContainerHigh = cont(0.12f), surfaceContainerHighest = cont(0.15f),
                outline = hsl(h, 0.16f, 0.40f), outlineVariant = hsl(h, 0.18f, 0.22f),
            )
        }
    }
}

fun AppSettings.accentColor(): Color =
    if (accent == AccentPreset.CUSTOM) Color(customAccent.toInt()) else Color(accent.argb.toInt())

fun AppSettings.shade(systemDark: Boolean): Shade = when (themeMode) {
    ThemeMode.DARK -> Shade.DARK
    ThemeMode.AMOLED -> Shade.AMOLED
    ThemeMode.LIGHT -> Shade.LIGHT
    ThemeMode.SYSTEM -> if (systemDark) Shade.DARK else Shade.LIGHT
}

fun AppSettings.menuScheme(systemDark: Boolean): ColorScheme = schemeFromSeed(
    accentColor(), shade(systemDark),
    customBackground?.let { Color(it.toInt()) },
    customSurface?.let { Color(it.toInt()) },
)

/** Which colour of a cover is the accent (set from the settings). */
@Volatile var coverPick: app.malachite.player.data.CoverPick = app.malachite.player.data.CoverPick.MOST

/** Colours taken from the album cover (kept per song by [CoverColors]). */
fun coverScheme(bitmap: Bitmap, shade: Shade): ColorScheme? {
    val p = runCatching { Palette.from(bitmap).maximumColorCount(16).generate() }.getOrNull() ?: return null
    val vivid = p.vibrantSwatch?.rgb ?: p.lightVibrantSwatch?.rgb ?: p.dominantSwatch?.rgb
    val seedInt = when (coverPick) {
        // the colour that covers most of the picture (not a few red lines in the corner of a blue cover);
        // greys, near-black and near-white say nothing and are passed over
        app.malachite.player.data.CoverPick.MOST -> p.swatches
            .filter { it.hsl[1] > 0.18f && it.hsl[2] in 0.12f..0.88f }
            .maxByOrNull { it.population }?.rgb ?: p.dominantSwatch?.rgb ?: vivid
        app.malachite.player.data.CoverPick.VIVID -> vivid
        app.malachite.player.data.CoverPick.SOFT -> p.mutedSwatch?.rgb ?: p.lightMutedSwatch?.rgb ?: p.dominantSwatch?.rgb ?: vivid
    } ?: return null
    val bgSwatch = p.darkMutedSwatch ?: p.darkVibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch
    // A black-and-white cover (a pencil drawing on white paper, a grey photo) used to give a light
    // brown or light red theme: the faint tone of the paper or the noise of the picture was taken
    // for its colour and then made as strong as a real one. Tints follow how colourful it really is.
    val k = colourfulness(bitmap)
    return when (shade) {
        Shade.LIGHT -> {
            val bg = bgSwatch?.let { toHsl(Color(it.rgb)) }?.let { hsl(it[0], it[1] * 0.4f * k, 0.94f) }
            schemeFromSeed(Color(seedInt), Shade.LIGHT, bg, colourful = k)
        }
        else -> {
            val bg = if (shade == Shade.AMOLED) Color.Black
            else bgSwatch?.let { toHsl(Color(it.rgb)) }?.let { hsl(it[0], it[1] * 0.7f * k, minOf(it[2], 0.13f)) }
            schemeFromSeed(Color(seedInt), shade, bg, colourful = k)
        }
    }
}

/**
 * How colourful a picture is, 0 (black and white) … 1: the share of its pixels that really carry a
 * colour (very dark and very light ones say nothing about it). A few colourful pixels in a grey
 * picture give a faint tint, not a strong one.
 */
internal fun colourfulness(bitmap: Bitmap): Float = runCatching {
    val small = if (bitmap.width > 64 || bitmap.height > 64) Bitmap.createScaledBitmap(bitmap, 48, 48, true) else bitmap
    val px = IntArray(small.width * small.height)
    small.getPixels(px, 0, small.width, 0, 0, small.width, small.height)
    var counted = 0
    var colourful = 0
    for (c in px) {
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val light = (max + min) / 2
        if (light < 20 || light > 240) continue
        counted++
        if (max - min > COLOURFUL_CHROMA) colourful++
    }
    if (counted < px.size / 20) return@runCatching 0f
    val share = colourful.toFloat() / counted
    ((share - GREY_SHARE) / (FULL_SHARE - GREY_SHARE)).coerceIn(0f, 1f)
}.getOrDefault(1f)

/** A pixel whose channels differ by more than this (of 255) has a colour of its own. */
private const val COLOURFUL_CHROMA = 38
/** Below this share of colourful pixels a picture counts as black and white … */
private const val GREY_SHARE = 0.04f
/** … and from this share on it is fully colourful. */
private const val FULL_SHARE = 0.22f

/** How the line being sung is coloured: the sung part, and how strong the part still waiting is (0…1). */
data class LyricFill(val sung: Color, val waitingAlpha: Float)

/**
 * The sung part of a lyric line has to stand out from the part still waiting ([text] at
 * [WAITING_ALPHA] over [background]). A grey accent made both the same grey: then the sung part is
 * white on a dark background (nearly black on a light one) and the waiting part a little dimmer.
 * A colour of its own (blue on grey) stands out by its hue and is kept.
 */
fun lyricFill(sung: Color, text: Color, background: Color): LyricFill {
    val (c, a) = lyricFillArgb(sung.toArgb(), text.toArgb(), background.toArgb())
    return LyricFill(Color(c), a / 255f)
}

/** [lyricFill] for the widget: the sung colour and the alpha (0…255) of the waiting text. */
fun lyricFillArgb(sung: Int, text: Int, background: Int): Pair<Int, Int> {
    val bg = ColorUtils.setAlphaComponent(background, 255)
    val waiting = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(text, WAITING_ALPHA_INT), bg)
    val shown = ColorUtils.compositeColors(sung, bg)
    val a = DoubleArray(3).also { ColorUtils.colorToLAB(shown, it) }
    val b = DoubleArray(3).also { ColorUtils.colorToLAB(waiting, it) }
    if (ColorUtils.distanceEuclidean(a, b) >= ENOUGH_DIFFERENCE) return sung to WAITING_ALPHA_INT
    val dark = ColorUtils.calculateLuminance(bg) < 0.4
    return (if (dark) android.graphics.Color.WHITE else 0xFF121212.toInt()) to DIMMER_WAITING_ALPHA_INT
}

/** How strong the words still to be sung are, next to the sung ones. */
const val WAITING_ALPHA = 0.55f
private const val WAITING_ALPHA_INT = 140
private const val DIMMER_WAITING_ALPHA_INT = 115
/** Below this distance in Lab (a grey next to a grey of about the same lightness) the eye hardly tells them apart. */
private const val ENOUGH_DIFFERENCE = 22.0

/**
 * What is wrong with a font file for this app, or null if it is fine. A font without Cyrillic
 * letters shows Russian text in the system font and Latin text in its own: the two have
 * different heights, so lines look uneven – the user should know before blaming the layout.
 */
fun fontProblem(file: File): String? {
    val tf = runCatching { Typeface.createFromFile(file) }.getOrNull() ?: return tr("Файл не читается как шрифт")
    val paint = android.graphics.Paint().apply { typeface = tf }
    val cyr = "ЖЩЫЯжщыяё".all { paint.hasGlyph(it.toString()) } // i18n:off – letters to test a font with
    val lat = "AQgy".all { paint.hasGlyph(it.toString()) }
    return when {
        !cyr && !lat -> tr("В шрифте нет ни русских, ни латинских букв — текст останется системным шрифтом")
        !cyr -> tr("В шрифте нет русских букв: русский текст будет системным шрифтом, а латиница — выбранным, строки могут выглядеть неровно")
        else -> null
    }
}

fun fontFamily(choice: FontChoice, file: String?): FontFamily = when (choice) {
    FontChoice.SYSTEM -> FontFamily.Default
    FontChoice.SANS -> FontFamily.SansSerif
    FontChoice.SERIF -> FontFamily.Serif
    FontChoice.MONO -> FontFamily.Monospace
    FontChoice.CURSIVE -> FontFamily.Cursive
    FontChoice.CUSTOM -> runCatching {
        val f = File(file ?: "")
        if (f.isFile) FontFamily(Typeface.createFromFile(f)) else FontFamily.Default
    }.getOrDefault(FontFamily.Default)
    else -> synchronized(ownFamilies) { ownFamilies.getOrPut(choice) { familyOf(choice.res) } }
}

/** The families of the fonts that come with the player, made once each. */
private val ownFamilies = HashMap<FontChoice, FontFamily>()

/** One file holds every weight of a font: the ones the app writes with are taken from it. */
private fun familyOf(res: Int): FontFamily = FontFamily(WEIGHTS.map { WeightOf(res, androidx.compose.ui.text.font.FontWeight(it)) })

/**
 * One weight of a font that has them all in one file. (The ready-made way asks for all of them through
 * one shared paint, which does nothing when two fonts one after the other are asked for the same
 * weight: the second one stayed at the thinnest it has.)
 */
private class WeightOf(val res: Int, override val weight: androidx.compose.ui.text.font.FontWeight) : androidx.compose.ui.text.font.AndroidFont(
    androidx.compose.ui.text.font.FontLoadingStrategy.Blocking, WeightLoader, androidx.compose.ui.text.font.FontVariation.Settings(),
) {
    override val style = androidx.compose.ui.text.font.FontStyle.Normal
}

private object WeightLoader : androidx.compose.ui.text.font.AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: android.content.Context, font: androidx.compose.ui.text.font.AndroidFont): Typeface? =
        (font as WeightOf).let { weightOf(context, it.res, it.weight.weight) }
    override suspend fun awaitLoad(context: android.content.Context, font: androidx.compose.ui.text.font.AndroidFont): Typeface? = loadBlocking(context, font)
}

/** The weights taken from the fonts so far. */
private val weights = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, Typeface>()
private val WEIGHTS = intArrayOf(400, 500, 600, 700)

private fun weightOf(context: android.content.Context, res: Int, weight: Int): Typeface? = weights[res to weight] ?: runCatching {
    val plain = androidx.core.content.res.ResourcesCompat.getFont(context, res) ?: return null
    android.graphics.Paint().apply { typeface = plain; fontVariationSettings = "'wght' $weight" }.typeface
}.getOrNull()?.also { weights[res to weight] = it }

/** Reads the fonts the app is written with on a thread of its own as it starts: the first screen does not wait 30 ms for them. */
fun warmFonts(context: android.content.Context, settings: AppSettings) {
    Thread({
        FontPlace.entries.map { settings.fontOf(it).first }.distinct().filter { it.res != 0 }.forEach { f -> WEIGHTS.forEach { weightOf(context, f.res, it) } }
    }, "malachite-fonts").start()
}

/** A font of the player for what is drawn without Compose (the widget's lines as pictures). */
fun ownTypeface(context: android.content.Context, choice: FontChoice, bold: Boolean): Typeface? = weightOf(context, choice.res, if (bold) 700 else 500)

/** A font as it is used: the family and by how much it is drawn bigger or smaller (see [FontChoice.size]). */
private class Face(val family: FontFamily, val size: Float)

private fun AppSettings.face(place: FontPlace): Face = fontOf(place).let { (choice, file) -> Face(fontFamily(choice, file), choice.size) }

private fun Typography.withFonts(head: Face, name: Face, text: Face, scale: Float): Typography {
    // Every font is centred in its line box and gets no extra padding of its own. Fonts with
    // unusual metrics used to push text up or down next to icons and inside buttons. The height
    // of the line does not depend on the font: rows stay as high as they were with another one.
    fun TextStyle.f(face: Face) = copy(
        fontFamily = face.family, fontSize = fontSize * scale * face.size, lineHeight = lineHeight * scale,
        platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
            androidx.compose.ui.text.style.LineHeightStyle.Trim.None,
        ),
    )
    return Typography(
        displayLarge = displayLarge.f(head), displayMedium = displayMedium.f(head), displaySmall = displaySmall.f(head),
        headlineLarge = headlineLarge.f(head), headlineMedium = headlineMedium.f(head), headlineSmall = headlineSmall.f(head),
        titleLarge = titleLarge.f(head), titleMedium = titleMedium.f(head), titleSmall = titleSmall.f(head),
        bodyLarge = bodyLarge.f(name), bodyMedium = bodyMedium.f(text), bodySmall = bodySmall.f(text),
        // the words on buttons: in the middle also when they take two lines
        labelLarge = labelLarge.f(name).copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        labelMedium = labelMedium.f(text), labelSmall = labelSmall.f(text),
    )
}

/** The text styles of times and counts ([FontPlace.TIME]): the same sizes as [MaterialTheme.typography]. */
val LocalNumbers = androidx.compose.runtime.staticCompositionLocalOf { Typography() }

/** The colours of the settings, for what has none of its own. */
@Composable
fun rememberMenuScheme(settings: AppSettings): ColorScheme {
    val dark = isSystemInDarkTheme()
    return remember(settings.themeMode, settings.accent, settings.customAccent, settings.customBackground, settings.customSurface, dark) {
        settings.menuScheme(dark)
    }
}

/**
 * A part of a page in colours of its own; the letters and the sizes are those of the page. (New colours compose
 * everything under a theme again: given to the parts of a page one by one, they do not hold the screen at once.)
 */
@Composable
fun PartTheme(colors: ColorScheme, animate: Boolean, content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalGlides provides rememberGlides(colors, animate),
        androidx.compose.material3.LocalContentColor provides colors.onBackground,
    ) { MaterialTheme(colorScheme = colors, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography, content = content) }
}

@Composable
fun MalachiteTheme(settings: AppSettings, scheme: ColorScheme? = null, content: @Composable () -> Unit) {
    val menu = rememberMenuScheme(settings)
    // Changed at once: every change of these composes the whole app again, so never step by step.
    // The big surfaces glide to new colours while drawing instead (see rememberGlidingColor).
    val colors = scheme ?: menu
    val scale = settings.fontScale.coerceIn(0.8f, 1.4f)
    val typography = remember(settings.manyFonts, settings.placeFonts, settings.placeFontFiles, settings.menuFont, settings.menuFontFile, scale) {
        Typography().withFonts(settings.face(FontPlace.HEAD), settings.face(FontPlace.NAME), settings.face(FontPlace.TEXT), scale)
    }
    val numbers = remember(typography) { settings.face(FontPlace.TIME).let { Typography().withFonts(it, it, it, scale) } }
    androidx.compose.runtime.CompositionLocalProvider(LocalNumbers provides numbers, app.malachite.player.ui.components.LocalMotion provides settings.animations, LocalGlides provides rememberGlides(colors, settings.animations)) {
        MaterialTheme(colorScheme = colors, typography = typography) { app.malachite.player.ui.components.InWindow(content) }
    }
}
