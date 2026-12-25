package com.aroet.aroscan.feature.idcard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CardMembership
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aroet.aroscan.core.model.IdDocumentType

@Composable
fun AuthenticA4SamplePreview(
    docType: IdDocumentType,
    category: String? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth(0.65f)
            .aspectRatio(0.70f),
        shape = RoundedCornerShape(3.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            // "A4 paper example" Badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF2C2C2E))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "A4 paper example",
                    color = Color.White,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Graphic Illustration based on Document Type
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                if (category == "General") {
                    GeneralDocumentSampleGraphic()
                } else when (docType) {
                    IdDocumentType.NATIONAL_ID -> NationalIdSampleGraphic()
                    IdDocumentType.DRIVERS_LICENSE -> DriverLicenseSampleGraphic()
                    IdDocumentType.PASSPORT -> PassportSampleGraphic()
                    IdDocumentType.BANK_CARD -> BankCardSampleGraphic()
                    IdDocumentType.CERTIFICATE -> CertificateSampleGraphic()
                }
            }

            // Diagonal Watermark
            Text(
                text = "FOR OFFICIAL USE ONLY",
                color = Color(0xFFEF4444).copy(alpha = 0.20f),
                fontWeight = FontWeight.Black,
                fontSize = 7.5.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .rotate(-35f)
            )
        }
    }
}

@Composable
private fun GeneralDocumentSampleGraphic() {
    Box(
        modifier = Modifier
            .fillMaxWidth(.68f)
            .aspectRatio(1.58f)
            .clip(RoundedCornerShape(5.dp))
            .background(Color(0xFFF8FAFC))
            .border(1.dp, Color(0xFFD7DEE8), RoundedCornerShape(5.dp))
            .padding(10.dp)
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("DOCUMENT", color = Color(0xFF334155), fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            repeat(5) { index ->
                Box(
                    Modifier
                        .fillMaxWidth(if (index == 4) .58f else .92f)
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFFCBD5E1))
                )
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .align(Alignment.End)
                    .size(width = 35.dp, height = 13.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFFE2E8F0))
            )
        }
    }
}

@Composable
private fun NationalIdSampleGraphic() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.fillMaxWidth()
    ) {
        PhoneGraphicPlaceholder()

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // NID Front Side
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFF1F5F9))
                    .border(1.dp, Color(0xFF059669), RoundedCornerShape(4.dp))
                    .padding(3.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("NATIONAL ID", fontSize = 4.5.sp, fontWeight = FontWeight.Black, color = Color(0xFF047857))
                        Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(Color(0xFFDC2626)))
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(width = 14.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF64748B)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(9.dp))
                        }
                        Spacer(modifier = Modifier.width(3.dp))
                        Column {
                            Box(modifier = Modifier.size(width = 30.dp, height = 2.dp).background(Color(0xFF1E293B)))
                            Spacer(modifier = Modifier.height(1.5.dp))
                            Box(modifier = Modifier.size(width = 22.dp, height = 1.5.dp).background(Color(0xFF64748B)))
                            Spacer(modifier = Modifier.height(1.5.dp))
                            Text("839 201 4920", fontSize = 4.sp, fontWeight = FontWeight.Bold, color = Color(0xFF047857))
                        }
                    }
                }
            }

            // NID Back Side
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFF1F5F9))
                    .border(1.dp, Color(0xFF059669), RoundedCornerShape(4.dp))
                    .padding(3.dp)
            ) {
                Column {
                    Text("BLOOD GROUP: O+", fontSize = 4.sp, fontWeight = FontWeight.Bold, color = Color(0xFF047857))
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Box(modifier = Modifier.size(width = 30.dp, height = 1.5.dp).background(Color(0xFF475569)))
                            Spacer(modifier = Modifier.height(1.dp))
                            Box(modifier = Modifier.size(width = 22.dp, height = 1.5.dp).background(Color(0xFF475569)))
                        }
                        Icon(Icons.Default.Fingerprint, contentDescription = null, tint = Color(0xFF047857), modifier = Modifier.size(10.dp))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(modifier = Modifier.fillMaxWidth().height(5.dp).background(Color(0xFF334155)))
                }
            }
        }
    }
}

@Composable
private fun DriverLicenseSampleGraphic() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.fillMaxWidth()
    ) {
        PhoneGraphicPlaceholder()

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // Driving License Front
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFEFF6FF))
                    .border(1.dp, Color(0xFF2563FF), RoundedCornerShape(4.dp))
                    .padding(3.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DRIVER LICENSE", fontSize = 4.5.sp, fontWeight = FontWeight.Black, color = Color(0xFF1D4ED8))
                        Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = Color(0xFF1D4ED8), modifier = Modifier.size(8.dp))
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier.size(width = 14.dp, height = 18.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF3B82F6)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(9.dp))
                        }
                        Spacer(modifier = Modifier.width(3.dp))
                        Column {
                            Box(modifier = Modifier.size(width = 30.dp, height = 2.dp).background(Color(0xFF1E293B)))
                            Spacer(modifier = Modifier.height(1.5.dp))
                            Text("CLASS: A, B", fontSize = 4.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1D4ED8))
                            Spacer(modifier = Modifier.height(1.dp))
                            Text("EXP: 12/2030", fontSize = 3.5.sp, color = Color(0xFF475569))
                        }
                    }
                }
            }

            // Driving License Back
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFEFF6FF))
                    .border(1.dp, Color(0xFF2563FF), RoundedCornerShape(4.dp))
                    .padding(3.dp)
            ) {
                Column {
                    Box(modifier = Modifier.fillMaxWidth().height(5.dp).background(Color(0xFF1E293B)))
                    Spacer(modifier = Modifier.height(4.dp))
                    Icon(Icons.Default.QrCode, contentDescription = null, tint = Color.Black, modifier = Modifier.size(13.dp))
                }
            }
        }
    }
}

@Composable
private fun PassportSampleGraphic() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.fillMaxWidth()
    ) {
        PhoneGraphicPlaceholder()

        Box(
            modifier = Modifier
                .size(width = 76.dp, height = 96.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF0F172A))
                .border(1.dp, Color(0xFFD97706), RoundedCornerShape(4.dp))
                .padding(5.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PASSPORT", fontSize = 6.5.sp, fontWeight = FontWeight.Black, color = Color(0xFFF59E0B))
                Spacer(modifier = Modifier.height(4.dp))
                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.height(6.dp))
                Box(modifier = Modifier.size(width = 50.dp, height = 1.dp).background(Color(0xFFF59E0B)))
                Spacer(modifier = Modifier.height(3.dp))
                Text("P<BGD<<RAHMAN<<NAFIS<<<<", fontSize = 3.2.sp, color = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

@Composable
private fun BankCardSampleGraphic() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.fillMaxWidth()
    ) {
        PhoneGraphicPlaceholder()

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            // Front Card
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xFF1E1E24))
                    .border(1.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(5.dp))
                    .padding(4.dp)
            ) {
                Column {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("DEBIT CARD", fontSize = 4.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Icon(Icons.Default.CreditCard, contentDescription = null, tint = Color.White, modifier = Modifier.size(7.dp))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(modifier = Modifier.size(width = 8.dp, height = 6.dp).clip(RoundedCornerShape(1.dp)).background(Color(0xFFF59E0B)))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("•••• •••• 4289", fontSize = 4.5.sp, fontWeight = FontWeight.Bold, color = Color.White)
                }
            }

            // Back Card
            Box(
                modifier = Modifier
                    .size(width = 72.dp, height = 44.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xFF1E1E24))
                    .border(1.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(5.dp))
                    .padding(4.dp)
            ) {
                Column {
                    Box(modifier = Modifier.fillMaxWidth().height(6.dp).background(Color.Black))
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(modifier = Modifier.size(width = 30.dp, height = 5.dp).background(Color.White), contentAlignment = Alignment.CenterEnd) {
                        Text("821 ", fontSize = 3.5.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun CertificateSampleGraphic() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = Modifier.fillMaxWidth()
    ) {
        PhoneGraphicPlaceholder()

        Box(
            modifier = Modifier
                .size(width = 72.dp, height = 96.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFFFFFBEB))
                .border(1.dp, Color(0xFFD97706), RoundedCornerShape(4.dp))
                .padding(5.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
                Icon(Icons.Default.CardMembership, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(10.dp))
                Spacer(modifier = Modifier.height(2.dp))
                Text("CERTIFICATE", fontSize = 4.sp, fontWeight = FontWeight.Black, color = Color(0xFF92400E), textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(4.dp))
                Box(modifier = Modifier.size(width = 38.dp, height = 1.dp).background(Color(0xFFD97706)))
                Spacer(modifier = Modifier.height(2.dp))
                Box(modifier = Modifier.size(width = 48.dp, height = 1.dp).background(Color(0xFF78350F)))
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Icon(Icons.Default.Star, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(9.dp))
                    Box(modifier = Modifier.size(width = 14.dp, height = 1.dp).background(Color.Black))
                }
            }
        }
    }
}

@Composable
private fun PhoneGraphicPlaceholder() {
    Box(
        modifier = Modifier
            .size(width = 36.dp, height = 76.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black)
            .padding(2.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(5.dp))
                .background(Color(0xFF1E293B)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(width = 26.dp, height = 14.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f))
                        .border(1.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(2.dp))
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .border(1.dp, Color.White, CircleShape)
                        .background(Color.White, CircleShape)
                )
            }
        }
    }
}
