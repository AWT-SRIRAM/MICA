package app.mica

import java.util.Locale
import kotlin.math.max

/**
 * Autonomous Subtitle Timing & Balancing Engine.
 * Faithfully ports the SRM_AUTOSUB_BOT (bot_CB.py / bot_KG.py) timing algorithms,
 * linguistic line balancing, oversized-word splitting, and CPS extension rules.
 */
object AutoSubEngine {

    const val MAX_CHARS_PER_LINE: Int = 42
    const val MAX_CHARS_PER_LINE_TAMIL: Int = 34
    const val MAX_CHARS_PER_LINE_CJK: Int = 18
    const val MAX_CPS: Double = 20.0
    const val CPS_EXTENSION_LIMIT: Double = 1.5
    const val MIN_DURATION: Double = 0.833
    const val MAX_DURATION: Double = 7.0
    const val MAX_CONTINUOUS_DURATION: Double = 5.0 // cap unpunctuated continuous speech
    const val FRAME_GAP: Double = 0.083     // ~2-frame (83ms) Netflix TTSG min gap
    const val MAX_SILENCE_GAP: Double = 0.55 // 550ms gap triggers block break
    const val SUBTITLE_OFFSET: Double = 0.0
    const val END_PADDING: Double = 0.15

    private val HALLUCINATION_PATTERNS = listOf(
        Regex("^(?:the end\\.?\\s*)+$", RegexOption.IGNORE_CASE),
        Regex("^thank you for watching\\.?$", RegexOption.IGNORE_CASE),
        Regex("^thanks for watching\\.?$", RegexOption.IGNORE_CASE),
        Regex("^subscribe\\.?$", RegexOption.IGNORE_CASE),
        Regex("^[A-Za-z]*([A-Za-z])\\1{3,}[!?]*$"),
        Regex("ご\\s*視\\s*聴\\s*あ\\s*り\\s*が\\s*と\\s*う\\s*ご\\s*ざ\\s*い\\s*ま\\s*し\\s*た"),
        Regex("^(?:ah|oh|ha|uh|eh|hm|gah|ugh|agh|nngh)[!?.…,\\s]*(?:\\b(?:ah|oh|ha|uh|eh|hm|gah|ugh|agh|nngh)[!?.…,\\s]*){2,}$", RegexOption.IGNORE_CASE),
        Regex("^[.,!?\\-\\s]+$"),
    )
    private val REPETITION_LOOP_REGEX = Regex("\\b(\\w+(?:\\s+\\w+){0,3})\\b(?:\\s+\\1){2,}", RegexOption.IGNORE_CASE)

    fun isHallucinatedText(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return true
        if (REPETITION_LOOP_REGEX.containsMatchIn(cleaned)) return true
        return HALLUCINATION_PATTERNS.any { it.containsMatchIn(cleaned) }
    }

    data class WordInfo(
        val word: String,
        val start: Double,
        val end: Double
    )

    data class SubtitleBlock(
        val start: Double,
        val end: Double,
        val text: String
    )

    private val CONJUNCTIONS = setOf(
        "and", "but", "or", "because", "so", "that", "which", "who",
        "when", "while", "if", "for", "to", "in", "on", "at", "with"
    )

    private val WEAK_WORDS = setOf(
        "a", "an", "the", "my", "your", "his", "her", "to", "of",
        "in", "on", "at", "for", "is", "are", "was", "were", "and", "but", "or", "i"
    )

    /**
     * Splits an oversized word into hyphenated chunks of at most maxLen characters each.
     * Apportions timing proportionally to character span within the actual word window.
     */
    fun splitOversizedWord(word: String, wordStart: Double, wordEnd: Double, maxLen: Int = MAX_CHARS_PER_LINE): List<WordInfo> {
        val totalLen = word.length
        if (totalLen <= maxLen) {
            return listOf(WordInfo(word, wordStart, wordEnd))
        }

        val duration = max(wordEnd - wordStart, 0.001)
        val parts = mutableListOf<WordInfo>()
        var pos = 0

        while (totalLen - pos > maxLen) {
            val chunkLen = maxLen - 1 // reserve 1 char for the hyphen
            val chunkText = word.substring(pos, pos + chunkLen) + "-"
            val fracStart = pos.toDouble() / totalLen
            val fracEnd = (pos + chunkLen).toDouble() / totalLen
            val chunkStart = wordStart + duration * fracStart
            val chunkEnd = wordStart + duration * fracEnd
            parts.add(WordInfo(chunkText, chunkStart, chunkEnd))
            pos += chunkLen
        }

        // Final remaining chunk (unhyphenated)
        val finalChunk = word.substring(pos)
        val fracStart = pos.toDouble() / totalLen
        val chunkStart = wordStart + duration * fracStart
        parts.add(WordInfo(finalChunk, chunkStart, wordEnd))

        return parts
    }

    /**
     * Determines the optimal split index between lines for balanced readability.
     * Priority order:
     * 1. Sentence-ending punctuation (. ? !) with remainder >= 3 words
     * 2. Comma/semicolon with remainder >= 3 words
     * 3. Conjunctions with both sides >= 2 words
     * 4. Weak-word avoidance + best character balance
     * 5. Midpoint fallback
     */
    fun findBestSplit(words: List<String>, maxCharsPerLine: Int = MAX_CHARS_PER_LINE): Int {
        val totalWords = words.size
        if (totalWords <= 2) return 1

        data class SplitCand(val idx: Int, val l1: String, val l2: String)
        val validSplits = mutableListOf<SplitCand>()
        for (i in 1 until totalWords) {
            val l1 = words.subList(0, i).joinToString(" ")
            val l2 = words.subList(i, totalWords).joinToString(" ")
            if (l1.length <= maxCharsPerLine && l2.length <= maxCharsPerLine) {
                validSplits.add(SplitCand(i, l1, l2))
            }
        }

        if (validSplits.isEmpty()) {
            var bestI = 1
            for (i in 1 until totalWords) {
                if (words.subList(0, i).joinToString(" ").length <= maxCharsPerLine) bestI = i
                else break
            }
            return bestI
        }

        fun pickBalanced(list: List<SplitCand>): SplitCand =
            list.minWithOrNull(
                compareBy<SplitCand>(
                    { kotlin.math.abs(it.l1.length - it.l2.length) },
                    // Netflix TTSG bottom-heavy pyramid preference
                    { if (it.l1.length <= it.l2.length) 0 else 1 },
                )
            ) ?: list.first()

        // Tier 1: Sentence-ending punctuation
        val p1 = validSplits.filter { it.l1.lastOrNull() in setOf('.', '!', '?') }
        if (p1.isNotEmpty()) return pickBalanced(p1).idx

        // Tier 2: Comma or semicolon
        val p2 = validSplits.filter { it.l1.lastOrNull() in setOf(',', ';') }
        if (p2.isNotEmpty()) return pickBalanced(p2).idx

        // Tier 3: Conjunction/preposition at start of line 2
        val p3 = validSplits.filter {
            words[it.idx].lowercase(Locale.ROOT).trim('.', ',', ';', '!', '?') in CONJUNCTIONS
        }
        if (p3.isNotEmpty()) return pickBalanced(p3).idx

        // Tier 4: Avoid weak trailing words on line 1
        val p4 = validSplits.filter {
            words[it.idx - 1].lowercase(Locale.ROOT).trim('.', ',', ';', '!', '?') !in WEAK_WORDS
        }
        if (p4.isNotEmpty()) return pickBalanced(p4).idx

        // Tier 5: Balanced length
        return pickBalanced(validSplits).idx
    }

    /**
     * Groups word-level timestamps into balanced 1- or 2-line subtitle blocks.
     */
    fun createBalancedSrtBlocks(
        words: List<WordInfo>,
        maxCharsPerLine: Int = MAX_CHARS_PER_LINE,
        maxSilenceGap: Double = MAX_SILENCE_GAP
    ): List<SubtitleBlock> {
        val blocks = mutableListOf<SubtitleBlock>()
        var currentWords = mutableListOf<String>()
        var currentLen = 0
        var startTime: Double? = null
        var lastWordEnd = 0.0

        for (idx in words.indices) {
            val wordInfoRaw = words[idx]
            val rawWord = wordInfoRaw.word.trim()
            if (rawWord.isEmpty()) continue
            val rawDur = wordInfoRaw.end - wordInfoRaw.start
            // When Whisper stretches a word across leading silence (e.g. 0.0s -> 3.9s), anchor near word end
            val clampedStart = if (rawDur > 1.8) {
                val nextStart = words.getOrNull(idx + 1)?.start ?: wordInfoRaw.end
                max(wordInfoRaw.start, kotlin.math.min(wordInfoRaw.end - 0.55, nextStart - 0.55))
            } else {
                wordInfoRaw.start
            }
            val wordInfo = wordInfoRaw.copy(start = clampedStart.coerceAtLeast(0.0))

            // Silence gap: flush only on long pauses (>1.2s) or after a meaningful clause (>=12 chars)
            val gap = if (lastWordEnd > 0.0) wordInfo.start - lastWordEnd else 0.0
            val shouldFlushOnGap = gap > 1.2 || (gap > maxSilenceGap && currentLen >= 12)
            if (shouldFlushOnGap) {
                if (currentWords.isNotEmpty() && startTime != null) {
                    val textOut = currentWords.joinToString(" ")
                    if (!isHallucinatedText(textOut)) {
                        blocks.add(SubtitleBlock(startTime, lastWordEnd, textOut))
                    }
                    currentWords = mutableListOf()
                    currentLen = 0
                    startTime = null
                }
            }

            if (startTime == null) {
                startTime = wordInfo.start
            }

            // Oversized word handling
            if (rawWord.length > maxCharsPerLine) {
                val chunks = splitOversizedWord(rawWord, wordInfo.start, wordInfo.end, maxCharsPerLine)
                if (currentWords.isNotEmpty()) {
                    blocks.add(SubtitleBlock(startTime, lastWordEnd, currentWords.joinToString(" ")))
                    currentWords = mutableListOf()
                    currentLen = 0
                }

                for (idx in 0 until chunks.size - 1) {
                    val chunk = chunks[idx]
                    blocks.add(SubtitleBlock(chunk.start, chunk.end, chunk.word))
                }

                val lastChunk = chunks.last()
                startTime = lastChunk.start
                currentWords = mutableListOf(lastChunk.word)
                currentLen = lastChunk.word.length
                lastWordEnd = lastChunk.end
                continue
            }

            val wordLen = rawWord.length
            val projectedLen = currentLen + wordLen + 1
            val softCharLimit = minOf(72, maxCharsPerLine * 2)
            val durationExceeded = startTime != null && (wordInfo.end - startTime) > MAX_CONTINUOUS_DURATION
            val prevWord = currentWords.lastOrNull().orEmpty()
            val softClauseSplit = currentLen >= 38 && (
                prevWord.endsWith(',') || prevWord.endsWith(';') ||
                    rawWord.lowercase(Locale.ROOT) in setOf("and", "but", "or", "so", "because", "when", "while", "if")
                )
            if (currentWords.isNotEmpty() && (projectedLen > softCharLimit || durationExceeded || softClauseSplit)) {
                val splitIdx = findBestSplit(currentWords, maxCharsPerLine)
                val firstLine = currentWords.subList(0, splitIdx).joinToString(" ")
                val secondLine = currentWords.subList(splitIdx, currentWords.size).joinToString(" ")

                val finalText = if (secondLine.isNotEmpty()) "$firstLine\n$secondLine" else firstLine
                if (!isHallucinatedText(finalText)) {
                    blocks.add(SubtitleBlock(startTime!!, lastWordEnd, finalText))
                }

                currentWords = mutableListOf(rawWord)
                currentLen = wordLen
                startTime = wordInfo.start
                lastWordEnd = wordInfo.end
            } else {
                currentWords.add(rawWord)
                currentLen += wordLen + (if (currentWords.size > 1) 1 else 0)
                lastWordEnd = wordInfo.end

                // Flush cleanly at sentence boundaries so dialogue cues stay locked to phrasing
                val endsSentence = rawWord.endsWith('.') || rawWord.endsWith('?') || rawWord.endsWith('!') ||
                    rawWord.endsWith('。') || rawWord.endsWith('？') || rawWord.endsWith('！')
                if (endsSentence && currentLen >= 20 && startTime != null) {
                    val textOut = if (currentLen > maxCharsPerLine && currentWords.size > 2) {
                        val splitIdx = findBestSplit(currentWords, maxCharsPerLine)
                        val l1 = currentWords.subList(0, splitIdx).joinToString(" ")
                        val l2 = currentWords.subList(splitIdx, currentWords.size).joinToString(" ")
                        if (l2.isNotEmpty()) "$l1\n$l2" else l1
                    } else {
                        currentWords.joinToString(" ")
                    }
                    if (!isHallucinatedText(textOut)) {
                        blocks.add(SubtitleBlock(startTime, lastWordEnd, textOut))
                    }
                    currentWords = mutableListOf()
                    currentLen = 0
                    startTime = null
                }
            }
        }

        if (currentWords.isNotEmpty() && startTime != null) {
            val textOut = if (currentLen > maxCharsPerLine && currentWords.size > 2) {
                val splitIdx = findBestSplit(currentWords, maxCharsPerLine)
                val l1 = currentWords.subList(0, splitIdx).joinToString(" ")
                val l2 = currentWords.subList(splitIdx, currentWords.size).joinToString(" ")
                if (l2.isNotEmpty()) "$l1\n$l2" else l1
            } else {
                currentWords.joinToString(" ")
            }
            if (!isHallucinatedText(textOut)) {
                blocks.add(SubtitleBlock(startTime, lastWordEnd, textOut))
            }
        }

        return blocks
    }

    /**
     * Applies offset, CPS-based extension, end padding, and min/max duration clamping while keeping
     * every block's start time anchored strictly to actual speech onset (trimming previous tails
     * instead of cascading subsequent dialogue downstream).
     */
    fun applyTimingRules(
        blocks: List<SubtitleBlock>,
        offset: Double = SUBTITLE_OFFSET,
        endPadding: Double = END_PADDING
    ): List<SubtitleBlock> {
        if (blocks.isEmpty()) return emptyList()

        val adjusted = mutableListOf<DoubleArray>() // [start, end]
        val texts = mutableListOf<String>()

        for (b in blocks) {
            val rawText = b.text.trim()
            if (rawText.isEmpty() || isHallucinatedText(rawText)) continue
            val normText = if (rawText.startsWith("- ") && rawText.contains('\n')) {
                rawText
            } else {
                val singleLine = rawText.replace("\n", " ").replace(Regex("\\s{2,}"), " ").trim()
                val words = singleLine.split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (singleLine.length > MAX_CHARS_PER_LINE && words.size > 1) {
                    val sp = findBestSplit(words, MAX_CHARS_PER_LINE)
                    val l1 = words.subList(0, sp).joinToString(" ")
                    val l2 = words.subList(sp, words.size).joinToString(" ")
                    if (l2.isNotEmpty()) "$l1\n$l2" else l1
                } else singleLine
            }

            val s = (b.start + offset).coerceAtLeast(0.0)
            var e = b.end + offset
            var rawDur = e - s
            if (rawDur <= 0.0) {
                rawDur = 0.25
                e = s + rawDur
            }

            // Deduplicate adjacent identical cues (e.g. "I'm not sure what he's doing." repeating 3x)
            val prevIdx = texts.lastIndex
            if (prevIdx >= 0) {
                val prevNorm = texts[prevIdx].replace("\n", " ").replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT)
                val curNorm = normText.replace("\n", " ").replace(Regex("\\s+"), " ").trim().lowercase(Locale.ROOT)
                if (prevNorm == curNorm && (s - adjusted[prevIdx][1]) <= 2.5) {
                    adjusted[prevIdx][1] = minOf(adjusted[prevIdx][0] + MAX_DURATION, max(adjusted[prevIdx][1], e))
                    continue
                }
            }

            // Visible character count (ignoring line breaks)
            val visibleText = normText.replace("\n", " ").trim()
            val charCount = visibleText.length
            val cps = if (rawDur > 0.0) charCount / rawDur else 0.0

            if (cps > MAX_CPS) {
                val idealDuration = charCount / MAX_CPS
                var extension = idealDuration - rawDur
                if (extension > CPS_EXTENSION_LIMIT) {
                    extension = CPS_EXTENSION_LIMIT
                }
                e += extension
            }

            e += endPadding
            val hasCjk = Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff\\uac00-\\ud7af]").containsMatchIn(visibleText)
            if (!hasCjk && visibleText.split(Regex("\\s+")).size < 3 && (e - s) > 2.5) {
                e = s + 1.5
            }
            val dur = e - s
            if (dur < MIN_DURATION) {
                e = s + MIN_DURATION
            }
            if (dur > MAX_DURATION) {
                e = s + MAX_DURATION // hard ceiling wins
            }

            adjusted.add(doubleArrayOf(s, e))
            texts.add(normText)
        }

        // Enforce frame gap by trimming previous block tail rather than pushing currStart forward
        for (i in 1 until adjusted.size) {
            val prevStart = adjusted[i - 1][0]
            var prevEnd = adjusted[i - 1][1]
            var currStart = adjusted[i][0]

            if (currStart < prevStart + FRAME_GAP + 0.12) {
                currStart = prevStart + FRAME_GAP + 0.12
                adjusted[i][0] = currStart
                if (adjusted[i][1] < currStart + 0.20) {
                    adjusted[i][1] = currStart + 0.20
                }
            }

            val maxPrevEnd = currStart - FRAME_GAP
            if (prevEnd > maxPrevEnd) {
                adjusted[i - 1][1] = maxPrevEnd.coerceAtLeast(prevStart + 0.12)
            }
        }

        for (i in adjusted.indices) {
            if (adjusted[i][1] <= adjusted[i][0]) {
                adjusted[i][1] = adjusted[i][0] + 0.25
            }
            if (adjusted[i][1] - adjusted[i][0] > MAX_DURATION) {
                adjusted[i][1] = adjusted[i][0] + MAX_DURATION
            }
        }

        // Trailing-silence CPS extender (up to +0.50s into free silence)
        for (i in adjusted.indices) {
            val s = adjusted[i][0]
            var e = adjusted[i][1]
            val plainLen = texts[i].replace("\n", " ").length
            val neededDur = plainLen / MAX_CPS
            if (neededDur > (e - s)) {
                val nextCap = if (i + 1 < adjusted.size) adjusted[i + 1][0] - FRAME_GAP else e + 0.50
                val hardCap = minOf(e + 0.50, s + MAX_DURATION, nextCap)
                if (hardCap > e) {
                    e = minOf(s + neededDur, hardCap)
                    adjusted[i][1] = e
                }
            }
        }

        val shortFillerRe = Regex("""^(?:h+m+|u+h+|u+m+|a+h+|e+h+|o+h+|m+h+m+)[.!?…]*$""", RegexOption.IGNORE_CASE)
        val result = mutableListOf<SubtitleBlock>()
        for (i in adjusted.indices) {
            val s = adjusted[i][0]
            val e = adjusted[i][1]
            val t = texts[i]
            if ((e - s) < 0.50 && shortFillerRe.matches(t.replace("\n", " ").trim())) {
                continue
            }
            result.add(SubtitleBlock(s, e, t))
        }
        return result
    }

    fun formatTimestampSrt(seconds: Double): String {
        val totalMs = (seconds * 1000).toLong().coerceAtLeast(0)
        val hours = totalMs / 3600000
        val mins = (totalMs % 3600000) / 60000
        val secs = (totalMs % 60000) / 1000
        val ms = totalMs % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, ms)
    }

    fun formatSrt(blocks: List<SubtitleBlock>): String {
        val sb = StringBuilder()
        blocks.forEachIndexed { index, block ->
            sb.append("${index + 1}\n")
            sb.append("${formatTimestampSrt(block.start)} --> ${formatTimestampSrt(block.end)}\n")
            sb.append("${block.text}\n\n")
        }
        return sb.toString().trimEnd() + "\n"
    }

    private const val ASS_HEADER = """[Script Info]
; This is a Sub Station Alpha v4+ script.
; Generated by MICA AutoSub
ScriptType: v4.00+
Collisions: Normal
PlayResX: 1920
PlayResY: 1080
Timer: 100.0000

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Default,Montserrat,68,&H00FFFFFF,&H000000FF,&H00000000,&H64000000,-1,0,0,0,100,100,0,0,1,3,1,2,40,40,45,1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
"""

    fun formatTimestampAss(seconds: Double): String {
        val totalCs = kotlin.math.round(seconds * 100.0).toLong().coerceAtLeast(0L)
        val cs = totalCs % 100
        val totalSecs = totalCs / 100
        val secs = totalSecs % 60
        val totalMins = totalSecs / 60
        val mins = totalMins % 60
        val hours = totalMins / 60
        return String.format(Locale.US, "%d:%02d:%02d.%02d", hours, mins, secs, cs)
    }

    fun formatAss(blocks: List<SubtitleBlock>, statusComment: String? = null): String {
        val header = if (!statusComment.isNullOrBlank()) {
            ASS_HEADER.replace(
                "; Generated by MICA AutoSub",
                "; Generated by MICA AutoSub\n; $statusComment"
            )
        } else {
            ASS_HEADER
        }
        val sb = StringBuilder(header)
        for (block in blocks) {
            val clean = block.text.trim()
            if (clean.isEmpty()) continue
            val sanitized = clean
                .replace("{", "(")
                .replace("}", ")")
                .replace("\r\n", "\\N")
                .replace("\n", "\\N")
            sb.append("Dialogue: 0,")
            sb.append(formatTimestampAss(block.start)).append(",")
            sb.append(formatTimestampAss(block.end)).append(",")
            sb.append("Default,,0,0,0,,").append(sanitized).append("\n")
        }
        return sb.toString()
    }

    /**
     * Converts SubtitleBlocks directly to PlaybackRules.SubtitleCue for instant in-memory playback.
     */
    fun toSubtitleCues(blocks: List<SubtitleBlock>): List<PlaybackRules.SubtitleCue> {
        return blocks.map {
            PlaybackRules.SubtitleCue(
                startMs = (it.start * 1000).toLong(),
                endMs = (it.end * 1000).toLong(),
                text = it.text
            )
        }
    }

    /**
     * SRM_ONLINE_BOT clause-aware merge (<= 1.25s gap) + 5-tier balanced 2-line split
     * for parsed/online subtitle cues.
     */
    fun normalizeSubtitleCues(cues: List<PlaybackRules.SubtitleCue>): List<PlaybackRules.SubtitleCue> {
        if (cues.isEmpty()) return emptyList()
        val sorted = cues
            .filter { it.text.trim().isNotEmpty() && it.endMs > it.startMs }
            .sortedBy { it.startMs }

        val merged = mutableListOf<SubtitleBlock>()
        for (c in sorted) {
            val clean = c.text.replace(Regex("\\s+"), " ").trim()
            val startSec = c.startMs / 1000.0
            val endSec = c.endMs / 1000.0
            val prev = merged.lastOrNull()
            if (prev != null) {
                val gap = startSec - prev.end
                val isSpeakerTurn = clean.startsWith("-") || prev.text.startsWith("-")
                val prevEndsSentence = prev.text.trimEnd('"', '\'').lastOrNull() in setOf('.', '!', '?')
                val combinedLen = prev.text.length + 1 + clean.length
                if (!isSpeakerTurn && !prevEndsSentence && gap <= 1.25 && combinedLen <= 76 && (endSec - prev.start) <= MAX_DURATION) {
                    val mergedText = "${prev.text} $clean"
                    merged[merged.lastIndex] = SubtitleBlock(prev.start, max(prev.end, endSec), mergedText)
                    continue
                }
            }
            merged.add(SubtitleBlock(startSec, endSec, clean))
        }

        val splitBlocks = merged.map { block ->
            val words = block.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val outText = if (block.text.length <= MAX_CHARS_PER_LINE || words.size <= 1) {
                block.text
            } else {
                val idx = findBestSplit(words, MAX_CHARS_PER_LINE)
                val l1 = words.subList(0, idx).joinToString(" ")
                val l2 = words.subList(idx, words.size).joinToString(" ")
                if (l2.isNotEmpty()) "$l1\n$l2" else l1
            }
            SubtitleBlock(block.start, block.end, outText)
        }

        return toSubtitleCues(applyTimingRules(splitBlocks))
    }
}

