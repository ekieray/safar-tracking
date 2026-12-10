package com.konvoiku.touring.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.konvoiku.touring.BuildConfig
import com.konvoiku.touring.model.ConvoyMember
import com.konvoiku.touring.model.MemberConditionStatus
import com.konvoiku.touring.model.RestCheckpoint
import com.konvoiku.touring.model.RoutePoint
import com.konvoiku.touring.model.UserRole
import com.konvoiku.touring.model.VehicleType
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import kotlin.math.abs

enum class TomTomMapStyle {
    ROAD,
    SATELLITE
}

@Stable
class TomTomMapController {
    internal var mapView: MapView? by mutableStateOf(null)

    fun zoomIn() {
        mapView?.controller?.zoomIn()
    }

    fun zoomOut() {
        mapView?.controller?.zoomOut()
    }

    fun animateTo(latitude: Double, longitude: Double, zoomLevel: Double? = null) {
        val mv = mapView ?: return
        val targetZoom = zoomLevel ?: mv.zoomLevelDouble
        mv.controller.animateTo(GeoPoint(latitude, longitude), targetZoom, 500L)
    }

    fun setCenter(latitude: Double, longitude: Double, zoomLevel: Double = 13.0) {
        val mv = mapView ?: return
        mv.controller.setZoom(zoomLevel)
        mv.controller.setCenter(GeoPoint(latitude, longitude))
    }

    fun fitBounds(points: List<GeoPoint>) {
        val mv = mapView ?: return
        if (points.size < 2) {
            points.firstOrNull()?.let { animateTo(it.latitude, it.longitude, 14.0) }
            return
        }
        runCatching {
            val box = BoundingBox.fromGeoPoints(points)
            mv.zoomToBoundingBox(box, true, 96)
        }
    }

    val currentZoom: Double
        get() = mapView?.zoomLevelDouble ?: 13.5
}

@Composable
fun rememberTomTomMapController(): TomTomMapController {
    return remember { TomTomMapController() }
}

private fun createTomTomTileSource(
    name: String,
    urlTemplate: (z: Int, x: Int, y: Int, key: String) -> String,
    isPng: Boolean = true
): OnlineTileSourceBase {
    val ext = if (isPng) ".png" else ".jpg"
    return object : OnlineTileSourceBase(name, 1, 19, 256, ext, arrayOf("https://api.tomtom.com/")) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return urlTemplate(z, x, y, BuildConfig.TOMTOM_API_KEY)
        }
    }
}

private fun createPublicTileSource(
    name: String,
    baseUrls: Array<String>,
    ext: String = ".png",
    maxZoom: Int = 19,
    urlBuilder: (baseUrl: String, z: Int, x: Int, y: Int) -> String
): OnlineTileSourceBase {
    return object : OnlineTileSourceBase(name, 1, maxZoom, 256, ext, baseUrls) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return urlBuilder(baseUrl, z, x, y)
        }
    }
}

sealed interface TomTomMapPin {
    val latitude: Double
    val longitude: Double

    data class MemberPin(
        val member: ConvoyMember,
        val isSelected: Boolean,
        val isOffRoute: Boolean,
        val isStraggler: Boolean,
        val isSosBeacon: Boolean
    ) : TomTomMapPin {
        override val latitude: Double get() = member.mapPosition.latitude
        override val longitude: Double get() = member.mapPosition.longitude
    }

    data class DestinationPin(
        override val latitude: Double,
        override val longitude: Double,
        val title: String,
        val subtitle: String
    ) : TomTomMapPin

    data class CheckpointPin(
        val checkpoint: RestCheckpoint
    ) : TomTomMapPin {
        override val latitude: Double get() = checkpoint.latitude
        override val longitude: Double get() = checkpoint.longitude
    }

    data class WaypointBadgePin(
        override val latitude: Double,
        override val longitude: Double,
        val label: String,
        val colorHex: Int
    ) : TomTomMapPin

    data class SimpleDotPin(
        override val latitude: Double,
        override val longitude: Double,
        val colorHex: Int
    ) : TomTomMapPin
}

private class MapOverlayCache(context: Context) {
    val bitmapCache = LruCache<String, Bitmap>(96)
    val factory = MapPinDrawableFactory(context)

    var lastPolylinePointsRef: List<RoutePoint>? = null
    var lastPolylineSignature: Long = 0L
    var casingPolyline: Polyline? = null
    var roadPolyline: Polyline? = null

    val markers = HashMap<String, Marker>()
    val markerVisualKeys = HashMap<String, String>()
    val markerLatLngs = HashMap<String, Pair<Double, Double>>()

    fun clear() {
        bitmapCache.evictAll()
        markers.clear()
        markerVisualKeys.clear()
        markerLatLngs.clear()
        casingPolyline = null
        roadPolyline = null
        lastPolylinePointsRef = null
    }
}

private fun computePolylineSignature(points: List<RoutePoint>): Long {
    if (points.size < 2) return 0L
    var h = points.size.toLong() * 31L
    val first = points.first()
    val mid = points[points.size / 2]
    val last = points.last()
    h = h * 31L + (first.latitude * 1e5).toLong()
    h = h * 31L + (first.longitude * 1e5).toLong()
    h = h * 31L + (mid.latitude * 1e5).toLong()
    h = h * 31L + (mid.longitude * 1e5).toLong()
    h = h * 31L + (last.latitude * 1e5).toLong()
    h = h * 31L + (last.longitude * 1e5).toLong()
    return h
}

@SuppressLint("ClickableViewAccessibility")
@Composable
fun TomTomConvoyMap(
    modifier: Modifier = Modifier,
    controller: TomTomMapController = rememberTomTomMapController(),
    initialLat: Double = 21.4225,
    initialLng: Double = 39.8262,
    initialZoom: Double = 13.0,
    mapStyle: TomTomMapStyle = TomTomMapStyle.ROAD,
    isDarkMode: Boolean = false,
    showTraffic: Boolean = false,
    isNavigationMode: Boolean = false,
    navigationHeadingDeg: Float = 0f,
    navigatedMemberId: String? = null,
    polylinePoints: List<RoutePoint> = emptyList(),
    pins: List<TomTomMapPin> = emptyList(),
    onMapTap: (Double, Double) -> Unit = { _, _ -> },
    onUserDrag: () -> Unit = {},
    onMemberPinClick: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentOnMapTap by rememberUpdatedState(onMapTap)
    val currentOnUserDrag by rememberUpdatedState(onUserDrag)
    val currentOnMemberClick by rememberUpdatedState(onMemberPinClick)

    val hasTomTomKey = remember { BuildConfig.TOMTOM_API_KEY.isNotBlank() }

    val roadDaySource = remember(hasTomTomKey) {
        if (hasTomTomKey) {
            createTomTomTileSource(
                name = "TomTomRoadDay",
                urlTemplate = { z, x, y, key ->
                    "https://api.tomtom.com/map/1/tile/basic/main/$z/$x/$y.png?key=$key&tileSize=256"
                }
            )
        } else {
            createPublicTileSource(
                name = "CartoVoyagerDay",
                baseUrls = arrayOf(
                    "https://a.basemaps.cartocdn.com/",
                    "https://b.basemaps.cartocdn.com/",
                    "https://c.basemaps.cartocdn.com/"
                )
            ) { base, z, x, y ->
                "${base}rastertiles/voyager/$z/$x/$y.png"
            }
        }
    }
    val roadNightSource = remember(hasTomTomKey) {
        if (hasTomTomKey) {
            createTomTomTileSource(
                name = "TomTomRoadNight",
                urlTemplate = { z, x, y, key ->
                    "https://api.tomtom.com/map/1/tile/basic/night/$z/$x/$y.png?key=$key&tileSize=256"
                }
            )
        } else {
            createPublicTileSource(
                name = "CartoDarkNight",
                baseUrls = arrayOf(
                    "https://a.basemaps.cartocdn.com/",
                    "https://b.basemaps.cartocdn.com/",
                    "https://c.basemaps.cartocdn.com/"
                )
            ) { base, z, x, y ->
                "${base}dark_all/$z/$x/$y.png"
            }
        }
    }
    val satSource = remember(hasTomTomKey) {
        if (hasTomTomKey) {
            createTomTomTileSource(
                name = "TomTomSat",
                urlTemplate = { z, x, y, key ->
                    "https://api.tomtom.com/map/1/tile/sat/main/$z/$x/$y.jpg?key=$key&tileSize=256"
                },
                isPng = false
            )
        } else {
            createPublicTileSource(
                name = "EsriWorldImagery",
                baseUrls = arrayOf("https://server.arcgisonline.com/"),
                ext = ".jpg",
                maxZoom = 18
            ) { base, z, x, y ->
                "${base}ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
            }
        }
    }
    val labelsSource = remember(hasTomTomKey) {
        if (hasTomTomKey) {
            createTomTomTileSource(
                name = "TomTomLabels",
                urlTemplate = { z, x, y, key ->
                    "https://api.tomtom.com/map/1/tile/labels/main/$z/$x/$y.png?key=$key&tileSize=256"
                }
            )
        } else {
            createPublicTileSource(
                name = "CartoSatLabels",
                baseUrls = arrayOf(
                    "https://a.basemaps.cartocdn.com/",
                    "https://b.basemaps.cartocdn.com/",
                    "https://c.basemaps.cartocdn.com/"
                )
            ) { base, z, x, y ->
                "${base}light_only_labels/$z/$x/$y.png"
            }
        }
    }
    val trafficSource = remember {
        createTomTomTileSource(
            name = "TomTomTraffic",
            urlTemplate = { z, x, y, key ->
                "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/$z/$x/$y.png?key=$key&tileSize=256"
            }
        )
    }

    val overlayCache = remember(context) { MapOverlayCache(context) }

    val mapView = remember {
        MapView(context).apply {
            setUseDataConnection(true)
            setTileSource(if (isDarkMode) roadNightSource else roadDaySource)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isHorizontalMapRepetitionEnabled = true
            isVerticalMapRepetitionEnabled = false
            minZoomLevel = 4.0
            maxZoomLevel = 19.0
            this.controller.setZoom(initialZoom)
            this.controller.setCenter(GeoPoint(initialLat, initialLng))

            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                    currentOnUserDrag()
                }
                false
            }
        }
    }

    DisposableEffect(mapView) {
        controller.mapView = mapView
        onDispose {
            if (controller.mapView == mapView) {
                controller.mapView = null
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            overlayCache.clear()
            mapView.onDetach()
        }
    }

    val labelsOverlay = remember {
        TilesOverlay(MapTileProviderBasic(context, labelsSource), context).apply {
            loadingBackgroundColor = Color.TRANSPARENT
        }
    }
    val trafficOverlay = remember {
        TilesOverlay(MapTileProviderBasic(context, trafficSource), context).apply {
            loadingBackgroundColor = Color.TRANSPARENT
        }
    }
    val eventsOverlay = remember {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                if (p != null) {
                    currentOnMapTap(p.latitude, p.longitude)
                }
                return false
            }

            override fun longPressHelper(p: GeoPoint?): Boolean = false
        })
    }

    AndroidView(
        modifier = modifier,
        factory = { mapView },
        update = { mv ->
            var needsInvalidate = false

            val desiredSource = when (mapStyle) {
                TomTomMapStyle.SATELLITE -> satSource
                TomTomMapStyle.ROAD -> if (isDarkMode) roadNightSource else roadDaySource
            }
            if (mv.tileProvider.tileSource.name() != desiredSource.name()) {
                mv.setTileSource(desiredSource)
                needsInvalidate = true
            }

            if (!mv.overlays.contains(eventsOverlay)) {
                mv.overlays.add(0, eventsOverlay)
                needsInvalidate = true
            }
            if (mapStyle == TomTomMapStyle.SATELLITE) {
                if (!mv.overlays.contains(labelsOverlay)) {
                    val vectorIdx = mv.overlays.indexOfFirst { it is Polyline || it is Marker }
                    if (vectorIdx >= 0) {
                        mv.overlays.add(vectorIdx, labelsOverlay)
                    } else {
                        mv.overlays.add(labelsOverlay)
                    }
                    needsInvalidate = true
                }
            } else if (mv.overlays.remove(labelsOverlay)) {
                needsInvalidate = true
            }

            if (showTraffic && hasTomTomKey) {
                if (!mv.overlays.contains(trafficOverlay)) {
                    val vectorIdx = mv.overlays.indexOfFirst { it is Polyline || it is Marker }
                    if (vectorIdx >= 0) {
                        mv.overlays.add(vectorIdx, trafficOverlay)
                    } else {
                        mv.overlays.add(trafficOverlay)
                    }
                    needsInvalidate = true
                }
            } else if (mv.overlays.remove(trafficOverlay)) {
                needsInvalidate = true
            }

            // Diff route polyline only when route geometry changes
            val newPolySig = computePolylineSignature(polylinePoints)
            val polylineChanged = overlayCache.lastPolylinePointsRef !== polylinePoints &&
                overlayCache.lastPolylineSignature != newPolySig
            if (polylineChanged || (polylinePoints.size < 2 && overlayCache.casingPolyline != null)) {
                overlayCache.casingPolyline?.let { mv.overlays.remove(it) }
                overlayCache.roadPolyline?.let { mv.overlays.remove(it) }
                overlayCache.casingPolyline = null
                overlayCache.roadPolyline = null

                if (polylinePoints.size >= 2) {
                    val geoPts = polylinePoints.map { GeoPoint(it.latitude, it.longitude) }
                    val casing = Polyline(mv).apply {
                        setPoints(geoPts)
                        outlinePaint.color = Color.WHITE
                        outlinePaint.strokeWidth = 15f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                    }
                    val roadLine = Polyline(mv).apply {
                        setPoints(geoPts)
                        outlinePaint.color = 0xFF047857.toInt()
                        outlinePaint.strokeWidth = 9f
                        outlinePaint.strokeCap = Paint.Cap.ROUND
                        outlinePaint.strokeJoin = Paint.Join.ROUND
                    }
                    // Insert polylines below markers so pins stay clickable & visible above route line
                    val firstMarkerIndex = mv.overlays.indexOfFirst { it is Marker }
                    if (firstMarkerIndex >= 0) {
                        mv.overlays.add(firstMarkerIndex, roadLine)
                        mv.overlays.add(firstMarkerIndex, casing)
                    } else {
                        mv.overlays.add(casing)
                        mv.overlays.add(roadLine)
                    }
                    overlayCache.casingPolyline = casing
                    overlayCache.roadPolyline = roadLine
                }
                overlayCache.lastPolylinePointsRef = polylinePoints
                overlayCache.lastPolylineSignature = newPolySig
                needsInvalidate = true
            } else {
                overlayCache.lastPolylinePointsRef = polylinePoints
            }

            // Diff Marker overlays in-place with LRU bitmap caching
            val seenKeys = HashSet<String>(pins.size * 2)
            var wpIdx = 0
            var dotIdx = 0

            pins.forEach { pin ->
                val pinKey = when (pin) {
                    is TomTomMapPin.MemberPin -> "m:${pin.member.id}"
                    is TomTomMapPin.DestinationPin -> "dest"
                    is TomTomMapPin.CheckpointPin -> "cp:${pin.checkpoint.id}"
                    is TomTomMapPin.WaypointBadgePin -> "wp:${wpIdx++}"
                    is TomTomMapPin.SimpleDotPin -> "dot:${dotIdx++}"
                }
                seenKeys.add(pinKey)

                val isNavPuck = pin is TomTomMapPin.MemberPin &&
                    isNavigationMode &&
                    pin.member.id == navigatedMemberId

                val visualKey = when (pin) {
                    is TomTomMapPin.SimpleDotPin -> "dot|${pin.colorHex}"
                    is TomTomMapPin.WaypointBadgePin -> "wp|${pin.label}|${pin.colorHex}"
                    is TomTomMapPin.CheckpointPin -> "cp|${pin.checkpoint.name}"
                    is TomTomMapPin.DestinationPin -> "dest|${pin.title}|${pin.subtitle}"
                    is TomTomMapPin.MemberPin -> {
                        if (isNavPuck) {
                            "nav|${pin.isOffRoute || pin.isSosBeacon}"
                        } else {
                            val m = pin.member
                            "mem|${m.fullName}|${m.isCurrentUser}|${m.role}|${m.isCoLeader}|" +
                                "${m.isActingLeader}|${m.isSweeper}|${m.isAutoSweeper}|" +
                                "${m.vehicleType}|${m.conditionStatus}|${pin.isSelected}|" +
                                "${pin.isOffRoute}|${pin.isStraggler}|${pin.isSosBeacon}"
                        }
                    }
                }

                var marker = overlayCache.markers[pinKey]
                val isNewMarker = marker == null
                if (marker == null) {
                    marker = Marker(mv).apply {
                        infoWindow = null
                        if (pin is TomTomMapPin.MemberPin) {
                            val memberId = pin.member.id
                            setOnMarkerClickListener { _, _ ->
                                currentOnMemberClick(memberId)
                                true
                            }
                        }
                    }
                    overlayCache.markers[pinKey] = marker
                    mv.overlays.add(marker)
                    needsInvalidate = true
                }

                val prevLatLng = overlayCache.markerLatLngs[pinKey]
                if (isNewMarker ||
                    prevLatLng == null ||
                    abs(prevLatLng.first - pin.latitude) > 1e-6 ||
                    abs(prevLatLng.second - pin.longitude) > 1e-6
                ) {
                    marker.position = GeoPoint(pin.latitude, pin.longitude)
                    overlayCache.markerLatLngs[pinKey] = pin.latitude to pin.longitude
                    needsInvalidate = true
                }

                if (isNewMarker || overlayCache.markerVisualKeys[pinKey] != visualKey) {
                    val cachedBitmap = overlayCache.bitmapCache.get(visualKey)
                        ?: when (pin) {
                            is TomTomMapPin.SimpleDotPin ->
                                overlayCache.factory.createDotBitmap(pin.colorHex)
                            is TomTomMapPin.WaypointBadgePin ->
                                overlayCache.factory.createPillBadgeBitmap(pin.label, pin.colorHex)
                            is TomTomMapPin.CheckpointPin ->
                                overlayCache.factory.createCheckpointBitmap(pin.checkpoint.name)
                            is TomTomMapPin.DestinationPin ->
                                overlayCache.factory.createDestinationBitmap(pin.title, pin.subtitle)
                            is TomTomMapPin.MemberPin -> {
                                if (isNavPuck) {
                                    overlayCache.factory.createNavigationPuckBitmap(
                                        pin.isOffRoute || pin.isSosBeacon
                                    )
                                } else {
                                    overlayCache.factory.createMemberBitmap(pin)
                                }
                            }
                        }.also { overlayCache.bitmapCache.put(visualKey, it) }

                    when (pin) {
                        is TomTomMapPin.SimpleDotPin ->
                            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        is TomTomMapPin.MemberPin ->
                            if (isNavPuck) {
                                marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            } else {
                                marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            }
                        else -> marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    }
                    marker.icon = BitmapDrawable(context.resources, cachedBitmap)
                    overlayCache.markerVisualKeys[pinKey] = visualKey
                    needsInvalidate = true
                }
            }

            if (overlayCache.markers.size > seenKeys.size) {
                val iterator = overlayCache.markers.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (entry.key !in seenKeys) {
                        mv.overlays.remove(entry.value)
                        overlayCache.markerVisualKeys.remove(entry.key)
                        overlayCache.markerLatLngs.remove(entry.key)
                        iterator.remove()
                        needsInvalidate = true
                    }
                }
            }

            val desiredOrientation = if (isNavigationMode) -navigationHeadingDeg else 0f
            if (abs(mv.mapOrientation - desiredOrientation) >= 1f) {
                mv.mapOrientation = desiredOrientation
                needsInvalidate = true
            }

            if (needsInvalidate) {
                mv.invalidate()
            }
        }
    )
}

private class MapPinDrawableFactory(context: Context) {
    private val density = context.resources.displayMetrics.density

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val textPaintBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val subPaintMono = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF86EFAC.toInt()
        textSize = 9.5f * density
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val pillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val rect = RectF()
    private val arrowPath = Path()

    private fun dp(value: Float): Float = value * density

    fun createDotBitmap(colorHex: Int): Bitmap {
        val size = dp(18f).toInt().coerceAtLeast(12)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val r = size / 2f
        fillPaint.color = colorHex
        canvas.drawCircle(r, r, r - 1f, borderPaint)
        canvas.drawCircle(r, r, r - dp(2.5f), fillPaint)
        return bmp
    }

    fun createPillBadgeBitmap(label: String, bgColor: Int): Bitmap {
        textPaintBold.color = Color.WHITE
        textPaintBold.textSize = dp(11f)
        val textWidth = textPaintBold.measureText(label)
        val w = (textWidth + dp(18f)).toInt().coerceAtLeast(dp(36f).toInt())
        val h = dp(26f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        rect.set(dp(1f), dp(1f), w - dp(1f), h - dp(1f))
        fillPaint.color = bgColor
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = dp(2f)
        canvas.drawRoundRect(rect, dp(12f), dp(12f), fillPaint)
        canvas.drawRoundRect(rect, dp(12f), dp(12f), strokePaint)
        canvas.drawText(label, w / 2f, h / 2f + dp(4f), textPaintBold)
        return bmp
    }

    fun createCheckpointBitmap(name: String): Bitmap {
        val safeName = if (name.length > 18) "${name.take(17)}…" else name
        textPaintBold.color = Color.WHITE
        textPaintBold.textSize = dp(10f)
        val pillW = (textPaintBold.measureText(safeName) + dp(16f)).coerceAtLeast(dp(60f))
        val circleSize = dp(24f)
        val w = pillW.toInt().coerceAtLeast(circleSize.toInt())
        val h = dp(48f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        fillPaint.color = 0xFF047857.toInt()
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = dp(2f)
        rect.set(dp(1f), dp(1f), w - dp(1f), dp(20f))
        canvas.drawRoundRect(rect, dp(8f), dp(8f), fillPaint)
        canvas.drawText(safeName, w / 2f, dp(14f), textPaintBold)

        val cx = w / 2f
        val cy = h - circleSize / 2f - dp(1f)
        canvas.drawCircle(cx, cy, circleSize / 2f - dp(1f), fillPaint)
        canvas.drawCircle(cx, cy, circleSize / 2f - dp(1f), strokePaint)
        canvas.drawText("R", cx, cy + dp(3.5f), textPaintBold)
        return bmp
    }

    fun createDestinationBitmap(title: String, subtitle: String): Bitmap {
        val safeTitle = if (title.length > 24) "${title.take(23)}…" else title
        textPaintBold.color = Color.WHITE
        textPaintBold.textSize = dp(10.5f)
        val boxW = maxOf(textPaintBold.measureText(safeTitle), subPaintMono.measureText(subtitle)) + dp(20f)
        val w = boxW.toInt().coerceAtLeast(dp(90f).toInt())
        val h = dp(70f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        fillPaint.color = 0xFF0F172A.toInt()
        rect.set(dp(1f), dp(1f), w - dp(1f), dp(36f))
        canvas.drawRoundRect(rect, dp(10f), dp(10f), fillPaint)
        canvas.drawText(safeTitle, w / 2f, dp(15f), textPaintBold)
        canvas.drawText(subtitle, w / 2f, dp(29f), subPaintMono)

        val flagRadius = dp(13f)
        val cx = w / 2f
        val cy = h - flagRadius - dp(2f)
        fillPaint.color = 0xFF047857.toInt()
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = dp(2f)
        canvas.drawCircle(cx, cy, flagRadius, fillPaint)
        canvas.drawCircle(cx, cy, flagRadius, strokePaint)
        canvas.drawText("★", cx, cy + dp(4f), textPaintBold)
        return bmp
    }

    fun createMemberBitmap(pin: TomTomMapPin.MemberPin): Bitmap {
        val member = pin.member
        val prefix = when {
            pin.isSosBeacon -> "SOS · "
            member.isActingLeader && member.role != UserRole.TOUR_LEADER -> "Plt.Ldr · "
            member.isCoLeader && member.isSweeper -> if (member.isAutoSweeper) "Co/Swp* · " else "Co/Swp · "
            member.isCoLeader -> "Co-Ldr · "
            member.isSweeper -> if (member.isAutoSweeper) "Swp(Auto) · " else "Swp · "
            else -> ""
        }
        val suffix = if (member.isCurrentUser) " (Anda)" else ""
        val rawLabel = "$prefix${member.fullName}$suffix"
        val label = if (rawLabel.length > 22) "${rawLabel.take(21)}…" else rawLabel

        val pillBg = when {
            pin.isSosBeacon -> 0xFF991B1B.toInt()
            pin.isOffRoute -> 0xFFDC2626.toInt()
            pin.isStraggler || member.isSweeper -> 0xFFB45309.toInt()
            member.isActingLeader && member.role != UserRole.TOUR_LEADER -> 0xFF7C3AED.toInt()
            member.isCoLeader -> 0xFF0F766E.toInt()
            pin.isSelected -> 0xFF047857.toInt()
            else -> Color.WHITE
        }
        val pillTextColor = if (
            pin.isSosBeacon ||
            pin.isOffRoute ||
            pin.isStraggler ||
            member.isSweeper ||
            pin.isSelected ||
            (member.isActingLeader && member.role != UserRole.TOUR_LEADER) ||
            member.isCoLeader
        ) {
            Color.WHITE
        } else {
            0xFF0F172A.toInt()
        }

        textPaintBold.color = pillTextColor
        textPaintBold.textSize = dp(10f)
        val pillW = textPaintBold.measureText(label) + dp(16f)
        val w = pillW.toInt().coerceAtLeast(dp(52f).toInt())
        val h = dp(56f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        fillPaint.color = pillBg
        pillBorderPaint.color = if (pin.isSosBeacon || pin.isOffRoute) 0xFF7F1D1D.toInt() else 0xFFCBD5E1.toInt()
        rect.set(dp(1f), dp(1f), w - dp(1f), dp(20f))
        canvas.drawRoundRect(rect, dp(8f), dp(8f), fillPaint)
        canvas.drawRoundRect(rect, dp(8f), dp(8f), pillBorderPaint)
        canvas.drawText(label, w / 2f, dp(14f), textPaintBold)

        val cx = w / 2f
        val pinR = dp(14f)
        val cy = h - pinR - dp(3f)

        if (pin.isSosBeacon) {
            fillPaint.color = 0x66DC2626
            canvas.drawCircle(cx, cy, pinR + dp(4f), fillPaint)
        }

        fillPaint.color = when {
            pin.isSosBeacon || pin.isOffRoute -> 0xFFDC2626.toInt()
            member.isActingLeader -> 0xFF7C3AED.toInt()
            member.isCoLeader -> 0xFF0D9488.toInt()
            member.isCurrentUser -> 0xFFB45309.toInt()
            member.role == UserRole.TOUR_LEADER -> 0xFF047857.toInt()
            else -> 0xFF334155.toInt()
        }
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = dp(2f)
        canvas.drawCircle(cx, cy, pinR, fillPaint)
        canvas.drawCircle(cx, cy, pinR, strokePaint)

        val glyph = when {
            pin.isSosBeacon || member.conditionStatus == MemberConditionStatus.SOS -> "!"
            member.vehicleType == VehicleType.MOBIL -> "B"
            else -> "J"
        }
        textPaintBold.color = Color.WHITE
        textPaintBold.textSize = dp(11f)
        canvas.drawText(glyph, cx, cy + dp(4f), textPaintBold)

        return bmp
    }

    fun createNavigationPuckBitmap(isAlert: Boolean): Bitmap {
        val size = dp(52f).toInt().coerceAtLeast(48)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f

        fillPaint.color = if (isAlert) 0x55DC2626 else 0x55047857
        canvas.drawCircle(cx, cy, dp(23f), fillPaint)

        canvas.drawCircle(cx, cy, dp(17f), borderPaint)

        fillPaint.color = if (isAlert) 0xFFDC2626.toInt() else 0xFF0F172A.toInt()
        canvas.drawCircle(cx, cy, dp(14f), fillPaint)

        fillPaint.color = if (isAlert) Color.WHITE else 0xFF34D399.toInt()
        arrowPath.reset()
        arrowPath.moveTo(cx, cy - dp(10f))
        arrowPath.lineTo(cx + dp(8.5f), cy + dp(7.5f))
        arrowPath.lineTo(cx, cy + dp(3.2f))
        arrowPath.lineTo(cx - dp(8.5f), cy + dp(7.5f))
        arrowPath.close()
        canvas.drawPath(arrowPath, fillPaint)

        return bmp
    }
}
