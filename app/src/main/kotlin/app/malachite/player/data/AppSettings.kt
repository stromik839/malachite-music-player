package app.malachite.player.data

import app.malachite.core.i18n.tr
import app.malachite.player.R
import android.content.Context
import app.malachite.core.library.ImportFilter
import app.malachite.core.library.LibraryStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class ThemeMode { DARK, AMOLED, LIGHT, SYSTEM }

/** Colours flowing along a part of the screen. */
@Serializable
enum class ShimmerMode { OFF, HARMONY, RAINBOW, FLOW }

/** Which way the visualizer's colours turn at the loudest moments. */
@Serializable
enum class FlareColor { OPPOSITE, WARM, COLD, NONE }

/** How the tab pill feels on its way: stretched, shrinking, or plain. */
@Serializable
enum class JellyStyle { STRETCH, SHRINK, OFF }

/** What a grey or white cover's colours lean to when they flow or flare. */
@Serializable
enum class GreyTint { COLD, WARM, NEUTRAL }

/** Which colour of the cover becomes the accent. */
@Serializable
enum class CoverPick { MOST, VIVID, SOFT }

/** Built-in accent colours: the default malachite green plus the rainbow. */
@Serializable
enum class AccentPreset(val title: String, val argb: Long) {
    MALACHITE(tr("Малахит (по умолчанию)"), 0xFF2E8B57),
    RED(tr("Красный"), 0xFFE53935),
    ORANGE(tr("Оранжевый"), 0xFFFB8C00),
    YELLOW(tr("Жёлтый"), 0xFFFDD835),
    GREEN(tr("Зелёный"), 0xFF43A047),
    CYAN(tr("Голубой"), 0xFF29B6F6),
    BLUE(tr("Синий"), 0xFF1E88E5),
    VIOLET(tr("Фиолетовый"), 0xFF8E24AA),
    CUSTOM(tr("Свой цвет"), 0xFF2E8B57),
}

@Serializable
enum class AlbumSort(val title: String) {
    TITLE(tr("По названию")), ARTIST(tr("По исполнителю")), YEAR(tr("По году")), SIZE(tr("По числу песен")), RECENT(tr("Недавно добавленные")),
}

@Serializable
enum class ArtistSort(val title: String) {
    NAME(tr("По имени")), SONGS(tr("По числу песен")), ALBUMS(tr("По числу альбомов")),
    PLAYS(tr("Часто слушаю")), LAST_PLAYED(tr("Недавно слушал")), ADDED(tr("Недавно добавленные")),
}

/** The albums on an artist's page. */
@Serializable
enum class ArtistAlbumSort(val title: String) {
    NEWEST(tr("Сначала новые")), OLDEST(tr("Сначала старые")), TITLE(tr("По названию")), SIZE(tr("По числу песен")),
}

@Serializable
enum class PlaylistSort(val title: String) {
    NAME(tr("По названию")), CREATED(tr("По дате создания")), UPDATED(tr("Недавно изменённые")), SIZE(tr("По числу песен")),
}

/** How a favourite lyric line is marked. */
@Serializable
enum class LineMarkStyle(val title: String) {
    UNDERLINE(tr("Подчёркивание")), MARKER(tr("Маркер")), BOTH(tr("Маркер и подчёркивание")),
}

/** Which colour the icon on the home screen has. */
@Serializable
enum class IconColor(val title: String) {
    DEFAULT(tr("Малахит (обычный)")),
    ACCENT(tr("Как цвет акцента плеера")),
    SYSTEM(tr("Как цвета телефона")),
}

/**
 * The fonts to choose from: the phone's own ones, those that come with the player ([res]) and a file.
 * [size]: by how much a font is drawn bigger or smaller, so that all look about the same size.
 */
@Serializable
enum class FontChoice(val title: String, val res: Int = 0, val size: Float = 1f, /** Met everywhere: offered after the others, on request. */ val known: Boolean = false) {
    SINISTRE("Sinistre", R.font.sinistre, 1.10f), FUNEVER("Funever", R.font.funever, 1.04f), MARTIAN("Martian Grotesk", R.font.martian_grotesk, 0.94f),
    BRYGADA("Brygada 1918", R.font.brygada, 1.12f), TEKTUR("Tektur", R.font.tektur, 0.97f), SHANTELL("Shantell Sans", R.font.shantell),
    LYTKIN("Lytkin", R.font.lytkin, 0.97f), AKT("Akt", R.font.akt, 1.04f), YSABEAU("Ysabeau Office", R.font.ysabeau_office, 1.15f),
    FFWD("FFWD Mono", R.font.ffwd_mono, 0.97f), MARTIAN_MONO("Martian Mono", R.font.martian_mono, 0.86f),
    SYSTEM(tr("Системный")), SANS(tr("Без засечек")), SERIF(tr("С засечками")), MONO(tr("Моноширинный")), CURSIVE(tr("Рукописный")),
    UNBOUNDED("Unbounded", R.font.unbounded, 0.84f, true), RUBIK("Rubik", R.font.rubik, 1f, true), NUNITO("Nunito", R.font.nunito, 1.05f, true),
    COMFORTAA("Comfortaa", R.font.comfortaa, 0.94f, true), OSWALD("Oswald", R.font.oswald, 0.97f, true), LORA("Lora", R.font.lora, 1.03f, true),
    JETBRAINS("JetBrains Mono", R.font.jetbrains_mono, 0.94f, true), CAVEAT("Caveat", R.font.caveat, 1.25f, true),
    CUSTOM(tr("Свой файл шрифта")),
}

/** The places of the app that have a font of their own; [picked]: the one chosen for them together with the others. */
@Serializable
enum class FontPlace(val title: String, val about: String, val picked: FontChoice) {
    HEAD(tr("Заголовки"), tr("Названия экранов, разделов, исполнителей и альбомов"), FontChoice.SINISTRE),
    NAME(tr("Песни и кнопки"), tr("Названия песен и настроек, надписи на кнопках"), FontChoice.LYTKIN),
    TEXT(tr("Подписи"), tr("Исполнитель под песней, пояснения, ответы в помощи"), FontChoice.YSABEAU),
    TIME(tr("Время и числа"), tr("Минуты под полосой перемотки, скорость, номера песен"), FontChoice.FFWD),
}

@Serializable
enum class NavPosition(val title: String) { BOTTOM(tr("Снизу")), TOP(tr("Сверху")), LEFT(tr("Слева")), RIGHT(tr("Справа")) }

/** Where the tab panel goes in a window twice as wide as it is tall (a 2×1 window). */
@Serializable
enum class WideNav(val title: String) { BOTTOM(tr("Снизу")), TOP(tr("Сверху")), SAME(tr("Как в остальных окнах")) }

@Serializable
enum class LyricsAlign(val title: String) { START(tr("Слева")), CENTER(tr("По центру")), END(tr("Справа")) }

/** How a sung word of word-synced lyrics gets its colour. */
enum class WordFill(val title: String) {
    INSTANT(tr("Сразу")), FAST(tr("Быстро")), SMOOTH(tr("Плавно, пока слово поётся")),

    /** The sung part runs through the letters with a soft edge while the word is sung. */
    SWEEP(tr("По буквам, с мягким краем")),

    /** No words coloured one by one: the whole line takes the colour while it is sung. */
    LINE(tr("Вся строка сразу")),
}

/** How a line looks once it has been sung (and the lines around the one being sung). */
/** The note in the breaks of the lyrics where only the music plays. */
enum class PauseNoteMode(val title: String) {
    /** Always between the lines, faint; in its break it fills from the bottom until the words come back. */
    FILL(tr("Между строками, заполняется")),
    /** Appears in place of the line once the break has begun, with a ring around it. */
    APPEAR(tr("Появляется в проигрыше")),
    OFF(tr("Без ноты")),
}

/** How the charts of the statistics are drawn. */
enum class ChartStyle(val title: String) {
    BARS(tr("Столбцы")), LINE(tr("Линия")), WAVE(tr("Волна")), DOTS(tr("Точки")), TILES(tr("Плитки")), RING(tr("Круг")),
}

/** How the pill of the tab panel glides to a tab. */
enum class TabSlideAnim(val title: String) {
    SPRING(tr("Пружина")), SMOOTH(tr("Плавно")), FAST(tr("Быстро")), NONE(tr("Без анимации")),
}

enum class LyricsPass(val title: String) {
    /** Smaller and dimmer than the line being sung. */
    SHRINK(tr("Уменьшается и тускнеет")),
    /** Keeps its size and simply moves on up. */
    SLIDE(tr("Просто уезжает")),
    /** Fades away more than the lines still to come. */
    FADE(tr("Тает")),
    /** Blurs the further it is from the line being sung (Android 12 and newer; else it dims). */
    BLUR(tr("Размывается")),
}

/** How the visualizer on the song screen looks. */
enum class VisualizerStyle(val title: String, /** One line about it, for the settings. */ val about: String) {
    /** Bars with a glow, a falling cap over each and a reflection. */
    BARS(tr("Полосы"), tr("Со свечением, отражением и «шапочками», которые ненадолго задерживаются на самой высокой точке")),
    /** Lit segments like the meter of a mixing desk. */
    LEDS(tr("Светодиоды"), tr("Светящиеся деления, как на пульте звукорежиссёра")),
    /** A smooth wave mirrored around its middle. */
    WAVE(tr("Волна"), tr("Плавная волна, отражённая от середины")),
    /** An area graph: hills of the spectrum standing on the floor. */
    MOUNTAINS(tr("Горы"), tr("Залитые цветом холмы")),
    /** Round lights in columns, like a matrix display. */
    DOTS(tr("Точки"), tr("Круглые огоньки, как на световом табло")),
    /** The sound wave itself, as on an oscilloscope (not the spectrum). */
    SCOPE(tr("Осциллограф"), tr("Сама звуковая волна, а не её частоты")),
    /** The loudness of the last seconds running across: every beat a spike. */
    PULSE(tr("Пульс"), tr("Громкость последних секунд бежит справа налево, удары видны всплесками")),
    /** The bands around a circle (each twice, mirrored), a disc in the middle breathing with the bass. */
    CIRCLE(tr("Круг"), tr("Лучи расходятся от круга, который дышит с басом; он занимает всё место между обложкой и названием")),
    /** The same rays around the cover itself, which becomes round: big, in the middle of the screen. */
    RING(tr("Вокруг обложки"), tr("Лучи расходятся от самой обложки, она становится круглой")),
    /** No bars: the line being sung and the next one, in the visualizer's place. */
    LYRICS(tr("Строки песни"), tr("Вместо полос — та строка, что сейчас поётся")),
}

/** How the lines of the song come into the visualizer's place (its style [VisualizerStyle.LYRICS]). */
@Serializable
enum class LyricsCome(val title: String) {
    /** The lines move up one after another, the ones before and after are seen too. */
    SCROLL(tr("Листаются")),
    /** One line at a time, each flying in: from below, from the left and the right by turns, or from anywhere. */
    BELOW(tr("Прилетают снизу")), SIDES(tr("Прилетают с боков")), AROUND(tr("Прилетают с разных сторон")),
}

/** What the visualizer follows. */
@Serializable
enum class VisualizerReact(val title: String) {
    /** All the sound as it is: steady voices and pads fill the bars too. */
    SOUND(tr("Весь звук")),
    /** Each band within its own range, and the hits on top: follows songs with singing well. */
    BALANCED(tr("Баланс")),
    /** Mostly the hits (drums, plucks): the bars jump on the beat and fall between. */
    BEAT(tr("Ритм")),
}

/** How the visualizer moves and looks, to be tuned by hand (every value 0…1 unless said otherwise). */
@kotlinx.serialization.Serializable
data class VisualizerTune(
    /** Single bars, each for itself … one smooth hill. */
    val smooth: Float = 0.65f,
    /** How sharply a bar jumps up. */
    val rise: Float = 0.6f,
    /** How much it swings after a jump. */
    val spring: Float = 0.35f,
    /** How much later the bars further from the strongest one follow. */
    val lag: Float = 0.3f,
    /** How much the whole picture rises and sinks as one. */
    val breathe: Float = 0.3f,
    val scopeSmooth: Float = 0.6f,
    /** The whole piece of the wave … a quarter of it, drawn large. */
    val scopeZoom: Float = 0f,
    /** How quickly the line follows the sound. */
    val scopeSpeed: Float = 0.55f,
    /** 1: as high as the place. */
    val scopeSize: Float = 0.9f,
    /** dp */
    val scopeWidth: Float = 2.5f,
    val scopeGlow: Float = 0.5f,
    val scopeFill: Float = 0.15f,
    val scopeTrail: Float = 0.3f,
    /** How much the line narrows towards its ends. */
    val scopeEdges: Float = 0.5f,
    val scopeMirror: Boolean = false,
    /** Quiet songs are lifted to the full height. */
    val scopeAuto: Boolean = true,
) {
    companion object {
        /** Starting points for the bars and for the oscilloscope. */
        val BARS = listOf(
            tr("Живой") to VisualizerTune(),
            tr("Резкий") to VisualizerTune(smooth = 0.3f, rise = 0.9f, spring = 0.15f, lag = 0.1f, breathe = 0.1f),
            tr("Желе") to VisualizerTune(smooth = 0.8f, rise = 0.5f, spring = 1f, lag = 0.6f, breathe = 0.35f),
            tr("Ровный холм") to VisualizerTune(smooth = 1f, rise = 0.49f, spring = 0f, lag = 0f, breathe = 0.48f),
        )
        val SCOPE = listOf(
            tr("Гладкая волна") to VisualizerTune(),
            tr("Неон") to VisualizerTune(scopeSmooth = 0.7f, scopeWidth = 3.5f, scopeGlow = 1f, scopeFill = 0f, scopeTrail = 0.8f, scopeEdges = 0.7f),
            tr("Лента") to VisualizerTune(scopeSmooth = 0.75f, scopeZoom = 0.4f, scopeWidth = 1.5f, scopeFill = 0.6f, scopeTrail = 0f, scopeMirror = true, scopeEdges = 1f),
            tr("С шипами") to VisualizerTune(scopeSmooth = 0f, scopeWidth = 2f, scopeGlow = 0.5f, scopeFill = 0f, scopeTrail = 0f, scopeEdges = 0f, scopeSize = 1f),
        )
    }
}

/** In which order the bands stand in the visualizer; [round]: what that is in a look that goes round (each half of it from the top down). */
enum class VisualizerOrder(val title: String, val round: String) {
    FREQUENCY(tr("Басы слева, высокие справа"), tr("Басы сверху, высокие снизу")),
    REVERSED(tr("Басы справа, высокие слева"), tr("Басы снизу, высокие сверху")),
    /** The bass in the middle, the highs towards both edges (each band twice). */
    MIRROR(tr("Басы в центре, высокие по краям"), tr("Басы по бокам, высокие сверху и снизу")),
    /** By strength at this moment: the loudest in the middle, quieter towards the edges. */
    STRONG_CENTER(tr("Сильные в центре, слабые по краям"), tr("Сильные лепестками")),
    STRONG_LEFT(tr("Сильные слева, слабые справа"), tr("Сильные сверху, слабые снизу")),
    STRONG_RIGHT(tr("Сильные справа, слабые слева"), tr("Сильные снизу, слабые сверху")),
}

/** Speed of scrolling and of the current-line highlight. */
enum class LyricsAnim(val title: String, val ms: Int) { OFF(tr("Без анимации"), 0), FAST(tr("Быстро"), 280), NORMAL(tr("Обычно"), 600), SLOW(tr("Медленно"), 1000) }

/** Tabs that can be shown in the navigation, in the user's order. */
@Serializable
enum class Tab(val title: String) {
    SONGS(tr("Песни")), ALBUMS(tr("Альбомы")), ARTISTS(tr("Исполнители")), PLAYLISTS(tr("Плейлисты")),
    FAVORITES(tr("Избранное")), FOLDERS(tr("Папки")), HEAL(tr("Исцеление")), SEARCH(tr("Поиск")),

    /** Exists only while the online section is switched on in the settings. */
    ONLINE(tr("Онлайн")),

    /** What is running and what was left unfinished. */
    PROCESSES(tr("Процессы")),

    /** Most played songs, listening time, what healing has fixed. */
    STATS(tr("Статистика")),

    /** Songs added by hand (a path or the file manager) and songs turned into another format. */
    ADD(tr("Добавить")),
}

/** Look of one part of the menu (navigation bar, mini player, top bar). */
@Serializable
data class PartStyle(
    /** ARGB, null = from theme. */
    val color: Long? = null,
    val alpha: Float = 1f,
    /** Frosted look: the blurred cover of the current song behind the part. */
    val blur: Boolean = false,
    /** Relative size of the part (0.7 .. 1.6). */
    val scale: Float = 1f,
)

@Serializable
data class WidgetSettings(
    val backgroundColor: Long? = null,
    val backgroundAlpha: Float = 0.85f,
    val useCoverColors: Boolean = true,
    val showLyrics: Boolean = true,
    val showSeekBar: Boolean = true,
    val showCover: Boolean = true,
    val lightText: Boolean = true,
    /** Lines without word timing: the current one in the accent colour. Off = like the app, plain text colour. */
    val accentCurrentLine: Boolean = true,
    /** Colour the words of the line being sung one by one, like the player does (needs word-synced lyrics). */
    val wordFill: Boolean = true,
    /**
     * The lyric lines are drawn as pictures with the player's own typeface, so they look exactly
     * like inside the app (a font from a file included). Off = plain text of the launcher.
     */
    val exactText: Boolean = true,
    /** false = the lyric lines follow "Вид текста песни" of the player; true = the widget's own look below. */
    val ownLook: Boolean = false,
    val font: FontChoice = FontChoice.SYSTEM,
    val fontFile: String? = null,
    val bold: Boolean = true,
    val align: LyricsAlign = LyricsAlign.CENTER,
    val fill: WordFill = WordFill.FAST,
    /** The old line fades into the new one. */
    val fade: Boolean = true,
    val scaleActive: Boolean = true,
    val inactiveAlpha: Float = 0.5f,
    val sungColor: Long? = null,
    val activeColor: Long? = null,
    /** Size of the lyric lines relative to what fits the widget (0.7 .. 1.4). */
    val textScale: Float = 1f,
)

/** How the lyric lines of the widget look: the player's own settings, or the widget's separate ones. */
data class LyricLook(
    val font: FontChoice,
    val fontFile: String?,
    val bold: Boolean,
    val align: LyricsAlign,
    val fill: WordFill,
    val fade: Boolean,
    val scaleActive: Boolean,
    val inactiveAlpha: Float,
    val sungColor: Long?,
    val activeColor: Long?,
    val textScale: Float,
)

/** Whether every place of the app has its own font: unless one for all was chosen (now, or before there was a choice). */
val AppSettings.manyFonts: Boolean get() = fontsByPlace ?: (menuFont == FontChoice.SYSTEM)

/** The font of a [place] of the app, and its file when it is the user's own. */
fun AppSettings.fontOf(place: FontPlace): Pair<FontChoice, String?> =
    if (manyFonts) (placeFonts[place] ?: place.picked) to placeFontFiles[place] else menuFont to menuFontFile

fun AppSettings.widgetLyricLook(): LyricLook = if (widget.ownLook) {
    LyricLook(
        widget.font, widget.fontFile, widget.bold, widget.align, widget.fill, widget.fade, widget.scaleActive,
        widget.inactiveAlpha, widget.sungColor, widget.activeColor, widget.textScale,
    )
} else {
    LyricLook(
        lyricsFont, lyricsFontFile, lyricsBold, lyricsAlign, lyricsWordFill, lyricsAnim != LyricsAnim.OFF, lyricsScaleActive,
        lyricsInactiveAlpha, lyricsSungColor, lyricsActiveColor,
        // a bigger text in the player means a bigger text in the widget, within what the widget can hold
        (lyricsFontSize / 24f).coerceIn(0.75f, 1.35f),
    )
}

/**
 * How much of word [i] of [line] is sung at [posMs] (the lyrics' own timeline), 0..1 – one
 * formula for the player and the widget, so both colour a word at the same moment.
 */
fun wordFillProgress(
    line: app.malachite.core.lyrics.LyricLine, i: Int, posMs: Long, nextLineStartMs: Long?, mode: WordFill,
    /** When the line is sung through (Lyrics.doneMs): the last word is filled by then. */
    doneMs: Long? = null,
): Float {
    val w = line.words[i]
    var end = w.endMs ?: line.words.getOrNull(i + 1)?.startMs ?: line.endMs ?: nextLineStartMs ?: (w.startMs + 400)
    if (i == line.words.lastIndex && doneMs != null) end = minOf(end, doneMs).coerceAtLeast(w.startMs + 120)
    // "smooth": the word fills in over the time it is sung; "fast": a short flash; "instant": at once;
    // "letter by letter": the edge runs through the word for as long as it is sung (a long held
    // word fills slowly, the way the singer holds it)
    val span = when (mode) {
        WordFill.SMOOTH -> (end - w.startMs).coerceIn(120L, 1500L)
        WordFill.SWEEP -> (end - w.startMs).coerceIn(120L, 4000L)
        WordFill.FAST -> 140L
        WordFill.INSTANT, WordFill.LINE -> 1L
    }
    return ((posMs - w.startMs + 1).toFloat() / span).coerceIn(0f, 1f)
}

@Serializable
data class AppSettings(
    // ---- library
    val mainFolder: String = "",
    val onboardingDone: Boolean = false,
    /** "Full move": after a song is copied into the main folder, delete the original. */
    val deleteOriginals: Boolean = false,
    val autoImport: Boolean = true,
    val scanIntervalMin: Int = 10,
    val deepScan: Boolean = true,
    val importRules: ImportFilter.Rules = ImportFilter.Rules(),
    val trackNumberPrefix: Boolean = false,
    /**
     * When a song has no album in its tags, take it from the folder it lies in
     * (like Mi Music / Android's media index do).
     */
    val albumFromFolders: Boolean = true,
    /** "Безнадёжность (2022)" – the year of the album in its folder name. */
    val yearInAlbumFolder: Boolean = true,
    /** Folder for songs without an album and for singles. */
    val singlesFolder: String = app.malachite.core.library.LibraryLayout.SINGLES,
    val keepBackups: Boolean = true,
    // ---- appearance
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accent: AccentPreset = AccentPreset.MALACHITE,
    val customAccent: Long = 0xFF2E8B57,
    /** Custom menu theme colours (null = derived from the accent). */
    val customBackground: Long? = null,
    val customSurface: Long? = null,
    val coverColorsInPlayer: Boolean = true,
    val coverPick: CoverPick = CoverPick.MOST,
    /** The sound of a lyrics video moved by this much (ms; + later). It is exact by itself: 0. */
    val videoSoundShiftMs: Int = 0,
    /** Frames in every second of a lyrics video. */
    val recordFps: Int = 90,
    /** A lyrics video comes out of black (picture and sound) / goes into it at the end. */
    val recordFadeIn: Boolean = true,
    val recordFadeOut: Boolean = false,
    /** Extra song before the first chosen line and after the last one (ms). */
    val recordLeadMs: Int = 1500,
    val recordTailMs: Int = 1500,
    /** Offer the summary by itself at the end of a month / of the year. */
    val recapRemind: Boolean = true,
    /** The last summary offered ("2026" or "2026-12"). */
    val recapOffered: String = "",
    /** Switching shuffle on again mixes the songs anew. */
    val reshuffle: Boolean = true,
    val iconColor: IconColor = IconColor.ACCENT,
    /** Each place of the app has a font of its own ([placeFonts]); false: [menuFont] for all; null: not said yet. */
    val fontsByPlace: Boolean? = null,
    /** The fonts changed by the user, by place (the others are the picked ones); the files of the own ones. */
    val placeFonts: Map<FontPlace, FontChoice> = emptyMap(),
    val placeFontFiles: Map<FontPlace, String> = emptyMap(),
    val menuFont: FontChoice = FontChoice.SYSTEM,
    val menuFontFile: String? = null,
    val lyricsFont: FontChoice = FontChoice.MONO,
    val lyricsFontFile: String? = null,
    val fontScale: Float = 1f,
    val lyricsFontSize: Int = 24,
    val lyricsAlign: LyricsAlign = LyricsAlign.CENTER,
    val lyricsBold: Boolean = true,
    val lyricsWordFill: WordFill = WordFill.SWEEP,
    /**
     * "Letter by letter" with lyrics timed word by word: each word fills for as long as it is sung
     * (a held word slowly, a quick one quickly). Off: the whole line at an even pace.
     */
    val lyricsWordPace: Boolean = true,
    val lyricsAnim: LyricsAnim = LyricsAnim.NORMAL,
    /** The current line is slightly bigger than the others. */
    val lyricsScaleActive: Boolean = true,
    /** A note where only the music plays (intro, breaks between verses). */
    val lyricsPauseMode: PauseNoteMode = PauseNoteMode.FILL,
    val lyricsPass: LyricsPass = LyricsPass.BLUR,
    /**
     * Where the line being sung sits, as a share of the lyrics frame (from the album line at the
     * top to the shift capsule at the bottom): 0 = the middle, −0.4 higher … +0.4 lower.
     */
    val lyricsAnchorShift: Float = 0f,
    /** For the video of the lyrics only: its text size and where its sung line stands (null: as usual). */
    val recordFontSize: Int? = null,
    val recordAnchorShift: Float? = null,
    /** Colour of sung words (null = accent colour). */
    val lyricsSungColor: Long? = null,
    /** Colour of the current line (null = text colour). */
    val lyricsActiveColor: Long? = null,
    /** Favourite lines: how they are marked, in which colour (null = accent), how thick the line is (dp). */
    val lineMarkStyle: LineMarkStyle = LineMarkStyle.UNDERLINE,
    val lineMarkColor: Long? = null,
    val lineMarkThickness: Float = 3f,
    /** Brightness of the other lines, 0.15..0.9. */
    val lyricsInactiveAlpha: Float = 0.55f,
    // ---- menu layout
    val navPosition: NavPosition = NavPosition.RIGHT,
    /** On wide or low windows (tablet, laptop, phone on its side) the panel moves to the side by itself. */
    val navAuto: Boolean = true,
    /** The tab panel in a window twice as wide as tall (2×1). */
    val navWide: WideNav = WideNav.BOTTOM,
    val tabs: List<Tab> = listOf(Tab.SONGS, Tab.ALBUMS, Tab.ARTISTS, Tab.FAVORITES, Tab.PLAYLISTS, Tab.HEAL, Tab.STATS, Tab.ADD, Tab.PROCESSES),
    /** The statistics tab was put on the panel once (for those who had their own set of tabs already). */
    val statsTabAdded: Boolean = true,
    /** The «Добавить» tab was put on the panel once (settings from before it existed get it too). */
    val addTabAdded: Boolean = false,
    /** The short tour was shown (after the first start; "show again" sets it back). */
    val tourShown: Boolean = false,
    /** The "what's new" window seen up to this list ([app.malachite.player.ui.help.WhatsNew.ID]). */
    val whatsNewSeen: Int = 0,
    val showTabLabels: Boolean = true,
    /** The tab panel below/above as a small rounded island, not a strip from edge to edge. */
    val navCompact: Boolean = false,
    /** Size of the tab labels (0.6 … 1.2 of the usual). */
    val tabLabelScale: Float = 1f,
    val navStyle: PartStyle = PartStyle(),
    val miniPlayerStyle: PartStyle = PartStyle(),
    val topBarStyle: PartStyle = PartStyle(),
    val miniPlayerOnTop: Boolean = false,
    /** Holding a finger on the tab panel lifts the pill; it follows the finger to another tab. */
    val tabSlide: Boolean = true,
    /** How long the finger is held before the pill lifts (a shorter touch is a tap). */
    val tabSlideDelayMs: Int = 0,
    /** How the pill glides to a tab. */
    val tabSlideAnim: TabSlideAnim = TabSlideAnim.SPRING,
    /** How the charts of the statistics are drawn. */
    val statsChart: ChartStyle = ChartStyle.BARS,
    /** What healing did last time, remembered (names of [app.malachite.player.heal.HealStep]; empty: the usual set). */
    val healSteps: List<String> = emptyList(),
    val healStepsSongs: List<String> = emptyList(),
    /** New songs in the main folder are healed by themselves once there is internet (see AutoHeal). */
    val autoHealNew: Boolean = true,
    /** Ask the phone for its fastest screen refresh (90 / 120 Hz) while the app is open. */
    val highRefreshRate: Boolean = true,
    val albumSort: AlbumSort = AlbumSort.SIZE,
    val playlistSort: PlaylistSort = PlaylistSort.NAME,
    val artistSort: ArtistSort = ArtistSort.NAME,
    val artistAlbumSort: ArtistAlbumSort = ArtistAlbumSort.NEWEST,
    /** The order and filters of each list (see [ListKind]); the four sorts above are where they started from. */
    val listViews: Map<String, ListView> = emptyMap(),
    /** Lists whose order and filters last only while the app is open ([ListKind.key]); the search by default. */
    val forgetViews: Set<String> = setOf("search"),
    /** After the app was closed: the same tab and screens again, each list scrolled where it was (see Places). */
    val rememberPlaces: Boolean = true,
    /** A copy of every favourite song in the folder «_Избранное» of the main folder, kept in step with the hearts (see FavoritesFolder). */
    val favoritesFolder: Boolean = false,
    /** Other players see those copies too; off: a ".nomedia" keeps them from showing every favourite twice. */
    val favoritesFolderVisible: Boolean = false,
    /** The folder the favourites were last taken to (a document tree: a USB stick, the memory card…); "": none. */
    val favoritesTransferTo: String = "",
    val albumGridColumns: Int = 2,
    // ---- lyrics
    val lyricsAutoSearch: Boolean = true,
    val lyricsRemoveAllParentheses: Boolean = false,
    val lyricsEmbedInFile: Boolean = true,
    val syncReactionMs: Int = 0,
    /** Songs play equally loud, by the loudness healing measured. */
    val levelLoudness: Boolean = true,
    /** "Плавный переход": seconds the end of a song and the start of the next one overlap (0: off). */
    val crossfadeSec: Int = 0,
    /**
     * Interface animations: screens gliding, the tab pill, the song screen sliding up. Off: all of it
     * changes at once (the visualizer and the lyrics keep their own switches).
     */
    val animations: Boolean = true,
    /** Soft shadows (gradients) at the edges of the bars and panels. */
    val gradients: Boolean = true,
    /** Frosted glass: the blurred cover of the song playing behind the whole window, the panels clear layers over it. */
    val blur: Boolean = false,
    /**
     * The colours of the whole app (accent, background, panels) taken from the cover of the song
     * playing, changing softly with it – they then go with the frosted glass. Off until switched on.
     */
    val coverColorsEverywhere: Boolean = false,
    /** Bars that move with the music on the song screen. */
    val visualizer: Boolean = true,
    val visualizerStyle: VisualizerStyle = VisualizerStyle.WAVE,
    val visualizerOrder: VisualizerOrder = VisualizerOrder.FREQUENCY,
    /** How long the visualizer takes to appear when the music starts and to go when it stops (ms). */
    val visualizerFadeMs: Int = 900,
    val visualizerReact: VisualizerReact = VisualizerReact.BALANCED,
    /** The visualizer as it was until the end of December 2026: its own ear and its own movement. */
    val visualizerOld: Boolean = false,
    val visualizerTune: VisualizerTune = VisualizerTune(),
    /** How high the bars go for the same sound (1: as measured). */
    val visualizerSensitivity: Float = 1f,
    /** How fast the bars fall back (1: like a dropped thing; less: slower, more: faster). */
    val visualizerFall: Float = 1f,
    /** The lines of the song in the visualizer's place: their size (1: the usual), how they come, whether their neighbours are seen. */
    val visualizerLyricsSize: Float = 1f,
    val visualizerLyricsCome: LyricsCome = LyricsCome.SCROLL,
    val visualizerLyricsAround: Boolean = true,
    /** What a song without timed lyrics shows in the place of its lines (never [VisualizerStyle.LYRICS]). */
    val visualizerInstead: VisualizerStyle = VisualizerStyle.WAVE,
    /** The loudest moments of a song light the visualizer up (brighter, richer colours, a little bigger). */
    val visualizerFlare: Boolean = true,
    /** How strong that flare is (0.3 … 2.5). */
    val visualizerFlareStrength: Float = 1f,
    val visualizerFlareColor: FlareColor = FlareColor.OPPOSITE,
    val visualizerFlareScale: Boolean = true,
    val visualizerFlareShake: Boolean = false,
    val visualizerFlareGlow: Boolean = true,
    /** How rare the flare is: 0 – often (any rise), 1 – only the very loudest. */
    val visualizerFlareRarity: Float = 0.6f,
    /** How fast it fades again (1: the usual). */
    val visualizerFlareFade: Float = 1f,
    val visualizerShakeAmount: Float = 0.6f,
    val visualizerShakeSpeed: Float = 0.6f,
    val visualizerGlowAmount: Float = 0.7f,
    val tabJelly: JellyStyle = JellyStyle.STRETCH,
    val tabJellyStrength: Float = 1f,
    /** The panel itself gives a little when the pill is pulled or flung. */
    val tabPanelGives: Boolean = true,
    val shimmerSeek: ShimmerMode = ShimmerMode.OFF,
    val shimmerPlay: ShimmerMode = ShimmerMode.OFF,
    /** The artist's name and the heart under the cover (null: as the buttons of the player). */
    val shimmerTitle: ShimmerMode? = null,
    val shimmerTabs: ShimmerMode = ShimmerMode.OFF,
    val shimmerVisualizer: ShimmerMode = ShimmerMode.OFF,
    val greyTint: GreyTint = GreyTint.COLD,
    val visualizerHeightDp: Int = 96,
    /** The DJ mixer in front of the speaker (Equalizer screen) and where its knobs stand. */
    val mixerOn: Boolean = true,
    val mixer: app.malachite.player.playback.MixerKnobs = app.malachite.player.playback.MixerKnobs(),
    /** Songs from the online section that were heard are kept up to this size for playing offline (MB; 0: not kept). */
    val onlineCacheMb: Int = 1024,
    /** Protected data: the password is asked at every start instead of the key being kept on this phone. */
    val askPasswordEveryStart: Boolean = true,
    /** An unfinished manual sync is saved this often while it is being recorded. */
    val syncAutosaveSec: Int = 10,
    /** "♪" lines mark themselves after this many seconds without a press (0: pressed by hand). */
    val syncPauseSec: Int = 4,
    /** The "hold while it is sung" button: width and height (dp; a width larger than the screen fills it) and corners (0…50 %). */
    val syncButtonWidthDp: Int = 150,
    val syncButtonHeightDp: Int = 150,
    val syncButtonCorner: Int = 50,
    // ---- playback
    val speed: Float = 1f,
    val pitchSemitones: Float = 0f,
    val linkPitchToSpeed: Boolean = true,
    val rememberSpeedPerSong: Boolean = true,
    /** Colour the media notification from the cover where the system supports it. */
    val notificationCoverColors: Boolean = true,
    /** The online section (search, listen, download from open catalogues). Off: the player stays offline. */
    val onlineEnabled: Boolean = false,
    // ---- agreement and diagnostics
    /** Version of the user agreement that was accepted (0 = not yet). */
    val termsAccepted: Int = 0,
    /** Write a log file into Download. Off unless the user turns it on. */
    val logEnabled: Boolean = false,
    /** With the log on: also frames per second, late frames, slow work of the main thread, memory. */
    val logDetails: Boolean = false,
    /** Keep the report of a crash and ask at the next start what to do with it. Off unless allowed. */
    val crashReports: Boolean = false,
    val skipSilence: Boolean = false,
    val resumeLastSession: Boolean = true,
    // ---- widgets
    val widget: WidgetSettings = WidgetSettings(),
    // ---- root / Shizuku extras
    val privilegedMode: Privileged.Mode = Privileged.Mode.NONE,
    /** Also look for music in other apps' private folders (Android/data). */
    val scanAppData: Boolean = false,
)

// ---- Which settings change anything with the others as they are: the pages show only those.

/** Colours are taken from the covers somewhere: in the player or in the whole app. */
val AppSettings.coversColour: Boolean get() = coverColorsInPlayer || coverColorsEverywhere

/** The looks made of bands of the sound; the others (the wave itself, the pulse, the lines) have no bands to set. */
val VisualizerStyle.ofBands get() = this != VisualizerStyle.SCOPE && this != VisualizerStyle.PULSE && this != VisualizerStyle.LYRICS

/** The looks that go round: no left and right in them, but a top and a bottom. */
val VisualizerStyle.round get() = this == VisualizerStyle.CIRCLE || this == VisualizerStyle.RING

/** The looks the visualizer may show: the one chosen and, for songs without words, the one instead of the lines. */
val AppSettings.visualizerLooks: List<VisualizerStyle>
    get() = if (!visualizer) emptyList() else if (visualizerStyle == VisualizerStyle.LYRICS) listOf(visualizerStyle, visualizerInstead) else listOf(visualizerStyle)

/** Whether a part flows in colours of its own round the wheel («Поток» is a brush of several, only for the parts that draw with it). */
val ShimmerMode.turns get() = this == ShimmerMode.HARMONY || this == ShimmerMode.RAINBOW

/** A grey cover asks for a tint only where colours are made from its own. */
val AppSettings.greyMatters: Boolean
    get() = coversColour && (
        listOf(shimmerSeek, shimmerPlay, shimmerTitle ?: shimmerPlay, shimmerTabs).any { it.turns } ||
            (visualizer && shimmerVisualizer.turns) ||
            (visualizerLooks.any { it.ofBands } && visualizerFlare && visualizerFlareColor == FlareColor.OPPOSITE && !shimmerVisualizer.turns)
        )

fun AppSettings.layoutOptions() = app.malachite.core.library.LibraryLayout.Options(
    trackNumberPrefix = trackNumberPrefix,
    yearInAlbumFolder = yearInAlbumFolder,
    singlesFolder = singlesFolder.ifBlank { app.malachite.core.library.LibraryLayout.SINGLES },
)

/**
 * Settings live in the app's private storage and are mirrored into
 * `<main>/.malachite/settings.json`, so moving the main folder (zip) to a new phone
 * brings them along.
 */
class SettingsRepository(private val context: Context) {
    private val file = File(context.filesDir, "settings.json")
    // an unknown value (a setting of a newer or older version) takes its default instead of failing the whole file
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true; coerceInputValues = true; isLenient = true }
    private val backup = File(context.filesDir, "settings.backup.json")
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    val value get() = _state.value

    /**
     * The settings as they were left. A file that cannot be read (cut off when the phone died in
     * the middle of writing it) does not mean starting from scratch: the copy of the last file that
     * was read is used, and the unreadable one is kept aside to see what happened.
     */
    private fun load(): AppSettings {
        for (f in listOf(file, backup)) {
            if (!f.isFile) continue
            val read = runCatching { json.decodeFromString(AppSettings.serializer(), f.readText()) }
            read.getOrNull()?.let { ok ->
                if (f == file) runCatching { f.copyTo(backup, overwrite = true) }
                return ok
            }
            android.util.Log.w("Malachite", "settings: ${f.name} is not readable", read.exceptionOrNull())
            if (f == file) runCatching { f.copyTo(File(context.filesDir, "settings.unreadable.json"), overwrite = true) }
        }
        return AppSettings()
    }

    /** A slider changes them many times a second while it is held: the file is written this long after the first change. */
    private val SAVE_AFTER_MS = 300L

    /** The settings still to be written (only the newest: those in between are never needed). */
    private val unsaved = java.util.concurrent.atomic.AtomicReference<AppSettings?>(null)
    private val writer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "malachite-settings").apply { isDaemon = true }
    }

    /**
     * Changes the settings: at once for the app, and into the file on a thread of its own. They were
     * written on the thread that changed them – the main one – and a slider moved in the settings
     * wrote the whole file (and its copy in the main folder) at every step of the finger.
     */
    @Synchronized
    fun update(f: (AppSettings) -> AppSettings) {
        val n = f(_state.value)
        if (n == _state.value) return
        _state.value = n
        if (unsaved.getAndSet(n) == null) writer.schedule(::writeUnsaved, SAVE_AFTER_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun writeUnsaved() {
        val s = unsaved.getAndSet(null) ?: return
        val text = json.encodeToString(AppSettings.serializer(), s)
        runCatching { LibraryStore.writeAtomic(file, text) }
        mirror(s, text)
    }

    /** Waits until the newest settings are in the file (the app is leaving the screen; it may be stopped soon). */
    fun flush() {
        runCatching { writer.submit(Runnable { writeUnsaved() }).get(2, java.util.concurrent.TimeUnit.SECONDS) }
    }

    private fun mirror(s: AppSettings, text: String) {
        if (s.mainFolder.isEmpty()) return
        runCatching {
            val store = LibraryStore(File(s.mainFolder))
            if (store.dataDir.isDirectory) store.saveSettingsJson(text)
        }
    }

    /** Restores settings saved in a main folder that came from another phone. */
    fun restoreFrom(mainFolder: File): Boolean {
        val text = LibraryStore(mainFolder).loadSettingsJson() ?: return false
        val s = runCatching { json.decodeFromString(AppSettings.serializer(), text) }.getOrNull() ?: return false
        // The file lies in the main folder, where other apps can write. What could harm or
        // expose the user is never taken from it: deleting originals, going online, keeping a
        // log, the agreement. Font files count only from the app's own font folder.
        val fonts = File(context.filesDir, "fonts")
        fun ownFont(path: String?) = path?.takeIf { app.malachite.core.fs.PathGuard.inside(fonts, File(it)) && File(it).isFile }
        update { cur ->
            s.copy(
                mainFolder = mainFolder.absolutePath,
                onboardingDone = cur.onboardingDone,
                deleteOriginals = cur.deleteOriginals,
                onlineEnabled = cur.onlineEnabled,
                logEnabled = cur.logEnabled,
                logDetails = cur.logDetails,
                crashReports = cur.crashReports,
                termsAccepted = cur.termsAccepted,
                lyricsFontFile = ownFont(s.lyricsFontFile),
                menuFontFile = ownFont(s.menuFontFile),
                placeFontFiles = s.placeFontFiles.mapNotNull { (k, v) -> ownFont(v)?.let { k to it } }.toMap(),
                widget = s.widget.copy(fontFile = ownFont(s.widget.fontFile)),
            )
        }
        return true
    }
}
