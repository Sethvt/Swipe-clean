package com.cleanslate.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.QuestionMark
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

val Bg = Color(0xFF111318)
val SurfaceC = Color(0xFF1C1F26)
val DeleteRed = Color(0xFFE84A5F)
val KeepGreen = Color(0xFF2EC4B6)
val MaybeYellow = Color(0xFFFFC857)

fun Pile.color() = when (this) { Pile.DELETE -> DeleteRed; Pile.KEEP -> KeepGreen; Pile.MAYBE -> MaybeYellow }
fun Pile.label() = when (this) { Pile.DELETE -> "Delete"; Pile.KEEP -> "Save"; Pile.MAYBE -> "Maybe" }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = SurfaceC, primary = KeepGreen)) {
                Box(Modifier.fillMaxSize().background(Bg)) {
                    Image(
                        painter = painterResource(R.drawable.app_bg),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(Modifier.fillMaxSize(), color = Color.Transparent) { App() }
                }
            }
        }
    }
}

private fun permissionsToRequest(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasAccess(ctx: Context): Boolean {
    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 34 -> granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> granted(Manifest.permission.READ_MEDIA_IMAGES)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

@Composable
fun App(vm: PhotoViewModel = viewModel()) {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(hasAccess(ctx)) }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    var duplicates by rememberSaveable { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = hasAccess(ctx)
        if (access) vm.load()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = hasAccess(ctx)
        if (access) vm.load()
    }

    when {
        !access -> PermissionScreen { permLauncher.launch(permissionsToRequest()) }
        !vm.loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        duplicates -> {
            BackHandler { duplicates = false }
            DuplicatesScreen(
                vm = vm,
                onBack = { duplicates = false },
                onReviewDelete = { duplicates = false; reviewing = true }
            )
        }
        reviewing -> {
            BackHandler { reviewing = false }
            ReviewScreen(
                vm = vm,
                onBack = { reviewing = false },
                onDuplicates = { duplicates = true },
                onSortMaybes = { vm.startSortingMaybes(); reviewing = false }
            )
        }
        else -> {
            if (vm.sortingMaybes) BackHandler { vm.stopSortingMaybes(); reviewing = true }
            SwipeScreen(vm = vm, onReview = { vm.stopSortingMaybes(); reviewing = true })
        }
    }
}

@Composable
fun PermissionScreen(onAllow: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Clean Slate", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(12.dp))
        Text(
            "Swipe left to delete, right to save, up for maybe. Nothing is deleted until you review and confirm.",
            color = Color.White.copy(alpha = 0.7f)
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onAllow, colors = ButtonDefaults.buttonColors(containerColor = KeepGreen)) {
            Text("Allow photo access", color = Bg, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SwipeScreen(vm: PhotoViewModel, onReview: () -> Unit) {
    val queue = vm.queue()
    val top = queue.firstOrNull()
    val next = queue.getOrNull(1)
    var fling by remember { mutableStateOf<Pile?>(null) }

    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (vm.sortingMaybes) "Sorting maybes" else "Clean Slate", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${queue.size} left", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
            Button(onClick = onReview, colors = ButtonDefaults.buttonColors(containerColor = SurfaceC)) {
                Text("Review", color = Color.White)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Pile.entries.forEach { p -> CountChip(p, vm.count(p)) }
        }
        Spacer(Modifier.height(12.dp))

        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (top == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("All caught up", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (vm.sortingMaybes) "You've been through every maybe." else "Every photo has been sorted.",
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = onReview, colors = ButtonDefaults.buttonColors(containerColor = KeepGreen)) {
                        Text("Review piles", color = Bg, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                if (next != null) {
                    PhotoCard(next, Modifier.fillMaxSize().graphicsLayer { scaleX = 0.94f; scaleY = 0.94f; alpha = 0.6f })
                }
                key(top.id) {
                    SwipeCard(
                        photo = top,
                        fling = fling,
                        onDecide = { pile -> fling = null; vm.decide(top, pile) }
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Filled.Undo, Color.White, 48, enabled = vm.canUndo) { vm.undo() }
            RoundButton(Icons.Filled.Close, DeleteRed, 64, enabled = top != null) { fling = Pile.DELETE }
            RoundButton(Icons.Filled.QuestionMark, MaybeYellow, 56, enabled = top != null) { fling = Pile.MAYBE }
            RoundButton(Icons.Filled.Favorite, KeepGreen, 64, enabled = top != null) { fling = Pile.KEEP }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun CountChip(p: Pile, count: Int) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(p.color().copy(alpha = 0.15f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(p.color()))
        Spacer(Modifier.width(6.dp))
        Text("${p.label()} $count", color = Color.White, fontSize = 13.sp)
    }
}

@Composable
fun RoundButton(icon: ImageVector, tint: Color, sizeDp: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape).background(SurfaceC)
            .border(2.dp, tint.copy(alpha = if (enabled) 0.8f else 0.2f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint.copy(alpha = if (enabled) 1f else 0.3f), modifier = Modifier.size((sizeDp * 0.45f).dp))
    }
}

@Composable
fun PhotoCard(photo: Photo, modifier: Modifier = Modifier, zoom: ZoomState? = null) {
    Box(modifier.clip(RoundedCornerShape(24.dp)).background(Color.Black.copy(alpha = 0.45f))) {
        AsyncImage(
            model = photo.uri, contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().then(if (zoom != null) Modifier.zoomed(zoom) else Modifier)
        )
    }
}

@Composable
fun SwipeCard(photo: Photo, fling: Pile?, onDecide: (Pile) -> Unit) {
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val zoom = remember { ZoomState() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val threshold = w * 0.28f

        suspend fun flyOut(pile: Pile) {
            val target = when (pile) {
                Pile.DELETE -> Offset(-w * 1.6f, offset.value.y)
                Pile.KEEP -> Offset(w * 1.6f, offset.value.y)
                Pile.MAYBE -> Offset(offset.value.x, -h * 1.4f)
            }
            offset.animateTo(target, tween(220))
            onDecide(pile)
        }

        LaunchedEffect(fling) { fling?.let { flyOut(it) } }

        val o = offset.value
        val deleteAlpha = (-o.x / threshold).coerceIn(0f, 1f)
        val keepAlpha = (o.x / threshold).coerceIn(0f, 1f)
        val maybeAlpha = if (abs(o.y) > abs(o.x)) (-o.y / threshold).coerceIn(0f, 1f) else 0f

        Box(
            Modifier.fillMaxSize()
                .offset { IntOffset(o.x.roundToInt(), o.y.roundToInt()) }
                .graphicsLayer { rotationZ = o.x / 40f }
                .pointerInput(photo.id) { detectTapGestures(onDoubleTap = { zoom.toggle(it, size) }) }
                .pointerInput(photo.id) {
                    // One finger swipes the card; two fingers zoom. While zoomed, one finger pans the
                    // photo instead of swiping, and a gesture that ever used two fingers never swipes.
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var swiping = false
                        var pinched = false
                        var travel = Offset.Zero
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                pinched = true
                                if (swiping) {
                                    swiping = false
                                    scope.launch { offset.animateTo(Offset.Zero, tween(150)) }
                                }
                                zoom.transform(event.calculateZoom(), event.calculatePan(), event.calculateCentroid(), size)
                                event.changes.forEach { it.consume() }
                            } else if (pressed == 1 && !pinched) {
                                val pan = event.calculatePan()
                                if (zoom.zoomed) {
                                    if (pan != Offset.Zero) {
                                        zoom.pan(pan, size)
                                        event.changes.forEach { it.consume() }
                                    }
                                } else {
                                    if (!swiping) {
                                        travel += pan
                                        if (travel.getDistance() > slop) swiping = true
                                    }
                                    if (swiping) {
                                        event.changes.forEach { it.consume() }
                                        scope.launch { offset.snapTo(offset.value + pan) }
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        if (swiping) {
                            scope.launch {
                                val v = offset.value
                                when {
                                    v.y < -threshold && abs(v.y) > abs(v.x) -> flyOut(Pile.MAYBE)
                                    v.x < -threshold -> flyOut(Pile.DELETE)
                                    v.x > threshold -> flyOut(Pile.KEEP)
                                    else -> offset.animateTo(Offset.Zero, tween(200))
                                }
                            }
                        } else if (offset.value != Offset.Zero) {
                            scope.launch { offset.animateTo(Offset.Zero, tween(200)) }
                        }
                    }
                }
        ) {
            PhotoCard(photo, Modifier.fillMaxSize(), zoom)
            Stamp("DELETE", DeleteRed, deleteAlpha, Modifier.align(Alignment.TopEnd).padding(24.dp))
            Stamp("SAVE", KeepGreen, keepAlpha, Modifier.align(Alignment.TopStart).padding(24.dp))
            Stamp("MAYBE", MaybeYellow, maybeAlpha, Modifier.align(Alignment.BottomCenter).padding(32.dp))
        }
    }
}

@Composable
fun Stamp(text: String, color: Color, alpha: Float, modifier: Modifier) {
    if (alpha <= 0f) return
    Text(
        text,
        color = color,
        fontSize = 32.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = modifier.graphicsLayer { this.alpha = alpha }
            .border(3.dp, color, RoundedCornerShape(8.dp))
            .background(Bg.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(vm: PhotoViewModel, onBack: () -> Unit, onDuplicates: () -> Unit, onSortMaybes: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val piles = listOf(Pile.DELETE, Pile.MAYBE, Pile.KEEP)
    val current = piles[tab]
    val photos = vm.pile(current)
    var selected by remember { mutableStateOf<Photo?>(null) }
    var confirmStartOver by remember { mutableStateOf(false) }
    var pendingTrash by remember { mutableStateOf<List<Long>>(emptyList()) }
    val ctx = LocalContext.current

    val trashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) vm.onTrashed(pendingTrash)
        pendingTrash = emptyList()
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
            Text("Review", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onDuplicates) { Text("Duplicates", color = Color.White) }
            TextButton(onClick = { confirmStartOver = true }) { Text("Start over", color = Color.White.copy(alpha = 0.6f)) }
        }

        TabRow(selectedTabIndex = tab, containerColor = Color.Black.copy(alpha = 0.35f), contentColor = current.color()) {
            piles.forEachIndexed { i, p ->
                Tab(selected = tab == i, onClick = { tab = i }, text = {
                    Text("${p.label()} (${vm.count(p)})", color = if (tab == i) p.color() else Color.White.copy(alpha = 0.6f))
                })
            }
        }

        if (photos.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text("Nothing in ${current.label()}", color = Color.White.copy(alpha = 0.6f))
            }
        } else {
            Text(
                "Tap a photo to move it to another pile.",
                color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(photos, key = { it.id }) { photo ->
                    AsyncImage(
                        model = photo.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(6.dp)).clickable { selected = photo }
                    )
                }
            }
        }

        val action: (@Composable () -> Unit)? = when {
            current == Pile.DELETE && photos.isNotEmpty() -> {
                {
                    Button(
                        onClick = {
                            pendingTrash = photos.map { it.id }
                            val sender = MediaStore.createTrashRequest(ctx.contentResolver, photos.map { it.uri }, true).intentSender
                            trashLauncher.launch(IntentSenderRequest.Builder(sender).build())
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DeleteRed),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("Delete ${photos.size} photos", color = Color.White, fontWeight = FontWeight.Bold) }
                }
            }
            current == Pile.MAYBE && photos.isNotEmpty() -> {
                {
                    Button(
                        onClick = onSortMaybes,
                        colors = ButtonDefaults.buttonColors(containerColor = MaybeYellow),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) { Text("Swipe through maybes again", color = Bg, fontWeight = FontWeight.Bold) }
                }
            }
            else -> null
        }
        if (action != null) Box(Modifier.padding(16.dp)) { action() }
    }

    selected?.let { photo ->
        val zoom = remember(photo.id) { ZoomState() }
        Dialog(onDismissRequest = { selected = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxWidth(0.94f).clip(RoundedCornerShape(20.dp)).background(SurfaceC).padding(12.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(480.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color.Black).zoomable(zoom)
                ) {
                    AsyncImage(
                        model = photo.uri, contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().zoomed(zoom)
                    )
                }
                Text(
                    "Pinch or double-tap to zoom",
                    color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text("Move to", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pile.entries.filter { it != vm.decisions[photo.id] }.forEach { p ->
                        Button(
                            onClick = { vm.move(photo, p); selected = null },
                            colors = ButtonDefaults.buttonColors(containerColor = p.color()),
                            modifier = Modifier.weight(1f)
                        ) { Text(p.label(), color = Bg, fontWeight = FontWeight.Bold) }
                    }
                }
                TextButton(onClick = { vm.move(photo, null); selected = null }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Put back to swipe again", color = Color.White.copy(alpha = 0.7f))
                }
            }
        }
    }

    if (confirmStartOver) {
        AlertDialog(
            onDismissRequest = { confirmStartOver = false },
            title = { Text("Start over?") },
            text = { Text("This clears every pile so you can swipe all your photos again. No photos are deleted.") },
            confirmButton = { TextButton(onClick = { vm.startOver(); confirmStartOver = false; onBack() }) { Text("Start over") } },
            dismissButton = { TextButton(onClick = { confirmStartOver = false }) { Text("Cancel") } }
        )
    }
}
