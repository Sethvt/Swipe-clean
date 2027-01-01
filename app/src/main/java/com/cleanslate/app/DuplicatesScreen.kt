package com.cleanslate.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
fun DuplicatesScreen(vm: PhotoViewModel, onBack: () -> Unit, onReviewDelete: () -> Unit) {
    LaunchedEffect(Unit) { if (!vm.dupScanned) vm.scanDuplicates() }
    val keepers = remember { mutableStateMapOf<String, Long>() }
    var lastSent by remember { mutableStateOf<Int?>(null) }
    val groups = vm.dupGroups

    fun keeperOf(g: DupGroup) = keepers[g.hash] ?: g.photos.first().id
    val extras = groups.sumOf { g ->
        val k = keeperOf(g)
        g.photos.count { it.id != k && vm.decisions[it.id] != Pile.DELETE }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
            Text("Duplicates", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!vm.dupScanning) {
                TextButton(onClick = { lastSent = null; vm.scanDuplicates() }) { Text("Rescan", color = Color.White.copy(alpha = 0.6f)) }
            }
        }

        when {
            vm.dupScanning -> Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = KeepGreen)
                    Spacer(Modifier.height(16.dp))
                    Text("Checking ${vm.dupProgress} of ${vm.dupTotal} photos", color = Color.White.copy(alpha = 0.7f))
                }
            }
            groups.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                    Text("No duplicates", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("No two photos in your library are exact copies.", color = Color.White.copy(alpha = 0.7f))
                }
            }
            else -> {
                Text(
                    "${groups.size} sets of exact copies. Tap the one to keep; the rest go to Delete.",
                    color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(groups, key = { it.hash }) { g ->
                        val keepId = keeperOf(g)
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.45f)).padding(10.dp)
                        ) {
                            Text("${g.photos.size} copies", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(g.photos, key = { it.id }) { p ->
                                    val keep = p.id == keepId
                                    val inDelete = !keep && vm.decisions[p.id] == Pile.DELETE
                                    Box(
                                        Modifier.size(104.dp).clip(RoundedCornerShape(10.dp))
                                            .border(3.dp, if (keep) KeepGreen else DeleteRed.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                            .clickable { keepers[g.hash] = p.id }
                                    ) {
                                        AsyncImage(
                                            model = p.uri, contentDescription = null,
                                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                                        )
                                        Text(
                                            when { keep -> "Keep"; inDelete -> "In Delete"; else -> "Extra" },
                                            color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                                .background(if (keep) KeepGreen else DeleteRed, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.padding(16.dp)) {
                    lastSent?.let {
                        Text(
                            "Sent $it to the Delete pile. Nothing is deleted until you confirm in Review.",
                            color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    if (extras > 0) {
                        Button(
                            onClick = { lastSent = vm.markDuplicates(keepers.toMap()) },
                            colors = ButtonDefaults.buttonColors(containerColor = DeleteRed),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text("Send $extras extra copies to Delete", color = Color.White, fontWeight = FontWeight.Bold) }
                    } else {
                        Button(
                            onClick = onReviewDelete,
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceC),
                            modifier = Modifier.fillMaxWidth().height(52.dp)
                        ) { Text("Review the Delete pile", color = Color.White, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}
