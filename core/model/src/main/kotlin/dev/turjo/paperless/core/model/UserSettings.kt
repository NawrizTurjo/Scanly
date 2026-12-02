package dev.turjo.paperless.core.model

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class AppLock { OFF, ON_OPEN, AFTER_MINUTES }

enum class AutoCaptureSensitivity { LOW, NORMAL, HIGH }

val AUTO_CAPTURE_DELAYS_MS = listOf(400, 700, 1200)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** One colour as perceptual hue (degrees) and vividness (0 grey .. 100). */
data class ThemeColor(val hue: Float, val vividness: Float)

/** A custom theme: the main colour, plus optional second and third colours (null = derived from the main one). */
data class CustomTheme(
    val main: ThemeColor = ThemeColor(300f, 48f),
    val second: ThemeColor? = null,
    val third: ThemeColor? = null,
)

enum class AccentColor { BLUE, TEAL, GREEN, ORANGE, ROSE, CUSTOM }

enum class OcrLanguage(val code: String) { ENGLISH("eng"), BENGALI("ben"), BOTH("eng+ben") }

val NEW_SCAN_FILTERS = listOf(PageFilter.DOCUMENT, PageFilter.AUTO, PageFilter.ORIGINAL, PageFilter.GRAY, PageFilter.BW)

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val autoNamePattern: String = "Scan {date} {time}",
    val appLock: AppLock = AppLock.OFF,
    val lockAfterMinutes: Int = 5,
    val autoCaptureDelayMs: Int = 700,
    val autoCaptureSensitivity: AutoCaptureSensitivity = AutoCaptureSensitivity.NORMAL,
    val amoledBlack: Boolean = false,
    val accent: AccentColor = AccentColor.BLUE,
    /** Colours of the custom accent (AccentColor.CUSTOM). */
    val customTheme: CustomTheme = CustomTheme(),
    val automaticOcr: Boolean = true,
    /** Automatic recognition waits until the phone is charging. */
    val ocrOnlyWhileCharging: Boolean = false,
    val shrinkOriginalsAfterDays: Int? = null,
    val ocrLanguage: OcrLanguage = OcrLanguage.BOTH,
    val defaultScanFilter: PageFilter = PageFilter.DOCUMENT,
    val defaultScanDeskew: Boolean = true,
    /** Optional glass look on top of the chosen colours. */
    val glass: Boolean = false,
    /** Glass blur radius in dp (0 shows content sharp through the glass). */
    val glassBlur: Float = DEFAULT_GLASS_BLUR,
    /** How strongly glass is frosted with the page colour, 0 (clear) to 1 (solid). */
    val glassFrost: Float = DEFAULT_GLASS_FROST,
)

const val DEFAULT_GLASS_BLUR = 12f
const val DEFAULT_GLASS_FROST = 0.62f
const val MAX_GLASS_BLUR = 32f
const val MIN_GLASS_FROST = 0.35f
const val MAX_GLASS_FROST = 0.95f

private val autoNameDate = DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ROOT)
private val autoNameTime = DateTimeFormatter.ofPattern("HH.mm", Locale.ROOT)

fun formatAutoName(pattern: String, now: LocalDateTime, n: Int): String =
    pattern.replace("{date}", now.format(autoNameDate))
        .replace("{time}", now.format(autoNameTime))
        .replace("{n}", n.toString())
