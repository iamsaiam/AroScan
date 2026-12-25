package com.aroet.aroscan.feature.idcard

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aroet.aroscan.core.designsystem.components.CameraXPreviewView
import com.aroet.aroscan.core.designsystem.theme.ScannerDarkroomBackground
import com.aroet.aroscan.core.model.IdDocumentType
import com.aroet.aroscan.feature.scanner.CameraModeSwiper
import com.aroet.aroscan.feature.scanner.CameraScanMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdCardLandingScreen(
    onClose: () -> Unit,
    onStartScan: (IdDocumentType) -> Unit,
    onSelectCameraMode: (CameraScanMode) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("scanner_settings", android.content.Context.MODE_PRIVATE) }
    val categories = listOf("General", "ID Card", "Driver License", "Passport", "Bank Card", "Certificate")
    var selectedCategory by remember { mutableStateOf("ID Card") }
    var flashState by remember { mutableIntStateOf(0) }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        cameraGranted = it
    }
    LaunchedEffect(Unit) {
        if (!cameraGranted) cameraPermission.launch(Manifest.permission.CAMERA)
    }

    val currentDocType = when (selectedCategory) {
        "Driver License" -> IdDocumentType.DRIVERS_LICENSE
        "Passport" -> IdDocumentType.PASSPORT
        "Bank Card" -> IdDocumentType.BANK_CARD
        "Certificate" -> IdDocumentType.CERTIFICATE
        else -> IdDocumentType.NATIONAL_ID
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ScannerDarkroomBackground)
    ) {
        if (cameraGranted) {
            CameraXPreviewView(
                flashState = flashState,
                enableEdgeDetection = false,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .58f)))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { flashState = (flashState + 1) % 3 }) {
                        Icon(
                            imageVector = when (flashState) {
                                0 -> Icons.Default.FlashAuto
                                1 -> Icons.Default.FlashOn
                                else -> Icons.Default.FlashOff
                            },
                            contentDescription = "Flash",
                            tint = Color.White
                        )
                    }

                    Box(
                        modifier = Modifier
                            .border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "HD",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Center Dynamic Authentic Sample Graphic (Renders active card/passport/license sample)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Crossfade(targetState = selectedCategory, label = "idCardCategoryPreview") { category ->
                    val previewType = when (category) {
                        "Driver License" -> IdDocumentType.DRIVERS_LICENSE
                        "Passport" -> IdDocumentType.PASSPORT
                        "Bank Card" -> IdDocumentType.BANK_CARD
                        "Certificate" -> IdDocumentType.CERTIFICATE
                        else -> IdDocumentType.NATIONAL_ID
                    }
                    AuthenticA4SamplePreview(
                        docType = previewType,
                        category = category,
                        modifier = Modifier.fillMaxWidth(.48f)
                    )
                }
            }

            // Subtitle Description Text
            Text(
                text = "Create and share ID copies for various situations, including banking, administration, and more.",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = 12.5.sp,
                textAlign = TextAlign.Start,
                lineHeight = 17.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 6.dp)
            )

            // Category Chips Row - Clicking switches sample preview dynamically!
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 10.dp)
            ) {
                items(categories) { category ->
                    val isSelected = category == selectedCategory
                    val chipBackground by animateColorAsState(
                        targetValue = if (isSelected) Color.White else Color.White.copy(alpha = .12f),
                        label = "idCardCategoryChip"
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(chipBackground)
                            .border(1.dp, Color.White.copy(alpha = if (isSelected) .9f else .12f), RoundedCornerShape(8.dp))
                            .clickable { selectedCategory = category }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = category,
                            color = if (isSelected) Color.Black else Color.White,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }

            val activeBrandTheme = com.aroet.aroscan.core.designsystem.theme.LocalAroBrandTheme.current
            val brandAccent = activeBrandTheme.secondaryHighlight
            val buttonTextColor = if (activeBrandTheme == com.aroet.aroscan.core.designsystem.theme.AroBrandTheme.TITANIUM_MINIMAL) Color.Black else Color.White

            // Primary CTA "Make it now" Active Theme Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Button(
                    onClick = {
                        preferences.edit().putString("id_document_category", selectedCategory).apply()
                        onStartScan(currentDocType)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = brandAccent,
                        contentColor = buttonTextColor
                    )
                ) {
                    Text(
                        text = "Make it now",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Keep the camera mode row anchored at the bottom while preserving
            // the category picker and primary action positions above it.
            Spacer(modifier = Modifier.height(172.dp))

            // Bottom Horizontal Swiper Mode Selector (Fixed "All Features" on left, ALL 21 modes swipeable on right!)
            CameraModeSwiper(
                selectedMode = CameraScanMode.ID_CARDS,
                onModeSelected = { mode ->
                    if (mode != CameraScanMode.ID_CARDS) onSelectCameraMode(mode)
                }
            )

        }
    }
}
