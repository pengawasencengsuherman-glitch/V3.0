package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.BlueprintReference
import com.example.ui.components.StatusPill
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.ElevatedGraphite
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlueprintSheet(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CarbonSurface
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "Zuhri Formalism — XAUUSD Hardened (V3.0)",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BullionGold,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "10 Bab kanonis bebas konflik yang menjadi hukum tunggal mesin sinyal di APK ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            items(BlueprintReference.chapters) { ch ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ElevatedGraphite)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${ch.number} · ${ch.title}",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        StatusPill(ch.status, BullionGold, GoldContainer)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(ch.summary, style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "ATURAN LEGACY V16.x YANG DIPENSIUNKAN",
                    style = MaterialTheme.typography.labelLarge,
                    color = CrimsonSell
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            items(BlueprintReference.retiredItems) { itemText ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(CrimsonDim.copy(alpha = 0.5f))
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Rounded.Block, contentDescription = null, tint = CrimsonSell, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(itemText, style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                }
            }

            item { Spacer(modifier = Modifier.height(28.dp)) }
        }
    }
}
