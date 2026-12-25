package com.aroet.aroscan.core.designsystem.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aroet.aroscan.core.designsystem.theme.LocalAroBrandTheme
import com.aroet.aroscan.core.scanning.BookDetection
import com.aroet.aroscan.feature.scanner.CameraScanMode
import kotlin.math.max
import kotlin.math.min

@Composable
fun AroCameraOverlay(
    scanMode: CameraScanMode = CameraScanMode.SINGLE,
    statusText: String = "Align document within frame",
    detectedCorners: List<Pair<Float, Float>>? = null,
    idCardStep: Int = 1,
    idDocumentCategory: String = "ID Card",
    bookTwoPages: Boolean = true,
    detectedBook: BookDetection? = null,
    countdownSeconds: Int = 0,
    pageAddedCount: Int = 0,
    modifier: Modifier = Modifier
) {
    val activeBrandTheme = LocalAroBrandTheme.current
    val activeThemeColor = activeBrandTheme.secondaryHighlight
    val bookAccent = activeBrandTheme.secondaryHighlight
    val bookAmber = Color(0xFFFFB800)

    val isDocumentScan = scanMode != CameraScanMode.ID_CARDS && 
                         scanMode != CameraScanMode.BOOK && 
                         scanMode != CameraScanMode.SCAN_CODE && 
                         scanMode != CameraScanMode.ID_PHOTO

    val infiniteTransition = rememberInfiniteTransition(label = "cameraOverlayAnimations")

    val laserYRatio by infiniteTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laserYRatio"
    )

    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.40f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasWidth = size.width
            val canvasHeight = size.height

            val (frameWidth, frameHeight, activeColor) = when (scanMode) {
                CameraScanMode.ID_CARDS -> {
                    val w = canvasWidth * 0.85f
                    val h = when (idDocumentCategory) {
                        "Passport" -> min(w * 1.42f, canvasHeight * .86f)
                        "Certificate" -> min(w * 1.42f, canvasHeight * .86f)
                        else -> w / 1.58f
                    }
                    Triple(w, h, activeThemeColor)
                }
                CameraScanMode.BOOK -> {
                    if (!bookTwoPages) {
                        val w = canvasWidth * 0.82f
                        val h = w * 1.32f
                        Triple(w, h, bookAccent)
                    } else {
                        val w = canvasWidth * 0.92f
                        val h = w * 0.70f
                        Triple(w, h, bookAccent)
                    }
                }
                CameraScanMode.SCAN_CODE -> {
                    val w = canvasWidth * 0.68f
                    Triple(w, w, bookAmber)
                }
                CameraScanMode.ID_PHOTO -> {
                    val w = canvasWidth * 0.72f
                    val h = w * 1.35f
                    Triple(w, h, activeThemeColor)
                }
                else -> {
                    val w = canvasWidth * 0.80f
                    val h = w * 1.38f
                    Triple(w, h, activeThemeColor)
                }
            }

            val left = (canvasWidth - frameWidth) / 2f
            val top = (canvasHeight - frameHeight) / 2f - 24.dp.toPx()

            // Subtle dark camera veil background only for specialized viewfinder modes (Book, ID Cards, ID Photo, Scan Code)
            if (!isDocumentScan && scanMode != CameraScanMode.ID_PHOTO) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.64f),
                    size = size
                )
            }

            if (scanMode == CameraScanMode.ID_PHOTO) {
                val x = { fraction: Float -> left + frameWidth * fraction }
                val y = { fraction: Float -> top + frameHeight * fraction }
                // One continuous bust silhouette keeps the head and shoulders
                // visually connected instead of looking like two overlapping icons.
                val portraitGuide = Path().apply {
                    moveTo(x(.50f), y(.055f))
                    cubicTo(x(.355f), y(.055f), x(.275f), y(.17f), x(.275f), y(.315f))
                    cubicTo(x(.275f), y(.415f), x(.305f), y(.485f), x(.365f), y(.535f))
                    cubicTo(x(.385f), y(.565f), x(.405f), y(.59f), x(.405f), y(.625f))
                    lineTo(x(.405f), y(.695f))
                    cubicTo(x(.265f), y(.725f), x(.12f), y(.79f), x(.075f), y(.925f))
                    lineTo(x(.055f), y(.975f))
                    cubicTo(x(.30f), y(1f), x(.70f), y(1f), x(.945f), y(.975f))
                    lineTo(x(.925f), y(.925f))
                    cubicTo(x(.88f), y(.79f), x(.735f), y(.725f), x(.595f), y(.695f))
                    lineTo(x(.595f), y(.625f))
                    cubicTo(x(.595f), y(.59f), x(.615f), y(.565f), x(.635f), y(.535f))
                    cubicTo(x(.695f), y(.485f), x(.725f), y(.415f), x(.725f), y(.315f))
                    cubicTo(x(.725f), y(.17f), x(.645f), y(.055f), x(.50f), y(.055f))
                    close()
                }
                drawPath(portraitGuide, activeColor.copy(alpha = .075f))
                drawPath(
                    portraitGuide,
                    activeColor.copy(alpha = .34f),
                    style = Stroke(width = 5.dp.toPx())
                )
                drawPath(
                    portraitGuide,
                    Color.White.copy(alpha = .96f),
                    style = Stroke(width = 2.dp.toPx())
                )
            } else if (scanMode == CameraScanMode.BOOK) {
                if (!bookTwoPages) {
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(frameWidth, frameHeight),
                        cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                        blendMode = BlendMode.Clear
                    )

                    val single = detectedBook?.singleCorners
                    if (single != null && single.size == 4) {
                        val quadPath = Path().apply {
                            moveTo(single[0].first * canvasWidth, single[0].second * canvasHeight)
                            for (i in 1..3) lineTo(single[i].first * canvasWidth, single[i].second * canvasHeight)
                            close()
                        }
                        drawPath(quadPath, bookAccent.copy(alpha = 0.16f))
                        drawPath(quadPath, bookAccent, style = Stroke(width = 2.5.dp.toPx()))
                    } else {
                        drawRoundRect(
                            color = bookAccent.copy(alpha = 0.80f),
                            topLeft = Offset(left, top),
                            size = Size(frameWidth, frameHeight),
                            cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f)
                            )
                        )
                    }
                } else {
                    val centerX = left + frameWidth / 2f
                    val gap = 4.dp.toPx()
                    val pageWidth = (frameWidth / 2f) - gap

                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(pageWidth, frameHeight),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        blendMode = BlendMode.Clear
                    )
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(centerX + gap, top),
                        size = Size(pageWidth, frameHeight),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        blendMode = BlendMode.Clear
                    )

                    val leftCorners = detectedBook?.leftCorners
                    val rightCorners = detectedBook?.rightCorners

                    if (leftCorners != null && rightCorners != null && leftCorners.size == 4 && rightCorners.size == 4) {
                        val leftPath = Path().apply {
                            moveTo(leftCorners[0].first * canvasWidth, leftCorners[0].second * canvasHeight)
                            for (i in 1..3) lineTo(leftCorners[i].first * canvasWidth, leftCorners[i].second * canvasHeight)
                            close()
                        }
                        val rightPath = Path().apply {
                            moveTo(rightCorners[0].first * canvasWidth, rightCorners[0].second * canvasHeight)
                            for (i in 1..3) lineTo(rightCorners[i].first * canvasWidth, rightCorners[i].second * canvasHeight)
                            close()
                        }

                        drawPath(leftPath, bookAccent.copy(alpha = 0.18f))
                        drawPath(leftPath, bookAccent, style = Stroke(width = 2.5.dp.toPx()))

                        drawPath(rightPath, bookAccent.copy(alpha = 0.18f))
                        drawPath(rightPath, bookAccent, style = Stroke(width = 2.5.dp.toPx()))

                        val spineX = detectedBook.spineX * canvasWidth
                        val spineYTop = min(leftCorners[0].second, rightCorners[0].second) * canvasHeight - 8.dp.toPx()
                        val spineYBottom = max(leftCorners[2].second, rightCorners[2].second) * canvasHeight + 8.dp.toPx()

                        drawLine(
                            color = Color.White.copy(alpha = 0.95f),
                            start = Offset(spineX, spineYTop),
                            end = Offset(spineX, spineYBottom),
                            strokeWidth = 2.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        )
                    } else {
                        drawRoundRect(
                            color = bookAccent.copy(alpha = 0.70f),
                            topLeft = Offset(left, top),
                            size = Size(pageWidth, frameHeight),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                            )
                        )
                        drawRoundRect(
                            color = bookAccent.copy(alpha = 0.70f),
                            topLeft = Offset(centerX + gap, top),
                            size = Size(pageWidth, frameHeight),
                            cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f), 0f)
                            )
                        )

                        drawLine(
                            color = Color.White.copy(alpha = 0.85f),
                            start = Offset(centerX, top - 8.dp.toPx()),
                            end = Offset(centerX, top + frameHeight + 8.dp.toPx()),
                            strokeWidth = 2.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        )
                    }
                }
            } else if (isDocumentScan) {
                val detected = detectedCorners?.takeIf { it.size == 4 }
                if (detected != null) {
                    val detectedPath = Path().apply {
                        moveTo(detected[0].first * canvasWidth, detected[0].second * canvasHeight)
                        for (index in 1 until detected.size) {
                            lineTo(detected[index].first * canvasWidth, detected[index].second * canvasHeight)
                        }
                        close()
                    }
                    drawPath(detectedPath, activeColor.copy(alpha = 0.12f))
                    drawPath(detectedPath, activeColor.copy(alpha = pulseAlpha), style = Stroke(width = 2.5.dp.toPx()))
                    detected.forEach { (x, y) ->
                        drawCircle(activeColor, 6.dp.toPx(), Offset(x * canvasWidth, y * canvasHeight))
                        drawCircle(Color.White, 2.5.dp.toPx(), Offset(x * canvasWidth, y * canvasHeight))
                    }
                }
                // When no document is detected, keep the viewfinder completely clean (no square dashed border)
            } else if (scanMode == CameraScanMode.ID_CARDS) {
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = Offset(left, top),
                    size = Size(frameWidth, frameHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    blendMode = BlendMode.Clear
                )
                val cornerLength = 24.dp.toPx()
                val strokeWidth = 2.5.dp.toPx()
                val white = Color.White.copy(alpha = .96f)
                drawLine(white, Offset(left, top), Offset(left + cornerLength, top), strokeWidth)
                drawLine(white, Offset(left, top), Offset(left, top + cornerLength), strokeWidth)
                drawLine(white, Offset(left + frameWidth, top), Offset(left + frameWidth - cornerLength, top), strokeWidth)
                drawLine(white, Offset(left + frameWidth, top), Offset(left + frameWidth, top + cornerLength), strokeWidth)
                drawLine(white, Offset(left, top + frameHeight), Offset(left + cornerLength, top + frameHeight), strokeWidth)
                drawLine(white, Offset(left, top + frameHeight), Offset(left, top + frameHeight - cornerLength), strokeWidth)
                drawLine(white, Offset(left + frameWidth, top + frameHeight), Offset(left + frameWidth - cornerLength, top + frameHeight), strokeWidth)
                drawLine(white, Offset(left + frameWidth, top + frameHeight), Offset(left + frameWidth, top + frameHeight - cornerLength), strokeWidth)
                if (idDocumentCategory == "Passport") {
                    val silhouette = Path().apply {
                        moveTo(left + frameWidth * .22f, top + frameHeight * .91f)
                        cubicTo(left + frameWidth * .24f, top + frameHeight * .80f, left + frameWidth * .33f, top + frameHeight * .77f, left + frameWidth * .43f, top + frameHeight * .75f)
                        lineTo(left + frameWidth * .43f, top + frameHeight * .69f)
                        cubicTo(left + frameWidth * .35f, top + frameHeight * .63f, left + frameWidth * .36f, top + frameHeight * .54f, left + frameWidth * .50f, top + frameHeight * .54f)
                        cubicTo(left + frameWidth * .64f, top + frameHeight * .54f, left + frameWidth * .65f, top + frameHeight * .63f, left + frameWidth * .57f, top + frameHeight * .69f)
                        lineTo(left + frameWidth * .57f, top + frameHeight * .75f)
                        cubicTo(left + frameWidth * .67f, top + frameHeight * .77f, left + frameWidth * .76f, top + frameHeight * .80f, left + frameWidth * .78f, top + frameHeight * .91f)
                        close()
                    }
                    drawPath(silhouette, Color.White.copy(alpha = .10f))
                    drawPath(silhouette, Color.White.copy(alpha = .72f), style = Stroke(width = 1.5.dp.toPx()))
                    listOf(.64f, .70f, .76f, .82f).forEachIndexed { index, yRatio ->
                        val startX = if (index == 0) .62f else .42f
                        drawLine(
                            Color.White.copy(alpha = .48f),
                            Offset(left + frameWidth * startX, top + frameHeight * yRatio),
                            Offset(left + frameWidth * .86f, top + frameHeight * yRatio),
                            1.5.dp.toPx()
                        )
                    }
                    drawRoundRect(
                        Color.White.copy(alpha = .50f),
                        Offset(left + frameWidth * .17f, top + frameHeight * .91f),
                        Size(frameWidth * .68f, frameHeight * .045f),
                        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    )
                    drawLine(
                        Color.White.copy(alpha = .72f),
                        Offset(left + 8.dp.toPx(), top + frameHeight * .5f),
                        Offset(left + frameWidth - 8.dp.toPx(), top + frameHeight * .5f),
                        1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))
                    )
                }
            } else {
                val detected = detectedCorners?.takeIf { it.size == 4 }
                if (detected != null) {
                    val detectedPath = Path().apply {
                        moveTo(detected[0].first * canvasWidth, detected[0].second * canvasHeight)
                        for (index in 1 until detected.size) {
                            lineTo(detected[index].first * canvasWidth, detected[index].second * canvasHeight)
                        }
                        close()
                    }
                    drawPath(detectedPath, Color.Transparent, blendMode = BlendMode.Clear)
                    drawPath(detectedPath, activeColor.copy(alpha = 0.12f))
                    drawPath(detectedPath, activeColor.copy(alpha = pulseAlpha), style = Stroke(width = 3.dp.toPx()))
                    detected.forEach { (x, y) ->
                        drawCircle(activeColor, 6.dp.toPx(), Offset(x * canvasWidth, y * canvasHeight))
                        drawCircle(Color.White, 2.dp.toPx(), Offset(x * canvasWidth, y * canvasHeight))
                    }
                } else {
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(frameWidth, frameHeight),
                        cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                        blendMode = BlendMode.Clear
                    )

                    drawRoundRect(
                        color = activeColor.copy(alpha = 0.75f),
                        topLeft = Offset(left, top),
                        size = Size(frameWidth, frameHeight),
                        cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f)
                        )
                    )

                    val cornerLength = 26.dp.toPx()
                    val strokeWidth = 3.5.dp.toPx()
                    drawLine(activeColor, Offset(left, top), Offset(left + cornerLength, top), strokeWidth)
                    drawLine(activeColor, Offset(left, top), Offset(left, top + cornerLength), strokeWidth)
                    drawLine(activeColor, Offset(left + frameWidth, top), Offset(left + frameWidth - cornerLength, top), strokeWidth)
                    drawLine(activeColor, Offset(left + frameWidth, top), Offset(left + frameWidth, top + cornerLength), strokeWidth)
                    drawLine(activeColor, Offset(left, top + frameHeight), Offset(left + cornerLength, top + frameHeight), strokeWidth)
                    drawLine(activeColor, Offset(left, top + frameHeight), Offset(left, top + frameHeight + cornerLength), strokeWidth)
                    drawLine(activeColor, Offset(left + frameWidth, top + frameHeight), Offset(left + frameWidth - cornerLength, top + frameHeight), strokeWidth)
                    drawLine(activeColor, Offset(left + frameWidth, top + frameHeight), Offset(left + frameWidth, top + frameHeight + cornerLength), strokeWidth)
                }

                if (scanMode == CameraScanMode.SCAN_CODE || scanMode == CameraScanMode.SMART_ERASE || scanMode == CameraScanMode.EXTRACT_TEXT) {
                    val laserY = top + frameHeight * laserYRatio
                    drawLine(
                        color = activeColor,
                        start = Offset(left + 8.dp.toPx(), laserY),
                        end = Offset(left + frameWidth - 8.dp.toPx(), laserY),
                        strokeWidth = 2.5.dp.toPx()
                    )
                }
            }
        }

        // Highly Polished Page Number Badges ("1" and "2" with modern frosted glass design)
        if (scanMode == CameraScanMode.BOOK) {
            if (bookTwoPages) {
                // Page 1 (Left Page Indicator)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(x = (-90).dp, y = (-24).dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0x99101418))
                            .border(2.dp, Color.White.copy(alpha = 0.90f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "1",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Spacer(Modifier.size(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xB3101418))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "PAGE 1",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }

                // Page 2 (Right Page Indicator)
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(x = 90.dp, y = (-24).dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0x99101418))
                            .border(2.dp, Color.White.copy(alpha = 0.90f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "2",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Spacer(Modifier.size(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xB3101418))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "PAGE 2",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            } else {
                // Single Page Indicator "1"
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset(y = (-24).dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0x99101418))
                            .border(2.dp, Color.White.copy(alpha = 0.90f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "1",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }
            }
        }

        // Live Guidance Status Pill with Pulsing Status Indicator Dot (shown only in special modes like Book or ID Cards)
        if (scanMode == CameraScanMode.SLIDES) {
            val slideDetected = detectedCorners?.size == 4
            AnimatedVisibility(
                visible = !slideDetected,
                enter = fadeIn() + slideInVertically(initialOffsetY = { -it / 2 }),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xAA14181D))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "No slides found · Capture manually",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }

        if (!isDocumentScan) {
            val activeStatus = if (scanMode == CameraScanMode.BOOK) {
                detectedBook?.statusText ?: statusText
            } else if (scanMode == CameraScanMode.ID_CARDS) {
                when (idDocumentCategory) {
                    "Certificate" -> "Rotate your device and fit the document into the borders"
                    "General", "Passport" -> "Fit it into the borders"
                    else -> if (idCardStep == 1) "Front" else "Back"
                }
            } else statusText

            val isReady = if (scanMode == CameraScanMode.BOOK) detectedBook?.isReadyToCapture == true else true

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (scanMode == CameraScanMode.ID_CARDS) 70.dp else 62.dp)
                    .clip(if (scanMode == CameraScanMode.ID_CARDS) RoundedCornerShape(4.dp) else RoundedCornerShape(20.dp))
                    .background(if (scanMode == CameraScanMode.ID_CARDS) Color(0x6612161A) else Color(0xCC12161A))
                    .border(
                        width = if (scanMode == CameraScanMode.ID_CARDS) 0.dp else 1.2.dp,
                        color = if (isReady) bookAccent.copy(alpha = pulseAlpha) else Color.White.copy(alpha = 0.25f),
                        shape = if (scanMode == CameraScanMode.ID_CARDS) RoundedCornerShape(4.dp) else RoundedCornerShape(20.dp)
                    )
                    .padding(horizontal = if (scanMode == CameraScanMode.ID_CARDS) 10.dp else 14.dp, vertical = if (scanMode == CameraScanMode.ID_CARDS) 3.dp else 7.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (scanMode != CameraScanMode.ID_CARDS) Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isReady) bookAccent else bookAmber)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = activeStatus,
                        color = Color.White,
                        fontSize = if (scanMode == CameraScanMode.ID_CARDS) 14.sp else 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Big Animated Countdown Timer (when active)
        AnimatedVisibility(
            visible = countdownSeconds > 0,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xE6101418))
                    .border(2.dp, bookAccent, RoundedCornerShape(24.dp))
                    .padding(horizontal = 32.dp, vertical = 20.dp)
            ) {
                Text(
                    text = "$countdownSeconds",
                    color = Color.White,
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    text = "sec",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "AUTO CAPTURE",
                    color = bookAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp
                )
            }
        }

        // Page Added Transient Notification Badge
        AnimatedVisibility(
            visible = pageAddedCount > 0,
            enter = fadeIn() + scaleIn(),
            exit = fadeOut() + scaleOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = 120.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(bookAccent)
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "+$pageAddedCount Pages Scanned",
                    color = Color.Black,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
