package com.aroet.aroscan.feature.scanner

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class CameraScanMode(val title: String, val isIdCard: Boolean = false) {
    SINGLE("Single"),
    BATCH("Batch"),
    ID_CARDS("ID Cards", isIdCard = true),
    SMART_ERASE("Smart Erase"),
    TRANSLATE("Translate"),
    RESTORE_PHOTO("Restore Photo"),
    BOOK("vFlat"),
    WHITEBOARD("Whiteboard"),
    SCAN_CODE("QR Code"),
    TIMESTAMP("Timestamp"),
    TO_WORD("To Word"),
    TO_EXCEL("To Excel"),
    SIGN("Sign"),
    EXTRACT_TEXT("Extract Text"),
    ID_PHOTO("ID Photo Maker"),
    SLIDES("Slides")
}

@Composable
fun CameraModeSwiper(
    selectedMode: CameraScanMode,
    onModeSelected: (CameraScanMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBrandTheme = com.aroet.aroscan.core.designsystem.theme.LocalAroBrandTheme.current
    val brandAccent = activeBrandTheme.secondaryHighlight
    val visibleModes = remember {
        listOf(
            CameraScanMode.ID_CARDS,
            CameraScanMode.SCAN_CODE,
            CameraScanMode.ID_PHOTO,
            CameraScanMode.BOOK,
            CameraScanMode.SINGLE
        )
    }
    val modeListState = rememberLazyListState()
    LaunchedEffect(selectedMode, visibleModes) {
        val selectedIndex = visibleModes.indexOf(selectedMode)
        if (selectedIndex >= 0 && modeListState.layoutInfo.visibleItemsInfo.none { it.index == selectedIndex }) {
            modeListState.animateScrollToItem(selectedIndex)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black)
            .padding(vertical = 10.dp, horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Horizontally swipeable camera modes
        LazyRow(
            state = modeListState,
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            items(visibleModes) { mode ->
                val isSelected = mode == selectedMode
                val activeColor = brandAccent

                val textColor by animateColorAsState(
                    targetValue = if (isSelected) activeColor else Color.White.copy(alpha = 0.55f),
                    label = "modeTextColor"
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable { onModeSelected(mode) }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(width = 18.dp, height = 2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(activeColor)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                    } else {
                        Spacer(modifier = Modifier.height(5.5.dp))
                    }

                    Text(
                        text = mode.title,
                        color = textColor,
                        fontSize = if (isSelected) 13.5.sp else 12.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}
