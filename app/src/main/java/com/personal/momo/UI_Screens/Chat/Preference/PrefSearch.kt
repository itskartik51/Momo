package com.personal.momo.UI_Screens.Chat.Preference

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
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

object PrefSearchManager {
    private val _openSearchOnLaunchFlow = MutableStateFlow(false)
    val openSearchOnLaunchFlow: StateFlow<Boolean> = _openSearchOnLaunchFlow.asStateFlow()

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
     * Returns matching message IDs ordered from newest (index 0) to oldest,
     * matching the LazyColumn(reverseLayout = true) order.
     */
    fun findMatchingMessageIds(
        reversedMessages: List<ChatMessage>,
        query: String
    ): List<String> {
        if (query.isEmpty()) return emptyList()
        return reversedMessages
            .filter { msg ->
                msg.text.isNotEmpty() && msg.text.contains(query, ignoreCase = true)
            }
            .map { it.id }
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

    val fieldBgColor = if (isDarkTheme) {
        Color(0xFF1C1F2A)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    }
    val fieldBorderColor = if (isDarkTheme) {
        Color(0xFF2B2F3E)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    val hasOlderMatch = totalMatches > 0 && currentMatchIndex < totalMatches - 1
    val hasNewerMatch = totalMatches > 0 && currentMatchIndex > 0

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = surfaceColor,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(60.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left Slot: Back Icon when query is empty -> Match Count when query has 1+ character
            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = query.isNotEmpty(),
                    transitionSpec = {
                        fadeIn(animationSpec = tween(140)) togetherWith fadeOut(animationSpec = tween(110))
                    },
                    label = "SearchBackOrCountTransition"
                ) { hasQuery ->
                    if (hasQuery) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = totalMatches.toString(),
                                fontSize = if (totalMatches >= 100) 13.5.sp else 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .bounceClick(scaleDown = 0.94f) {
                                    onCloseSearch()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close Search",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Center Slot: Search Input Pill
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(fieldBgColor)
                    .border(
                        width = 1.dp,
                        color = fieldBorderColor,
                        shape = RoundedCornerShape(20.dp)
                    )
                    .padding(start = 14.dp, end = if (query.isNotEmpty()) 6.dp else 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search...",
                            fontSize = 15.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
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
                            color = MaterialTheme.colorScheme.onSurface,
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

                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .bounceClick(scaleDown = 0.94f) {
                                onQueryChange("")
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear Search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Right Slot: Up (Older Match) & Down (Newer Match) Navigation Arrows
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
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
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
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
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                        },
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}
