package com.konvoiku.touring.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.konvoiku.touring.data.TomTomApiService
import com.konvoiku.touring.model.AvatarPreset
import com.konvoiku.touring.model.TripCardTheme
import com.konvoiku.touring.model.TripHistoryRecord
import com.konvoiku.touring.model.UserRole
import com.konvoiku.touring.model.VehicleType
import com.konvoiku.touring.model.buildTripGpxXml
import com.konvoiku.touring.model.buildTripJsonLog
import com.konvoiku.touring.model.buildTripShareSummaryText
import com.konvoiku.touring.ui.components.ConvoyAvatar
import com.konvoiku.touring.ui.components.StravaStyleTripShareCard
import com.konvoiku.touring.ui.components.renderTripCardBitmapToFile
import com.konvoiku.touring.ui.components.shareTripCardImage
import com.konvoiku.touring.util.GeoUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailScreen(
    trip: TripHistoryRecord?,
    currentUserName: String? = null,
    currentUserAvatarPreset: AvatarPreset? = null,
    currentUserAvatarPhotoUri: String? = null,
    autoFinishNotice: String? = null,
    canExportTrips: Boolean = true,
    onOpenUpgradeModal: (String?) -> Unit = {},
    onDismissAutoFinishNotice: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var showGpxPreview by remember { mutableStateOf(false) }
    var cardTheme by remember { mutableStateOf(TripCardTheme.DARK_CARBON) }
    var customPhotoUri by remember { mutableStateOf<String?>(null) }
    var isRenderingCard by remember { mutableStateOf(false) }

    val gpxXml = remember(trip) { trip?.let { buildTripGpxXml(it) }.orEmpty() }
    val jsonLog = remember(trip) { trip?.let { buildTripJsonLog(it) }.orEmpty() }
    val shareSummary = remember(trip) { trip?.let { buildTripShareSummaryText(it) }.orEmpty() }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            customPhotoUri = uri.toString()
            cardTheme = TripCardTheme.CUSTOM_PHOTO
        }
    }

    val pngSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val activeTrip = trip ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            coroutineScope.launch {
                isRenderingCard = true
                runCatching {
                    val file = renderTripCardBitmapToFile(
                        context = context,
                        trip = activeTrip,
                        theme = cardTheme,
                        customPhotoUri = customPhotoUri,
                        currentUserName = currentUserName,
                        currentUserAvatarPreset = currentUserAvatarPreset,
                        currentUserAvatarPhotoUri = currentUserAvatarPhotoUri
                    )
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                    }
                }.onSuccess {
                    snackbarHostState.showSnackbar("Kartu PNG berhasil disimpan ke perangkat.")
                }
                isRenderingCard = false
            }
        }
    }

    val gpxExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        if (uri != null && gpxXml.isNotEmpty()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(gpxXml.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("File GPX berhasil disimpan & siap dibuka di Google Earth / Garmin.")
                }
            }
        }
    }

    val jsonExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && jsonLog.isNotEmpty()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonLog.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Log perjalanan JSON berhasil diekspor.")
                }
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = trip?.tourTitle ?: "Rekapitulasi Safar",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (trip != null) "${trip.roomId} · ${trip.dateLabel}" else "Detail Perjalanan",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Kembali"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        if (trip == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Data perjalanan tidak ditemukan.")
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!autoFinishNotice.isNullOrBlank()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = Color(0xFFECFDF5),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Flag,
                                contentDescription = null,
                                tint = Color(0xFF15803D),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = autoFinishNotice,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF065F46),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissAutoFinishNotice) {
                                Text("Tutup", fontSize = 11.sp, color = Color(0xFF047857))
                            }
                        }
                    }
                }
            }

            // 0. Strava-Style Trip Summary Card Generator & Social Share
            item {
                if (autoFinishNotice.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Kartu Rute Perjalanan",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Kustomisasi gaya kartu lalu bagikan gambar PNG ke Instagram Story, WhatsApp, atau TikTok.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        StravaStyleTripShareCard(
                            trip = trip,
                            theme = cardTheme,
                            customPhotoUri = customPhotoUri,
                            currentUserName = currentUserName,
                            currentUserAvatarPreset = currentUserAvatarPreset,
                            currentUserAvatarPhotoUri = currentUserAvatarPhotoUri
                        )

                        // Theme Customization Chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TripCardTheme.entries.forEach { themeOption ->
                                val selected = cardTheme == themeOption
                                FilterChip(
                                    selected = selected,
                                    onClick = { cardTheme = themeOption },
                                    label = { Text(themeOption.label, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = Color.White
                                    )
                                )
                            }
                        }

                        // Custom Photo Picker
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { photoPickerLauncher.launch("image/*") },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (customPhotoUri != null) "Ganti Foto Galeri" else "Pilih Foto Galeri",
                                    fontSize = 12.sp
                                )
                            }

                            if (customPhotoUri != null) {
                                OutlinedButton(
                                    onClick = {
                                        customPhotoUri = null
                                        if (cardTheme == TripCardTheme.CUSTOM_PHOTO) {
                                            cardTheme = TripCardTheme.DARK_CARBON
                                        }
                                    },
                                    modifier = Modifier.height(44.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Hapus Foto",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        // Primary CTA: Render PNG & Share Sheet
                        Button(
                            enabled = !isRenderingCard,
                            onClick = {
                                if (!canExportTrips) {
                                    onOpenUpgradeModal("Bagikan Kartu Safar (PNG), GPX & JSON tersedia mulai paket Member Bulanan.")
                                    return@Button
                                }
                                coroutineScope.launch {
                                    isRenderingCard = true
                                    runCatching {
                                        val pngFile = renderTripCardBitmapToFile(
                                            context = context,
                                            trip = trip,
                                            theme = cardTheme,
                                            customPhotoUri = customPhotoUri,
                                            currentUserName = currentUserName,
                                            currentUserAvatarPreset = currentUserAvatarPreset,
                                            currentUserAvatarPhotoUri = currentUserAvatarPhotoUri
                                        )
                                        shareTripCardImage(context, pngFile, trip)
                                    }.onFailure {
                                        snackbarHostState.showSnackbar("Gagal merender kartu gambar.")
                                    }
                                    isRenderingCard = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (canExportTrips) MaterialTheme.colorScheme.secondary else Color(0xFF64748B),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = if (canExportTrips) Icons.Rounded.Share else Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    !canExportTrips -> "Bagikan Kartu Safar PNG (Member Bulanan+)"
                                    isRenderingCard -> "Merender Kartu PNG..."
                                    else -> "Bagikan Kartu Safar (Share Image)"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        OutlinedButton(
                            enabled = !isRenderingCard,
                            onClick = {
                                if (!canExportTrips) {
                                    onOpenUpgradeModal("Simpan Kartu Safar PNG tersedia mulai paket Member Bulanan.")
                                } else {
                                    pngSaveLauncher.launch("safartracking-card-${trip.roomId.lowercase()}.png")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (canExportTrips) Icons.Rounded.Image else Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (canExportTrips) "Simpan Kartu ke Galeri (.PNG)" else "Simpan Kartu (.PNG) · Member Bulanan+",
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // 1. Mini Polyline Track Map Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Peta Rekam Jejak Rute", style = MaterialTheme.typography.titleMedium)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "${trip.waypoints.size} Titik GPS",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFFEEF2F6))
                        ) {
                            val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                            val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                            val density = LocalDensity.current
                            val projection = remember(
                                trip.id,
                                trip.waypoints,
                                trip.visitedCheckpoints,
                                widthPx,
                                heightPx
                            ) {
                                GeoUtils.projectTripMapViewport(
                                    waypoints = trip.waypoints,
                                    checkpoints = trip.visitedCheckpoints,
                                    width = widthPx,
                                    height = heightPx,
                                    paddingFraction = 0.14f
                                )
                            }
                            val tileBitmaps = produceState<Map<String, ImageBitmap>>(
                                initialValue = emptyMap(),
                                key1 = projection.tiles
                            ) {
                                if (!projection.hasGeo || projection.tiles.isEmpty()) {
                                    value = emptyMap()
                                    return@produceState
                                }
                                value = supervisorScope {
                                    projection.tiles.map { tile ->
                                        async {
                                            TomTomApiService.fetchMapTileBitmap(
                                                layer = "basic",
                                                style = "main",
                                                z = tile.z,
                                                x = tile.x,
                                                y = tile.y
                                            )?.let { tile.key to it.asImageBitmap() }
                                        }
                                    }.awaitAll().filterNotNull().toMap()
                                }
                            }.value

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val step = 36.dp.toPx()
                                var gx = 0f
                                while (gx < size.width) {
                                    drawLine(Color(0xFFDCE3EC), Offset(gx, 0f), Offset(gx, size.height), 1.dp.toPx())
                                    gx += step
                                }
                                var gy = 0f
                                while (gy < size.height) {
                                    drawLine(Color(0xFFDCE3EC), Offset(0f, gy), Offset(size.width, gy), 1.dp.toPx())
                                    gy += step
                                }

                                projection.tiles.forEach { tile ->
                                    val bmp = tileBitmaps[tile.key]
                                    if (bmp != null) {
                                        val tilePx = ceil(tile.size).toInt() + 1
                                        drawImage(
                                            image = bmp,
                                            dstOffset = IntOffset(tile.left.roundToInt(), tile.top.roundToInt()),
                                            dstSize = IntSize(tilePx, tilePx)
                                        )
                                    }
                                }
                                if (tileBitmaps.isNotEmpty()) {
                                    drawRect(Color.White.copy(alpha = 0.10f))
                                }

                                val pts = projection.waypoints
                                if (pts.size >= 2) {
                                    val path = Path().apply {
                                        moveTo(pts.first().x, pts.first().y)
                                        for (i in 1 until pts.size) {
                                            lineTo(pts[i].x, pts[i].y)
                                        }
                                    }
                                    drawPath(path, Color.White, style = Stroke(11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                    drawPath(path, Color(0xFFB45309), style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }

                                pts.firstOrNull()?.let { start ->
                                    val c = Offset(start.x, start.y)
                                    drawCircle(Color.White, radius = 8.5.dp.toPx(), center = c)
                                    drawCircle(Color(0xFFB45309), radius = 5.5.dp.toPx(), center = c)
                                }

                                pts.lastOrNull()?.let { end ->
                                    val c = Offset(end.x, end.y)
                                    drawCircle(Color.White, radius = 8.5.dp.toPx(), center = c)
                                    drawCircle(Color(0xFF047857), radius = 5.5.dp.toPx(), center = c)
                                }
                            }

                            trip.visitedCheckpoints.forEachIndexed { idx, cp ->
                                val projectedCp = projection.checkpoints.getOrNull(idx) ?: return@forEachIndexed
                                val px = projectedCp.x.roundToInt()
                                val py = projectedCp.y.roundToInt()
                                Surface(
                                    shape = CircleShape,
                                    color = Color(0xFF047857),
                                    border = BorderStroke(1.5.dp, Color.White),
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                x = px - with(density) { 11.dp.roundToPx() },
                                                y = py - with(density) { 11.dp.roundToPx() }
                                            )
                                        }
                                        .size(22.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.LocalCafe,
                                            contentDescription = cp.name,
                                            tint = Color.White,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Tujuan: ${trip.destinationName} · ${trip.destinationAddress}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 2. Speed, Distance & Duration Stats Grid
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Statistik Safar", style = MaterialTheme.typography.titleMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SummaryStatBox(
                                icon = Icons.Rounded.Route,
                                label = "Jarak Tempuh",
                                value = String.format(Locale.US, "%.1f km", trip.distanceKm),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatBox(
                                icon = Icons.Rounded.Schedule,
                                label = "Durasi Total",
                                value = trip.durationLabel,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SummaryStatBox(
                                icon = Icons.Rounded.Speed,
                                label = "Kecepatan Rata-rata",
                                value = "${trip.avgSpeedKmh} km/j",
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatBox(
                                icon = Icons.Rounded.Flag,
                                label = "Kecepatan Puncak",
                                value = "${trip.maxSpeedKmh} km/j",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // 3. Export GPX / JSON & Share Tour Summary
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Ekspor Data & Bagikan", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Unduh jejak rute GPX/JSON untuk Google Earth, Garmin, atau bagikan rekap safar ke grup WhatsApp.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = {
                                if (!canExportTrips) {
                                    onOpenUpgradeModal("Ekspor jejak rute GPX 1.1 tersedia mulai paket Member Bulanan.")
                                } else {
                                    gpxExportLauncher.launch("safartracking-${trip.roomId.lowercase()}.gpx")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (canExportTrips) MaterialTheme.colorScheme.primary else Color(0xFF64748B)
                            )
                        ) {
                            Icon(
                                imageVector = if (canExportTrips) Icons.Rounded.Download else Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (canExportTrips) "Ekspor Rute (.GPX)" else "Ekspor Rute (.GPX) · Bulanan+",
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (!canExportTrips) {
                                        onOpenUpgradeModal("Ekspor log JSON tersedia mulai paket Member Bulanan.")
                                    } else {
                                        jsonExportLauncher.launch("safartracking-${trip.roomId.lowercase()}.json")
                                    }
                                },
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = if (canExportTrips) Icons.Rounded.Code else Icons.Rounded.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (canExportTrips) "Ekspor JSON" else "JSON (Bulanan+)", fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(shareSummary))
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Rekap Safar ${trip.tourTitle}")
                                        putExtra(Intent.EXTRA_TEXT, shareSummary)
                                    }
                                    runCatching {
                                        context.startActivity(
                                            Intent.createChooser(shareIntent, "Bagikan Ringkasan Safar")
                                        )
                                    }.onFailure {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("Ringkasan safar disalin ke clipboard.")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f).height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Bagikan Safar", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        TextButton(
                            onClick = { showGpxPreview = !showGpxPreview },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(if (showGpxPreview) "Sembunyikan Pratinjau GPX" else "Lihat Pratinjau GPX 1.1")
                        }

                        AnimatedVisibility(visible = showGpxPreview) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = gpxXml,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Visited Checkpoints
            item {
                Text(
                    text = "Pos / Checkpoint Dikunjungi (${trip.visitedCheckpoints.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (trip.visitedCheckpoints.isEmpty()) {
                item {
                    Text(
                        text = "Tidak ada pos / checkpoint tercatat pada perjalanan ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(trip.visitedCheckpoints, key = { it.id }) { cp ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFCCFBF1),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocalCafe,
                                        contentDescription = null,
                                        tint = Color(0xFF0F766E),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cp.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    text = String.format(Locale.US, "%.4f, %.4f", cp.latitude, cp.longitude),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = cp.arrivedAtLabel,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF0F766E)
                            )
                        }
                    }
                }
            }

            // 5. Convoy Participants
            item {
                Text(
                    text = "Jamaah Safar (${trip.participants.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (trip.participants.isEmpty()) {
                item {
                    Text(
                        text = "Daftar jamaah belum tercatat pada riwayat ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(trip.participants, key = { it.id }) { participant ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ConvoyAvatar(
                            preset = participant.avatarPreset,
                            photoUri = participant.avatarPhotoUri,
                            displayName = participant.fullName,
                            size = 38.dp,
                            borderColor = if (participant.role == UserRole.TOUR_LEADER) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(participant.fullName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                text = "${if (participant.isSweeper) "Sweeper" else participant.role.label} · ${participant.vehicleDetail} · ${participant.licensePlate}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (participant.vehicleType == VehicleType.MOBIL) Icons.Rounded.DirectionsBus else Icons.Rounded.DirectionsWalk,
                            contentDescription = participant.vehicleType.label,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SummaryStatBox(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}
