package app.mica

import android.content.Context
import kotlin.math.roundToInt

/** Plain-text appearance only. Authored ASS and bitmap subtitles remain native. */
data class SubtitleStyle(
    val size: Int = 23, val bold: Boolean = true, val outline: Int = 2,
    val shadow: Int = 140, val shadowOffset: Int = 2, val lineSpacing: Int = 100,
    val bottomMargin: Int = 0, val legacyMargin: Int? = null,
    val font: String = "Default", val scale: Int = 100,
    val color: Int = 0xFFFFFF, val background: Boolean = false,
    val backgroundColor: Int = 0, val backgroundOpacity: Int = 128,
    val borderColor: Int = 0, val borderOpacity: Int = 204,
    val encoding: String = "", val compensateNativeInset: Boolean = true, val legacyFontFamily: String? = null,
    val secondaryTop: Boolean = false,
    val secondaryColor: Int = 0x88CCFF,
    val secondaryScale: Int = 90,
) {
    val textScale: Int get() = (scale.coerceIn(50, 300) * size.coerceIn(10, 60) / 23f).roundToInt().coerceIn(10, 500)
    fun toAssDocument(cues: List<PlaybackRules.SubtitleCue>): String {
        val resolved = SubtitleFonts.resolve(font).let { base ->
            legacyFontFamily?.let { base.copy(family = it) } ?: base
        }
        val fontName = resolved.family.ifBlank { "sans-serif" }
        val fontSize = ((size.coerceIn(10, 60) * scale.coerceIn(50, 300)) / 100f).roundToInt().coerceIn(14, 72)
        val boldFlag = if (bold || resolved.forceBold) -1 else 0
        val borderStyle = if (background) 3 else 1
        val outlinePx = outline.coerceIn(0, 6)
        val shadowPx = if (background) 0 else shadowOffset.coerceIn(0, 10)
        val marginV = (bottomMargin.coerceIn(0, 40) * 5 + 24).coerceIn(20, 240)

        fun assColor(rgb: Int, alpha0to255: Int): String {
            // ASS alpha is inverted: 00 = opaque, FF = transparent
            val assAlpha = (255 - alpha0to255.coerceIn(0, 255)) and 0xFF
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            return String.format("&H%02X%02X%02X%02X", assAlpha, b, g, r)
        }

        fun fmtAss(ms: Long): String {
            val t = ms.coerceAtLeast(0L)
            val cs = (t % 1000L) / 10L
            val s = (t / 1000L) % 60L
            val m = (t / 60000L) % 60L
            val h = t / 3600000L
            return String.format("%d:%02d:%02d.%02d", h, m, s, cs)
        }

        val primaryCol = assColor(color, 255)
        val outlineCol = if (background) assColor(backgroundColor, backgroundOpacity) else assColor(borderColor, borderOpacity)
        val backCol = if (background) assColor(backgroundColor, backgroundOpacity) else assColor(0, shadow)

        val sb = StringBuilder()
        sb.append("[Script Info]\nScriptType: v4.00+\nPlayResX: 1280\nPlayResY: 720\nScaledBorderAndShadow: yes\n\n")
        sb.append("[V4+ Styles]\nFormat: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding\n")
        sb.append("Style: Default,$fontName,$fontSize,$primaryCol,$primaryCol,$outlineCol,$backCol,$boldFlag,0,0,0,100,100,0,0,$borderStyle,$outlinePx,$shadowPx,2,24,24,$marginV,1\n\n")
        sb.append("[Events]\nFormat: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n")
        cues.forEach { cue ->
            val cleanText = cue.text.replace("\r", "").replace("\n", "\\N")
            sb.append("Dialogue: 0,${fmtAss(cue.startMs)},${fmtAss(cue.endMs)},Default,,0,0,0,,$cleanText\n")
        }
        return sb.toString()
    }

    fun toBrowserOverlayCss(): String {
        val resolved = SubtitleFonts.resolve(font).let { base ->
            legacyFontFamily?.let { base.copy(family = it) } ?: base
        }
        val fontFamily = resolved.family.ifBlank { "sans-serif" }
        val pxSize = ((size.coerceIn(10, 60) * scale.coerceIn(50, 300)) / 100f * 0.72f).roundToInt().coerceIn(12, 42)
        val weight = if (bold || resolved.forceBold) "700" else "400"
        val lineHeight = (lineSpacing.coerceIn(80, 200) / 100f * 1.25f)
        val bottomPct = (bottomMargin.coerceIn(0, 40) + 10).coerceIn(10, 50)

        fun rgba(rgb: Int, alpha0to255: Int): String {
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            val a = (alpha0to255.coerceIn(0, 255) / 255.0)
            return String.format(java.util.Locale.US, "rgba(%d,%d,%d,%.2f)", r, g, b, a)
        }

        val textColor = rgba(color, 255)
        val outlinePx = outline.coerceIn(0, 6)
        val borderRgba = rgba(borderColor, borderOpacity)
        val shadowOff = shadowOffset.coerceIn(0, 10)
        val shadowRgba = rgba(0, shadow)
        val bgRgba = if (background) rgba(backgroundColor, backgroundOpacity) else "rgba(0,0,0,0.75)"

        val shadows = buildList {
            if (outlinePx > 0) {
                val o = outlinePx
                add("-${o}px -${o}px 0 $borderRgba")
                add("${o}px -${o}px 0 $borderRgba")
                add("-${o}px ${o}px 0 $borderRgba")
                add("${o}px ${o}px 0 $borderRgba")
            }
            if (shadow > 0 && shadowOff > 0) {
                add("${shadowOff}px ${shadowOff}px ${shadowOff + 1}px $shadowRgba")
            }
        }.joinToString(", ").ifEmpty { "none" }

        return """
            ytm-closed-captions-overlay, .ytm-caption-window-container, .caption-window, .caption-visual-line,
            .ytp-caption-window-container, .ytp-caption-segment, .captions-text {
                opacity: 0 !important;
                visibility: hidden !important;
                pointer-events: none !important;
            }
            video::-webkit-media-text-track-container {
                display: none !important;
            }
            #mica-yt-captions {
                position: absolute !important;
                left: 50% !important;
                bottom: $bottomPct% !important;
                transform: translateX(-50%) !important;
                max-width: 92% !important;
                padding: 4px 10px !important;
                border-radius: 6px !important;
                background: $bgRgba !important;
                color: $textColor !important;
                font-family: '$fontFamily', sans-serif !important;
                font-size: ${pxSize}px !important;
                font-weight: $weight !important;
                line-height: ${String.format(java.util.Locale.US, "%.2f", lineHeight)} !important;
                text-shadow: $shadows !important;
                text-align: center !important;
                white-space: pre-line !important;
                pointer-events: none !important;
                z-index: 99999 !important;
            }
        """.trimIndent()
    }

    fun options(): List<String> = renderOptions(SubtitleFonts.resolve(font).let { resolved -> legacyFontFamily?.let { resolved.copy(family=it) } ?: resolved })
    // Geometry is deliberately absent: moving subtitles must not recreate the renderer.
    fun renderOptions(resolved: SubtitleFont): List<String> = listOf(
        "--freetype-rel-fontsize=17", "--sub-text-scale=$textScale",
        if (bold || resolved.forceBold) "--freetype-bold" else "--no-freetype-bold",
        "--freetype-color=${color and 0xFFFFFF}", "--freetype-opacity=255",
        "--freetype-font=${resolved.family.ifEmpty { "sans-serif" }}",
        "--freetype-outline-thickness=${outline.coerceIn(0, 6)}",
        "--freetype-outline-color=${borderColor and 0xFFFFFF}",
        "--freetype-outline-opacity=${borderOpacity.coerceIn(0, 255)}",
        "--freetype-shadow-color=0",
        "--freetype-shadow-opacity=0",
        "--freetype-shadow-distance=0",
        "--freetype-shadow-angle=315",
        "--freetype-background-color=${backgroundColor and 0xFFFFFF}",
        "--freetype-background-opacity=${if (background) backgroundOpacity.coerceIn(0, 255) else 0}",
        "--sub-margin=${legacyMargin?.coerceIn(0, 360) ?: 28}",
        // VLC's subtitle demuxer converts BOM-marked UTF-16 lines to UTF-8 first.
        // Asking subsdec to decode those lines as UTF-16 would decode them twice.
        "--subsdec-encoding=${if (encoding == "UTF-16") "UTF-8" else encoding.takeIf { it in encodings.values } ?: ""}",
    )
    fun save(context: Context) {
        Store.prefs(context).edit().putInt("subtitle_style_version", 6)
            .putBoolean("subtitle_compensate_inset",compensateNativeInset).putString("subtitle_legacy_font_family",legacyFontFamily)
            .putString("subtitle_font", font).putInt("subtitle_size", size.coerceIn(10, 60))
            .putInt("subtitle_scale", scale.coerceIn(50, 300)).putBoolean("subtitle_bold", bold)
            .putInt("subtitle_outline", outline.coerceIn(0, 6)).putInt("subtitle_shadow", shadow.coerceIn(0, 255))
            .putInt("subtitle_shadow_offset", shadowOffset.coerceIn(0, 10))
            .putInt("subtitle_line_spacing", lineSpacing.coerceIn(80, 200))
            .putInt("subtitle_bottom_percent", bottomMargin.coerceIn(0, 40))
            .putInt("subtitle_legacy_margin", legacyMargin ?: -1)
            .putInt("subtitle_color", color and 0xFFFFFF).putBoolean("subtitle_background", background)
            .putInt("subtitle_background_color", backgroundColor and 0xFFFFFF)
            .putInt("subtitle_background_opacity", backgroundOpacity.coerceIn(0, 255))
            .putInt("subtitle_border_color", borderColor and 0xFFFFFF)
            .putInt("subtitle_border_opacity", borderOpacity.coerceIn(0, 255))
            .putString("subtitle_encoding", encoding.takeIf { it in encodings.values } ?: "")
            .putBoolean("subtitle_secondary_top", secondaryTop)
            .putInt("subtitle_secondary_color", secondaryColor and 0xFFFFFF)
            .putInt("subtitle_secondary_scale", secondaryScale.coerceIn(50, 150))
            .apply()
    }
    companion object {
        data class NamedPreset(val name: String, val style: SubtitleStyle, val builtIn: Boolean = false)

        val quickPresets = listOf(
            NamedPreset(
                "Cinema",
                SubtitleStyle(size = 24, bold = true, outline = 2, shadow = 160, color = 0xFFFFFF, bottomMargin = 4),
                builtIn = true,
            ),
            NamedPreset(
                "Anime",
                SubtitleStyle(size = 23, bold = true, outline = 3, shadow = 180, color = 0xFFFFFF, secondaryTop = true, secondaryColor = 0x66D8F3, secondaryScale = 88),
                builtIn = true,
            ),
            NamedPreset(
                "High Contrast",
                SubtitleStyle(size = 25, bold = true, outline = 3, shadow = 200, color = 0xFFFF00, background = true, backgroundColor = 0x000000, backgroundOpacity = 178),
                builtIn = true,
            ),
            NamedPreset(
                "Minimal",
                SubtitleStyle(size = 20, bold = false, outline = 1, shadow = 110, color = 0xFFFFFF, bottomMargin = 2, secondaryColor = 0x88CCFF, secondaryScale = 85),
                builtIn = true,
            ),
        )

        private fun encodePresetLine(name: String, s: SubtitleStyle): String {
            val safeName = name.replace("|", " ").replace("\n", " ").trim()
            return listOf(
                safeName, s.size, s.bold, s.outline, s.shadow, s.shadowOffset, s.lineSpacing,
                s.bottomMargin, s.font.replace("|", " "), s.scale, s.color, s.background,
                s.backgroundColor, s.backgroundOpacity, s.borderColor, s.borderOpacity,
                s.secondaryTop, s.secondaryColor, s.secondaryScale,
            ).joinToString("|")
        }

        private fun decodePresetLine(line: String): NamedPreset? {
            val p = line.split("|")
            if (p.size < 19) return null
            val name = p[0].trim().takeIf { it.isNotEmpty() } ?: return null
            return NamedPreset(
                name = name,
                style = SubtitleStyle(
                    size = p[1].toIntOrNull()?.coerceIn(10, 60) ?: 23,
                    bold = p[2].toBooleanStrictOrNull() ?: true,
                    outline = p[3].toIntOrNull()?.coerceIn(0, 6) ?: 2,
                    shadow = p[4].toIntOrNull()?.coerceIn(0, 255) ?: 140,
                    shadowOffset = p[5].toIntOrNull()?.coerceIn(0, 10) ?: 2,
                    lineSpacing = p[6].toIntOrNull()?.coerceIn(80, 200) ?: 100,
                    bottomMargin = p[7].toIntOrNull()?.coerceIn(0, 40) ?: 0,
                    font = p[8].ifBlank { "Default" },
                    scale = p[9].toIntOrNull()?.coerceIn(50, 300) ?: 100,
                    color = p[10].toIntOrNull() ?: 0xFFFFFF,
                    background = p[11].toBooleanStrictOrNull() ?: false,
                    backgroundColor = p[12].toIntOrNull() ?: 0,
                    backgroundOpacity = p[13].toIntOrNull()?.coerceIn(0, 255) ?: 128,
                    borderColor = p[14].toIntOrNull() ?: 0,
                    borderOpacity = p[15].toIntOrNull()?.coerceIn(0, 255) ?: 204,
                    secondaryTop = p[16].toBooleanStrictOrNull() ?: false,
                    secondaryColor = p[17].toIntOrNull() ?: 0x88CCFF,
                    secondaryScale = p[18].toIntOrNull()?.coerceIn(50, 150) ?: 90,
                ),
                builtIn = false,
            )
        }

        fun bookmarkedPresets(context: Context): List<NamedPreset> {
            val raw = Store.prefs(context).getString("subtitle_bookmarked_presets_v1", "") ?: return emptyList()
            return raw.lineSequence().mapNotNull(::decodePresetLine).toList()
        }

        fun saveBookmarkedPreset(context: Context, name: String, style: SubtitleStyle): List<NamedPreset> {
            val cleanName = name.replace("|", " ").replace("\n", " ").trim().ifBlank { "Custom" }
            val existing = bookmarkedPresets(context).filterNot { it.name.equals(cleanName, ignoreCase = true) }
            val updated = (listOf(NamedPreset(cleanName, style, builtIn = false)) + existing).take(12)
            Store.prefs(context).edit().putString(
                "subtitle_bookmarked_presets_v1",
                updated.joinToString("\n") { encodePresetLine(it.name, it.style) },
            ).apply()
            return updated
        }

        fun deleteBookmarkedPreset(context: Context, name: String): List<NamedPreset> {
            val updated = bookmarkedPresets(context).filterNot { it.name.equals(name.trim(), ignoreCase = true) }
            Store.prefs(context).edit().putString(
                "subtitle_bookmarked_presets_v1",
                updated.joinToString("\n") { encodePresetLine(it.name, it.style) },
            ).apply()
            return updated
        }

        val encodings = linkedMapOf("Auto" to "", "UTF-8" to "UTF-8", "UTF-16" to "UTF-16",
            "Western (Windows-1252)" to "Windows-1252", "Central European (Windows-1250)" to "Windows-1250",
            "Cyrillic (Windows-1251)" to "Windows-1251", "Greek (Windows-1253)" to "Windows-1253",
            "Turkish (Windows-1254)" to "Windows-1254", "Arabic (Windows-1256)" to "Windows-1256",
            "Western (ISO-8859-15)" to "ISO-8859-15")
        fun migrateV4(size: Int, bold: Boolean, outline: Int, shadow: Int, bottom: Int,
                      legacy: Int?, font: String): SubtitleStyle {
            if (size == 2 && bold && outline == 1 && shadow == 64 && bottom == 6 && legacy == null)
                return SubtitleStyle(font = font)
            val rel = (if (legacy == null) intArrayOf(24,22,20,16,12) else intArrayOf(20,18,16,12,6))[size.coerceIn(0,4)]
            return SubtitleStyle(bold=bold, outline=outline.coerceIn(0,6), shadow=shadow.coerceIn(0,255),
                bottomMargin=bottom.coerceIn(0,40), legacyMargin=legacy, font=font,
                scale=(1700f/rel).roundToInt(), borderOpacity=220,compensateNativeInset=false)
        }
        fun migrated(size: Int, bold: Boolean, outline: Int, shadow: Int, margin: Int): SubtitleStyle =
            if (size == 2 && bold && outline == 4 && shadow == 128 && margin == 320) SubtitleStyle()
            else migrateV4(size,bold,outline,shadow,6,margin,"Default")
        fun load(context: Context): SubtitleStyle {
            val p = Store.prefs(context)
            val version = p.getInt("subtitle_style_version",0)
            val font = p.getString("subtitle_font", "Default") ?: "Default"
            if (version < 5) {
                val result = when {
                    !p.contains("subtitle_size") -> SubtitleStyle()
                    version < 3 -> migrated(p.getInt("subtitle_size",2),p.getBoolean("subtitle_bold",true),
                        p.getInt("subtitle_outline",4),p.getInt("subtitle_shadow",128),p.getInt("subtitle_margin",320)).copy(font=font)
                    else -> migrateV4(p.getInt("subtitle_size",2),p.getBoolean("subtitle_bold",true),
                        p.getInt("subtitle_outline",1),p.getInt("subtitle_shadow",64),p.getInt("subtitle_bottom_percent",6),
                        p.getInt("subtitle_legacy_margin",-1).takeIf {it>=0},font)
                }
                val preserved = if (!result.compensateNativeInset && font == "Roboto")
                    result.copy(legacyFontFamily=SubtitleFonts.legacyRobotoFamily()) else result
                preserved.save(context)
                return preserved
            }
            return SubtitleStyle(size=p.getInt("subtitle_size",23).coerceIn(10,60),bold=p.getBoolean("subtitle_bold",true),
                outline=p.getInt("subtitle_outline",2).coerceIn(0,6),shadow=p.getInt("subtitle_shadow",140).coerceIn(0,255),
                shadowOffset=p.getInt("subtitle_shadow_offset",2).coerceIn(0,10),
                lineSpacing=p.getInt("subtitle_line_spacing",100).coerceIn(80,200),
                bottomMargin=p.getInt("subtitle_bottom_percent",0).coerceIn(0,40),
                legacyMargin=p.getInt("subtitle_legacy_margin",-1).takeIf {it>=0},font=font,
                scale=p.getInt("subtitle_scale",100).coerceIn(50,300),color=p.getInt("subtitle_color",0xFFFFFF),
                background=p.getBoolean("subtitle_background",false), backgroundColor=p.getInt("subtitle_background_color",0),
                backgroundOpacity=p.getInt("subtitle_background_opacity",128),borderColor=p.getInt("subtitle_border_color",0),
                borderOpacity=p.getInt("subtitle_border_opacity",204),encoding=p.getString("subtitle_encoding","") ?: "",
                compensateNativeInset=p.getBoolean("subtitle_compensate_inset",true),
                legacyFontFamily=p.getString("subtitle_legacy_font_family",null),
                secondaryTop=p.getBoolean("subtitle_secondary_top",false),
                secondaryColor=p.getInt("subtitle_secondary_color",0x88CCFF),
                secondaryScale=p.getInt("subtitle_secondary_scale",90).coerceIn(50,150))
        }
    }
}
