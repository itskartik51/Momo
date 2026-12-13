package com.personal.momo.UI_Screens.Chat.Preference

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.momo.UI_Screens.Chat.ChatMessage
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

data class SearchEvaluationResult(
    val matchingMessageIds: List<String>,
    val initialMatchIndex: Int,
    val fallbackScrollMessageId: String?,
    val isDateSearch: Boolean
)

private sealed class ParsedDateQuery {
    data class ExactDate(val date: LocalDate) : ParsedDateQuery()
    data class MonthYear(val yearMonth: YearMonth) : ParsedDateQuery()
}

object PrefSearchManager {
    private val _openSearchOnLaunchFlow = MutableStateFlow(false)
    val openSearchOnLaunchFlow: StateFlow<Boolean> = _openSearchOnLaunchFlow.asStateFlow()

    private val NumericDmyRegex = Regex("""^(\d{1,2})\s*[/\-.]\s*(\d{1,2})\s*[/\-.]\s*(\d{2}|\d{4})$""")
    private val NumericMyRegex = Regex("""^(\d{1,2})\s*[/\-.]\s*(\d{4})$""")
    private val NumericDmRegex = Regex("""^(\d{1,2})\s*[/\-.]\s*(\d{1,2})$""")
    private val TokenSplitRegex = Regex("""[\s,\-/.]+""")

    private val ShortMonths = listOf(
        "jan", "feb", "mar", "apr", "may", "jun",
        "jul", "aug", "sep", "oct", "nov", "dec"
    )

    private val FullMonths = listOf(
        "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december"
    )

    fun requestOpenSearchOnChatLaunch() {
        _openSearchOnLaunchFlow.value = true
    }

    fun consumeOpenSearchOnLaunch(): Boolean {
        val pending = _openSearchOnLaunchFlow.value
        if (pending) {
            _openSearchOnLaunchFlow.value = false
        }
        return pending
    }

    /**
     * Evaluates both natural date queries (e.g. "13 dev 2026", "16 December 2026",
     * "December 2026", "12/12/2026", "3/12/2026", "3-10-2026") and standard text queries.
     * [reversedMessages] is ordered newest (index 0) to oldest (lastIndex).
     */
    fun evaluateSearch(
        reversedMessages: List<ChatMessage>,
        query: String
    ): SearchEvaluationResult {
        if (query.isEmpty() || reversedMessages.isEmpty()) {
            return SearchEvaluationResult(
                matchingMessageIds = emptyList(),
                initialMatchIndex = 0,
                fallbackScrollMessageId = null,
                isDateSearch = false
            )
        }

        val parsedDate = parseDateQuery(query)
        if (parsedDate != null) {
            val zoneId = ZoneId.systemDefault()
            val matchedIds = ArrayList<String>()

            for (msg in reversedMessages) {
                val msgDate = runCatching {
                    Instant.ofEpochMilli(msg.timestamp).atZone(zoneId).toLocalDate()
                }.getOrNull()

                val matchesDate = when (parsedDate) {
                    is ParsedDateQuery.ExactDate -> msgDate != null && msgDate.isEqual(parsedDate.date)
                    is ParsedDateQuery.MonthYear -> msgDate != null && YearMonth.from(msgDate) == parsedDate.yearMonth
                }
                val matchesLiteralText = msg.text.isNotEmpty() && msg.text.contains(query, ignoreCase = true)

                if (matchesDate || matchesLiteralText) {
                    matchedIds.add(msg.id)
                }
            }

            if (matchedIds.isNotEmpty()) {
                return SearchEvaluationResult(
                    matchingMessageIds = matchedIds,
                    initialMatchIndex = matchedIds.lastIndex,
                    fallbackScrollMessageId = null,
                    isDateSearch = true
                )
            } else {
                val targetStartDate = when (parsedDate) {
                    is ParsedDateQuery.ExactDate -> parsedDate.date
                    is ParsedDateQuery.MonthYear -> parsedDate.yearMonth.atDay(1)
                }
                val targetMillis = targetStartDate.atStartOfDay(zoneId).toInstant().toEpochMilli()

                val nearestMsg = reversedMessages.minByOrNull { abs(it.timestamp - targetMillis) }
                val nearestStartId = if (nearestMsg != null) {
                    val nearestDate = runCatching {
                        Instant.ofEpochMilli(nearestMsg.timestamp).atZone(zoneId).toLocalDate()
                    }.getOrNull()

                    if (nearestDate != null) {
                        reversedMessages.lastOrNull { m ->
                            val d = runCatching {
                                Instant.ofEpochMilli(m.timestamp).atZone(zoneId).toLocalDate()
                            }.getOrNull()
                            d != null && d.isEqual(nearestDate)
                        }?.id ?: nearestMsg.id
                    } else {
                        nearestMsg.id
                    }
                } else null

                return SearchEvaluationResult(
                    matchingMessageIds = emptyList(),
                    initialMatchIndex = 0,
                    fallbackScrollMessageId = nearestStartId,
                    isDateSearch = true
                )
            }
        }

        val textMatches = reversedMessages
            .filter { msg ->
                msg.text.isNotEmpty() && msg.text.contains(query, ignoreCase = true)
            }
            .map { it.id }

        return SearchEvaluationResult(
            matchingMessageIds = textMatches,
            initialMatchIndex = 0,
            fallbackScrollMessageId = null,
            isDateSearch = false
        )
    }

    private fun parseDateQuery(rawQuery: String): ParsedDateQuery? {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return null

        val lower = trimmed.lowercase(Locale.ENGLISH)
        val today = LocalDate.now()

        if (lower == "today") {
            return ParsedDateQuery.ExactDate(today)
        }
        if (lower == "yesterday") {
            return ParsedDateQuery.ExactDate(today.minusDays(1))
        }

        // 1. Numeric Day/Month/Year (middle value is always Month: e.g. 12/12/2026, 3/12/2026, 3-10-2026, 3.12.26)
        NumericDmyRegex.matchEntire(trimmed)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return@let
            val month = match.groupValues[2].toIntOrNull() ?: return@let
            val yearRaw = match.groupValues[3]
            val year = normalizeYear(yearRaw) ?: return@let
            val date = buildSafeDate(year, month, day) ?: return@let
            return ParsedDateQuery.ExactDate(date)
        }

        // 2. Numeric Month/Year (e.g. 12/2026, 03-2026)
        NumericMyRegex.matchEntire(trimmed)?.let { match ->
            val month = match.groupValues[1].toIntOrNull() ?: return@let
            val year = match.groupValues[2].toIntOrNull() ?: return@let
            if (year in 1970..2100 && month in 1..12) {
                val ym = runCatching { YearMonth.of(year, month) }.getOrNull() ?: return@let
                return ParsedDateQuery.MonthYear(ym)
            }
        }

        // 3. Numeric Day/Month without year (second/middle value is Month: e.g. 13/12, 3-10)
        NumericDmRegex.matchEntire(trimmed)?.let { match ->
            val day = match.groupValues[1].toIntOrNull() ?: return@let
            val month = match.groupValues[2].toIntOrNull() ?: return@let
            val date = buildSafeDate(today.year, month, day) ?: return@let
            return ParsedDateQuery.ExactDate(date)
        }

        // 4. Named Month formats (e.g. "13 dev 2026", "16 December 2026", "December 2026", "Dec 16, 2026", "16 Dec")
        val tokens = trimmed.split(TokenSplitRegex).filter { it.isNotEmpty() }
        if (tokens.size == 2) {
            val t0 = tokens[0]
            val t1 = tokens[1]

            // "16 Dec" or "16 December"
            val dayFirst = t0.toIntOrNull()
            val monthSecond = parseMonthToken(t1)
            if (dayFirst != null && monthSecond != null) {
                val date = buildSafeDate(today.year, monthSecond, dayFirst)
                if (date != null) return ParsedDateQuery.ExactDate(date)
            }

            // "December 2026" or "Dec 2026"
            val monthFirst = parseMonthToken(t0)
            if (monthFirst != null && t1.length == 4) {
                val year = t1.toIntOrNull()
                if (year != null && year in 1970..2100) {
                    val ym = runCatching { YearMonth.of(year, monthFirst) }.getOrNull()
                    if (ym != null) return ParsedDateQuery.MonthYear(ym)
                }
            }

            // "December 16" or "Dec 16"
            val daySecond = t1.toIntOrNull()
            if (monthFirst != null && daySecond != null && t1.length <= 2) {
                val date = buildSafeDate(today.year, monthFirst, daySecond)
                if (date != null) return ParsedDateQuery.ExactDate(date)
            }
        } else if (tokens.size == 3) {
            val t0 = tokens[0]
            val t1 = tokens[1]
            val t2 = tokens[2]

            // "16 December 2026" or "13 dev 2026" or "16-Dec-26"
            val dayFirst = t0.toIntOrNull()
            val monthMiddle = parseMonthToken(t1)
            val yearLast = normalizeYear(t2)
            if (dayFirst != null && monthMiddle != null && yearLast != null) {
                val date = buildSafeDate(yearLast, monthMiddle, dayFirst)
                if (date != null) return ParsedDateQuery.ExactDate(date)
            }

            // "December 16 2026" or "Dec 16, 2026"
            val monthFirst = parseMonthToken(t0)
            val dayMiddle = t1.toIntOrNull()
            if (monthFirst != null && dayMiddle != null && yearLast != null) {
                val date = buildSafeDate(yearLast, monthFirst, dayMiddle)
                if (date != null) return ParsedDateQuery.ExactDate(date)
            }
        }

        return null
    }

    private fun normalizeYear(raw: String): Int? {
        val value = raw.toIntOrNull() ?: return null
        return when (raw.length) {
            2 -> if (value <= 79) 2000 + value else 1900 + value
            4 -> if (value in 1970..2100) value else null
            else -> null
        }
    }

    private fun buildSafeDate(year: Int, month: Int, day: Int): LocalDate? {
        if (year !in 1970..2100 || month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    private fun parseMonthToken(rawToken: String): Int? {
        val clean = rawToken.trim().trimEnd(',', '.').lowercase(Locale.ENGLISH)
        if (clean.length < 3 || !clean.all { it.isLetter() }) return null

        if (clean == "sept") return 9

        val exactShortIdx = ShortMonths.indexOf(clean)
        if (exactShortIdx >= 0) return exactShortIdx + 1

        val exactFullIdx = FullMonths.indexOf(clean)
        if (exactFullIdx >= 0) return exactFullIdx + 1

        // Fuzzy 1-character typo tolerance for 3-letter month names (e.g., "dev" -> "dec")
        if (clean.length == 3) {
            val closeShortMatches = ShortMonths.mapIndexedNotNull { idx, abbr ->
                if (hammingDistance(clean, abbr) == 1) idx + 1 else null
            }
            if (closeShortMatches.size == 1) {
                return closeShortMatches.first()
            }
        }

        // Fuzzy 1-character typo tolerance for full month names (e.g., "decembr" -> "december")
        if (clean.length >= 4) {
            val closeFullMatches = FullMonths.mapIndexedNotNull { idx, full ->
                if (levenshteinDistance(clean, full) == 1) idx + 1 else null
            }
            if (closeFullMatches.size == 1) {
                return closeFullMatches.first()
            }
        }

        return null
    }

    private fun hammingDistance(a: String, b: String): Int {
        if (a.length != b.length) return Int.MAX_VALUE
        var diff = 0
        for (i in a.indices) {
            if (a[i] != b[i]) diff++
        }
        return diff
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        if (abs(a.length - b.length) > 1) return 2
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) {
                    prev
                } else {
                    1 + minOf(prev, dp[j], dp[j - 1])
                }
                prev = temp
            }
        }
        return dp[b.length]
    }

    /**
     * Applies high-contrast WhatsApp-style white/black inline highlight
     * over every occurrence of [query] while preserving existing link/phone spans.
     */
    fun applySearchHighlight(
        baseText: AnnotatedString,
        query: String,
        isOutgoing: Boolean,
        isDarkTheme: Boolean
    ): AnnotatedString {
        if (query.isEmpty() || baseText.text.isEmpty()) return baseText

        val raw = baseText.text
        val lowerRaw = raw.lowercase()
        val lowerQuery = query.lowercase()
        val queryLen = lowerQuery.length
        if (queryLen == 0) return baseText

        val highlightBg = when {
            isOutgoing -> Color.White
            isDarkTheme -> Color.White
            else -> Color(0xFF14161D)
        }
        val highlightTextColor = when {
            isOutgoing -> Color(0xFF111318)
            isDarkTheme -> Color(0xFF111318)
            else -> Color.White
        }

        return buildAnnotatedString {
            append(baseText)

            var searchFrom = 0
            while (searchFrom <= lowerRaw.length - queryLen) {
                val foundIndex = lowerRaw.indexOf(lowerQuery, startIndex = searchFrom)
                if (foundIndex < 0) break

                val endIndex = foundIndex + queryLen
                addStyle(
                    style = SpanStyle(
                        background = highlightBg,
                        color = highlightTextColor,
                        fontWeight = FontWeight.SemiBold
                    ),
                    start = foundIndex,
                    end = endIndex
                )
                searchFrom = endIndex
            }
        }
    }
}

@Composable
internal fun ChatSearchTopHeader(
    query: String,
    onQueryChange: (String) -> Unit,
    totalMatches: Int,
    currentMatchIndex: Int,
    onCloseSearch: () -> Unit,
    onNavigateOlder: () -> Unit,
    onNavigateNewer: () -> Unit,
    onSearchImeAction: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val surfaceColor = MaterialTheme.colorScheme.surface
    val isDarkTheme = surfaceColor.luminance() < 0.5f

    val capsuleBgColor = if (isDarkTheme) {
        Color(0xFF222631)
    } else {
        Color(0xFFEEF0F4)
    }
    val iconTint = if (isDarkTheme) {
        Color(0xFFE8EAED)
    } else {
        Color(0xFF1C1E26)
    }
    val placeholderColor = if (isDarkTheme) {
        Color(0xFF8E94A3)
    } else {
        Color(0xFF6B7280)
    }

    val hasOlderMatch = totalMatches > 0 && currentMatchIndex < totalMatches - 1
    val hasNewerMatch = totalMatches > 0 && currentMatchIndex > 0

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = surfaceColor,
        shadowElevation = 1.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(60.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            // Single borderless WhatsApp-style capsule containing Back/Count, Input, Clear & Up/Down
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(capsuleBgColor)
                    .padding(start = 6.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Inside Left: Back Arrow when query is empty -> Match Count when query is typed
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = query.isNotEmpty(),
                        transitionSpec = {
                            fadeIn(animationSpec = tween(140)) togetherWith fadeOut(animationSpec = tween(110))
                        },
                        label = "SearchCapsuleBackOrCount"
                    ) { hasQuery ->
                        if (hasQuery) {
                            Text(
                                text = totalMatches.toString(),
                                fontSize = if (totalMatches >= 100) 13.sp else 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = iconTint,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .bounceClick(scaleDown = 0.94f) {
                                        onCloseSearch()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Close Search",
                                    tint = iconTint,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Inside Center: Borderless Search Input
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search...",
                            fontSize = 15.5.sp,
                            color = placeholderColor,
                            maxLines = 1,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            )
                        )
                    }

                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        textStyle = TextStyle(
                            fontSize = 15.5.sp,
                            color = iconTint,
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                onSearchImeAction()
                            }
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
                    )
                }

                // Inside Right: Clear (×) + Up (⌃) + Down (⌄) inside the same capsule
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = fadeIn(animationSpec = tween(140)) + expandHorizontally(expandFrom = Alignment.End),
                    exit = fadeOut(animationSpec = tween(110)) + shrinkHorizontally(shrinkTowards = Alignment.End)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .bounceClick(scaleDown = 0.94f) {
                                    onQueryChange("")
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear Search",
                                tint = placeholderColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .then(
                                    if (hasOlderMatch) {
                                        Modifier.bounceClick(scaleDown = 0.94f) {
                                            onNavigateOlder()
                                        }
                                    } else {
                                        Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = "Previous Result",
                                tint = if (hasOlderMatch) {
                                    iconTint
                                } else {
                                    iconTint.copy(alpha = 0.28f)
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .then(
                                    if (hasNewerMatch) {
                                        Modifier.bounceClick(scaleDown = 0.94f) {
                                            onNavigateNewer()
                                        }
                                    } else {
                                        Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Next Result",
                                tint = if (hasNewerMatch) {
                                    iconTint
                                } else {
                                    iconTint.copy(alpha = 0.28f)
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
