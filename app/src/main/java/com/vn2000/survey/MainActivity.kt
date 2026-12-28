package com.vn2000.survey

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.DrawableCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.vn2000.survey.databinding.ActivityMainBinding
import com.vn2000.survey.geo.Vn2000Params
import com.vn2000.survey.geo.Vn2000Projection
import com.vn2000.survey.geo.Wgs84Coord
import com.vn2000.survey.io.FormatHandlers
import com.vn2000.survey.io.PhotoWatermarkHelper
import com.vn2000.survey.io.WatermarkMeta
import com.vn2000.survey.map.CustomTileSources
import com.vn2000.survey.map.FreehandDrawOverlay
import com.vn2000.survey.map.KmzLabelOverlay
import com.vn2000.survey.map.MapLabelItem
import com.vn2000.survey.model.AppUiConfig
import com.vn2000.survey.model.CameraConfig
import com.vn2000.survey.model.ContourConfig
import com.vn2000.survey.model.ImportedLayer
import com.vn2000.survey.model.StyledImportedLine
import com.vn2000.survey.model.StyledImportedPolygon
import com.vn2000.survey.model.SurveyPoint
import com.vn2000.survey.model.SurveyStorage
import com.vn2000.survey.model.SurveyTrack
import com.vn2000.survey.model.TrackPoint
import com.vn2000.survey.model.TrackingConfig
import com.vn2000.survey.service.TrackingService
import com.vn2000.survey.service.TrackingState
import org.json.JSONArray
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : AppCompatActivity(), SensorEventListener {

    private enum class MeasureMode { NONE, LENGTH, AREA, FREEHAND_POLYLINE }

    private data class NavTarget(
        val name: String,
        val lat: Double,
        val lon: Double
    )

    private lateinit var binding: ActivityMainBinding
    private lateinit var fusedClient: FusedLocationProviderClient
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private var uiLocationCallback: LocationCallback? = null
    private var myLocationOverlay: MyLocationNewOverlay? = null

    private var vnParams: Vn2000Params = Vn2000Params()
    private var trackingConfig: TrackingConfig = TrackingConfig()
    private var contourConfig: ContourConfig = ContourConfig()
    private var cameraConfig: CameraConfig = CameraConfig()
    private var uiConfig: AppUiConfig = AppUiConfig()
    private var currentMapType: Int = 1 // Google Hybrid HD default

    // Contour Overlay
    private var contourTileProvider: MapTileProviderBasic? = null
    private var contourOverlay: TilesOverlay? = null

    // Data
    private val surveyPoints = mutableListOf<SurveyPoint>()
    private val surveyTracks = mutableListOf<SurveyTrack>()
    private val importedLayers = mutableListOf<ImportedLayer>()

    // Live GPS & HUD state
    private var lastLocation: Location? = null
    private var hasCenteredOnGps = false
    private var useCrosshairCoord = true // Default to Crosshair (+) so panning immediately reads VN-2000

    // Measure / Draw mode
    private var measureMode: MeasureMode = MeasureMode.NONE
    private val measurePoints = mutableListOf<GeoPoint>()

    // Navigation / Stakeout state
    private var navTarget: NavTarget? = null
    private var navLineOverlay: Polyline? = null
    private var searchTargetMarker: Marker? = null

    // Dynamic overlays
    private val dataOverlays = mutableListOf<org.osmdroid.views.overlay.Overlay>()
    private var liveTrackPolyline: Polyline? = null

    // Compass sensor
    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    private var accelSensor: Sensor? = null
    private var magnetSensor: Sensor? = null
    private val lastAccel = FloatArray(3)
    private val lastMagnet = FloatArray(3)
    private var hasAccel = false
    private var hasMagnet = false
    private var currentAzimuthDeg: Float = 0f
    private var rotateMapWithCompass: Boolean = false

    // Camera capture helper
    private var pendingRawPhotoFile: File? = null
    private var pendingRawPhotoCallback: ((File) -> Unit)? = null

    // Export SAF state
    private var pendingExportFormat: String = "DXF"

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocationPermission()) {
            startUiLocationUpdates()
            enableMyLocationOverlay()
        } else {
            Toast.makeText(this, "Cần cấp quyền Vị trí (GPS) để định vị và Tracking!", Toast.LENGTH_LONG).show()
        }
    }

    private val takePictureLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingRawPhotoFile
        val cb = pendingRawPhotoCallback
        pendingRawPhotoFile = null
        pendingRawPhotoCallback = null
        if (ok && f != null && f.exists()) {
            cb?.invoke(f)
        }
    }

    private val importFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleImportUri(uri)
    }

    private val exportFileLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) handleExportToUri(uri, pendingExportFormat)
    }

    private val trackingListener: () -> Unit = {
        runOnUiThread {
            val loc = TrackingState.lastLocation
            if (loc != null) {
                lastLocation = loc
                // Item 9: Auto-follow map on Tracking movement
                if (TrackingState.isRecording && !TrackingState.isPaused && uiConfig.autoFollowTracking) {
                    binding.mapView.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
                }
            }
            updateTrackingUi()
            updateHud()
            updateNavigationUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val cfg = Configuration.getInstance()
        cfg.load(applicationContext, getSharedPreferences("osmdroid_prefs", MODE_PRIVATE))
        cfg.userAgentValue = packageName
        val tileCache = File(filesDir, "osmdroid_tiles")
        if (!tileCache.exists()) tileCache.mkdirs()
        cfg.osmdroidTileCache = tileCache

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        vnParams = SurveyStorage.loadParams(this)
        trackingConfig = SurveyStorage.loadTrackingConfig(this)
        contourConfig = SurveyStorage.loadContourConfig(this)
        cameraConfig = SurveyStorage.loadCameraConfig(this)
        uiConfig = SurveyStorage.loadUiConfig(this)
        currentMapType = SurveyStorage.loadMapType(this)
        val loaded = SurveyStorage.loadData(this)
        surveyPoints.addAll(loaded.first)
        surveyTracks.addAll(loaded.second)

        applyKeepScreenOn()
        setupMap()
        setupButtons()
        updateZoneHeader()
        updateCoordToggleUi()
        applyContourOverlay()
        redrawAllOverlays()
        updateTrackingUi()
        requestPermissionsIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
        TrackingState.addListener(trackingListener)
        registerCompassSensors()
        if (hasLocationPermission()) {
            startUiLocationUpdates()
        }
        updateTrackingUi()
        updateHud()
        updateNavigationUi()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.onPause()
        TrackingState.removeListener(trackingListener)
        sensorManager.unregisterListener(this)
        stopUiLocationUpdates()
    }

    override fun onDestroy() {
        contourTileProvider?.detach()
        bgExecutor.shutdown()
        super.onDestroy()
    }

    private fun applyKeepScreenOn() {
        if (uiConfig.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ==================== COMPASS (ITEM 7) ====================
    private fun registerCompassSensors() {
        if (rotationSensor != null) {
            sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            accelSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            magnetSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        var rawAzimuth: Float? = null
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                val rotMat = FloatArray(9)
                val orient = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(rotMat, event.values)
                SensorManager.getOrientation(rotMat, orient)
                rawAzimuth = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0).toFloat()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, lastAccel, 0, 3)
                hasAccel = true
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, lastMagnet, 0, 3)
                hasMagnet = true
            }
        }
        if (rawAzimuth == null && hasAccel && hasMagnet) {
            val rMat = FloatArray(9)
            val iMat = FloatArray(9)
            if (SensorManager.getRotationMatrix(rMat, iMat, lastAccel, lastMagnet)) {
                val orient = FloatArray(3)
                SensorManager.getOrientation(rMat, orient)
                rawAzimuth = ((Math.toDegrees(orient[0].toDouble()) + 360.0) % 360.0).toFloat()
            }
        }
        if (rawAzimuth != null) {
            // Smooth circular filter
            var diff = rawAzimuth - currentAzimuthDeg
            if (diff > 180f) diff -= 360f
            if (diff < -180f) diff += 360f
            currentAzimuthDeg = (currentAzimuthDeg + diff * 0.18f + 360f) % 360f

            val degInt = currentAzimuthDeg.toInt()
            val dirStr = Vn2000Projection.cardinalDirectionVi(currentAzimuthDeg.toDouble())
            binding.ivCompassNeedle.rotation = -currentAzimuthDeg
            binding.tvCompassDegree.text = String.format(Locale.US, "%03d° %s", degInt, dirStr)

            if (rotateMapWithCompass) {
                binding.mapView.mapOrientation = -currentAzimuthDeg
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ==================== MAP SETUP ====================
    private fun setupMap() {
        val map = binding.mapView
        map.setTileSource(CustomTileSources.byIndex(currentMapType))
        map.setMultiTouchControls(true)
        map.isTilesScaledToDpi = true
        map.minZoomLevel = 4.0
        map.maxZoomLevel = 21.0

        // Default center: TP Lai Chau (22.3964, 103.4702)
        map.controller.setZoom(16.0)
        map.controller.setCenter(GeoPoint(22.3964, 103.4702))

        val scaleBar = ScaleBarOverlay(map).apply {
            setCentred(false)
            setScaleBarOffset(24, 285)
        }
        map.overlays.add(scaleBar)

        // Tap & Long-Press events
        val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                if (measureMode == MeasureMode.LENGTH || measureMode == MeasureMode.AREA) {
                    measurePoints.add(p)
                    redrawAllOverlays()
                    updateMeasureBanner()
                    return true
                }
                return false
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                if (measureMode == MeasureMode.FREEHAND_POLYLINE) return false
                showMapLongPressMenu(p)
                return true
            }
        })
        map.overlays.add(0, eventsOverlay)

        // Freehand polyline drawing overlay (Item 2)
        val freehandOverlay = FreehandDrawOverlay(
            isActiveProvider = { measureMode == MeasureMode.FREEHAND_POLYLINE },
            onPointAdded = { gp ->
                measurePoints.add(gp)
                redrawAllOverlays()
                updateMeasureBanner()
            }
        )
        map.overlays.add(freehandOverlay)

        // Live tracking polyline overlay
        liveTrackPolyline = Polyline(map).apply {
            outlinePaint.color = Color.parseColor("#FF1744")
            outlinePaint.strokeWidth = 8f
            infoWindow = null
        }
        map.overlays.add(liveTrackPolyline)

        // Navigation stakeout guiding line overlay
        navLineOverlay = Polyline(map).apply {
            outlinePaint.color = Color.parseColor("#FFAB00")
            outlinePaint.strokeWidth = 7f
            outlinePaint.pathEffect = DashPathEffect(floatArrayOf(22f, 14f), 0f)
            infoWindow = null
        }
        map.overlays.add(navLineOverlay)

        map.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                if (useCrosshairCoord) updateHud()
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                if (useCrosshairCoord) updateHud()
                return false
            }
        })
    }

    private fun enableMyLocationOverlay() {
        if (myLocationOverlay != null) return
        val overlay = MyLocationNewOverlay(GpsMyLocationProvider(this), binding.mapView)
        overlay.enableMyLocation()
        binding.mapView.overlays.add(overlay)
        myLocationOverlay = overlay
    }

    private fun updateCoordToggleUi() {
        binding.tvCoordSourceToggle.text = if (useCrosshairCoord) "NGUỒN: TÂM +" else "NGUỒN: GPS"
        binding.tvCoordSourceToggle.setBackgroundColor(
            Color.parseColor(if (useCrosshairCoord) "#E65100" else "#0D47A1")
        )
    }

    private fun setupButtons() {
        binding.tvCoordSourceToggle.setOnClickListener {
            useCrosshairCoord = !useCrosshairCoord
            updateCoordToggleUi()
            updateHud()
        }

        // Tap HUD coordinates to copy VN-2000 X, Y, H quickly
        binding.hudCard.setOnClickListener {
            val c = getCurrentCaptureCoord()
            val vn = Vn2000Projection.wgs84ToVn2000(c.lat, c.lon, c.alt, vnParams)
            val clipText = String.format(
                Locale.US,
                "VN-2000 (%s): X=%.3f, Y=%.3f, H=%.1fm | WGS84: %.6f, %.6f",
                vnParams.zoneName, vn.xNorthing, vn.yEasting, c.alt, c.lat, c.lon
            )
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("VN2000", clipText))
            Toast.makeText(this, "Đã copy tọa độ VN-2000!", Toast.LENGTH_SHORT).show()
        }

        // Compass tap: toggle rotating map with compass / reset North-up
        binding.compassCard.setOnClickListener {
            rotateMapWithCompass = !rotateMapWithCompass
            if (!rotateMapWithCompass) {
                binding.mapView.mapOrientation = 0f
                Toast.makeText(this, "La bàn: Đã khóa hướng Bắc lên trên.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "La bàn: Đang xoay bản đồ theo hướng điện thoại.", Toast.LENGTH_SHORT).show()
            }
        }

        // Author credit tap -> About Dialog (Item 11)
        binding.tvAuthorBadge.setOnClickListener { showAboutDialog() }

        // Camera button (Item 4): short click = quick auto-save, long click = camera settings
        binding.btnQuickCamera.setOnClickListener { startQuickWatermarkedPhoto() }
        binding.btnQuickCamera.setOnLongClickListener {
            showCameraQuickSettingsDialog()
            true
        }

        // Search Coordinate & Navigation button (Item 6)
        binding.btnSearchCoord.setOnClickListener { showSearchCoordDialog() }

        // 3D HD Terrain Viewer button (Item 8)
        binding.btnView3D.setOnClickListener { open3DMapActivity() }

        binding.btnMyLocation.setOnClickListener {
            val loc = lastLocation
            if (loc != null) {
                binding.mapView.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
                if (binding.mapView.zoomLevelDouble < 17.0) {
                    binding.mapView.controller.setZoom(18.0)
                }
                if (TrackingState.isRecording) {
                    uiConfig = uiConfig.copy(autoFollowTracking = true)
                    SurveyStorage.saveUiConfig(this, uiConfig)
                    updateTrackingUi()
                }
            } else {
                Toast.makeText(this, "Đang chờ tín hiệu GPS...", Toast.LENGTH_SHORT).show()
                requestPermissionsIfNeeded()
            }
        }

        // Contour toggle
        binding.btnContourToggle.setOnClickListener {
            contourConfig = contourConfig.copy(enabled = !contourConfig.enabled)
            SurveyStorage.saveContourConfig(this, contourConfig)
            applyContourOverlay()
            val msg = if (contourConfig.enabled) {
                "Đã BẬT lớp Đường đồng mức (${contourConfig.opacityPercent}%). Nhấn giữ nút để đổi nguồn/độ đậm."
            } else {
                "Đã TẮT lớp Đường đồng mức."
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        binding.btnContourToggle.setOnLongClickListener {
            showContourOptionsDialog()
            true
        }

        binding.btnMapLayers.setOnClickListener { showMapLayerDialog() }
        binding.btnOfflineDownload.setOnClickListener { showOfflineDownloadDialog() }
        binding.btnSettings.setOnClickListener { showSettingsDialog() }

        binding.btnAddPoint.setOnClickListener { showAddWaypointDialog() }
        binding.btnTracking.setOnClickListener { handleTrackingButtonClick() }
        binding.btnMeasure.setOnClickListener { showMeasureDrawMenu() }
        binding.btnImportExport.setOnClickListener { showImportExportDialog() }
        binding.btnDataList.setOnClickListener { showDataListDialog() }

        // Navigation Banner Buttons (Item 6)
        binding.btnNavGoogleMaps.setOnClickListener {
            navTarget?.let { openGoogleMapsDirections(it.lat, it.lon) }
        }
        binding.btnNavStop.setOnClickListener {
            stopNavigation()
        }

        // Tracking Banner Buttons
        binding.btnPauseTrack.setOnClickListener {
            val action = if (TrackingState.isPaused) TrackingService.ACTION_RESUME else TrackingService.ACTION_PAUSE
            sendTrackingCommand(action)
        }
        binding.btnTrackFollow.setOnClickListener {
            uiConfig = uiConfig.copy(autoFollowTracking = !uiConfig.autoFollowTracking)
            SurveyStorage.saveUiConfig(this, uiConfig)
            updateTrackingUi()
            if (uiConfig.autoFollowTracking) {
                lastLocation?.let { binding.mapView.controller.animateTo(GeoPoint(it.latitude, it.longitude)) }
            }
        }
        binding.btnStopSaveTrack.setOnClickListener { showSaveTrackDialog() }
        binding.btnCancelTrack.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Hủy tuyến đang ghi?")
                .setMessage("Toàn bộ ${TrackingState.points.size} điểm vừa ghi sẽ bị xóa.")
                .setPositiveButton("Hủy bỏ") { _, _ ->
                    sendTrackingCommand(TrackingService.ACTION_STOP)
                    TrackingState.clear()
                    updateTrackingUi()
                }
                .setNegativeButton("Tiếp tục ghi", null)
                .show()
        }

        // Measure / Freehand Banner Buttons
        binding.btnMeasureAddCenter.setOnClickListener {
            val c = binding.mapView.mapCenter
            measurePoints.add(GeoPoint(c.latitude, c.longitude))
            redrawAllOverlays()
            updateMeasureBanner()
        }
        binding.btnMeasureUndo.setOnClickListener {
            if (measurePoints.isNotEmpty()) {
                if (measureMode == MeasureMode.FREEHAND_POLYLINE && measurePoints.size > 5) {
                    repeat(5) { if (measurePoints.isNotEmpty()) measurePoints.removeAt(measurePoints.size - 1) }
                } else {
                    measurePoints.removeAt(measurePoints.size - 1)
                }
                redrawAllOverlays()
                updateMeasureBanner()
            }
        }
        binding.btnMeasureSave.setOnClickListener { showSaveMeasureDialog() }
        binding.btnMeasureClose.setOnClickListener {
            exitMeasureMode()
        }
    }

    // ==================== LONG PRESS QUICK MENU ====================
    private fun showMapLongPressMenu(p: GeoPoint) {
        val vn = Vn2000Projection.wgs84ToVn2000(p.latitude, p.longitude, 0.0, vnParams)
        val title = String.format(Locale.US, "X: %.2f  |  Y: %.2f", vn.xNorthing, vn.yEasting)
        val items = arrayOf(
            "📍 Chấm điểm mốc tại vị trí này",
            "🧭 Chỉ đường tới đây (Thực địa + Google Maps)",
            "📋 Copy tọa độ VN-2000 vị trí này"
        )
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showAddWaypointDialog(forcedGeoPoint = p)
                    1 -> startNavigation("Điểm chọn trên bản đồ", p.latitude, p.longitude)
                    2 -> {
                        val txt = String.format(Locale.US, "X=%.3f, Y=%.3f (WGS84: %.6f, %.6f)", vn.xNorthing, vn.yEasting, p.latitude, p.longitude)
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("VN2000", txt))
                        Toast.makeText(this, "Đã copy tọa độ!", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    // ==================== SEARCH COORDINATE & NAVIGATION (ITEM 6) ====================
    private fun showSearchCoordDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 20, 44, 12)
        }

        val rg = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbVn = RadioButton(this).apply { id = View.generateViewId(); text = "VN-2000 (${vnParams.centralMeridianDeg}°)"; isChecked = true }
        val rbWgs = RadioButton(this).apply { id = View.generateViewId(); text = "WGS84 (Lat, Lon)" }
        rg.addView(rbVn)
        rg.addView(rbWgs)
        box.addView(rg)

        val tvLabel1 = TextView(this).apply { text = "Tọa độ X (Bắc - VD: 2477628.0):"; setPadding(0, 12, 0, 2) }
        val et1 = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            hint = "VD: 2477628.0"
        }
        val tvLabel2 = TextView(this).apply { text = "Tọa độ Y (Đông - VD: 548218.0):"; setPadding(0, 10, 0, 2) }
        val et2 = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            hint = "VD: 548218.0"
        }
        val etLabel = EditText(this).apply {
            hint = "Tên điểm tìm (tùy chọn, VD: Moc_M1)"
        }

        rg.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == rbVn.id) {
                tvLabel1.text = "Tọa độ X (Bắc - VD: 2477628.0):"
                et1.hint = "VD: 2477628.0"
                tvLabel2.text = "Tọa độ Y (Đông - VD: 548218.0):"
                et2.hint = "VD: 548218.0"
            } else {
                tvLabel1.text = "Vĩ độ Latitude (VD: 22.3964):"
                et1.hint = "VD: 22.3964"
                tvLabel2.text = "Kinh độ Longitude (VD: 103.4702):"
                et2.hint = "VD: 103.4702"
            }
        }

        box.addView(tvLabel1); box.addView(et1)
        box.addView(tvLabel2); box.addView(et2)
        box.addView(TextView(this).apply { text = "Tên gợi nhớ:"; setPadding(0, 10, 0, 2) })
        box.addView(etLabel)

        fun parseTarget(): Triple<String, Double, Double>? {
            val v1 = et1.text.toString().trim().replace(",", ".").toDoubleOrNull()
            val v2 = et2.text.toString().trim().replace(",", ".").toDoubleOrNull()
            if (v1 == null || v2 == null) {
                Toast.makeText(this, "Vui lòng nhập đủ 2 số tọa độ hợp lệ!", Toast.LENGTH_SHORT).show()
                return null
            }
            val name = etLabel.text.toString().trim().ifBlank { "Điểm tìm kiếm" }
            return if (rbVn.isChecked) {
                // Auto-detect if user accidentally swapped X and Y (VN Northing is > 800,000, Easting is < 900,000)
                val xN = if (v1 < 950000.0 && v2 > 1000000.0) v2 else v1
                val yE = if (v1 < 950000.0 && v2 > 1000000.0) v1 else v2
                val wgs = Vn2000Projection.vn2000ToWgs84(xN, yE, 0.0, vnParams)
                Triple(name, wgs.lat, wgs.lon)
            } else {
                Triple(name, v1, v2)
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Tìm tọa độ & Chỉ đường")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("🧭 Tìm & Chỉ đường") { _, _ ->
                parseTarget()?.let { (name, lat, lon) ->
                    focusSearchMarker(name, lat, lon)
                    startNavigation(name, lat, lon)
                }
            }
            .setNeutralButton("📍 Chỉ xem trên bản đồ") { _, _ ->
                parseTarget()?.let { (name, lat, lon) ->
                    focusSearchMarker(name, lat, lon)
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun focusSearchMarker(name: String, lat: Double, lon: Double) {
        val map = binding.mapView
        searchTargetMarker?.let { map.overlays.remove(it) }
        val gp = GeoPoint(lat, lon)
        val m = Marker(map).apply {
            position = gp
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            icon = ContextCompat.getDrawable(this@MainActivity, R.drawable.ic_pin_target)
            title = name
            setOnMarkerClickListener { _, _ ->
                startNavigation(name, lat, lon)
                true
            }
        }
        map.overlays.add(m)
        searchTargetMarker = m
        map.controller.animateTo(gp)
        map.controller.setZoom(17.5)
        map.invalidate()
    }

    private fun startNavigation(name: String, targetLat: Double, targetLon: Double) {
        navTarget = NavTarget(name, targetLat, targetLon)
        focusSearchMarker(name, targetLat, targetLon)
        updateNavigationUi()
        Toast.makeText(this, "Đang chỉ đường tới: $name", Toast.LENGTH_SHORT).show()
    }

    private fun stopNavigation() {
        navTarget = null
        binding.navBanner.visibility = View.GONE
        navLineOverlay?.setPoints(emptyList())
        searchTargetMarker?.let {
            binding.mapView.overlays.remove(it)
            searchTargetMarker = null
        }
        binding.mapView.invalidate()
    }

    private fun updateNavigationUi() {
        val target = navTarget
        if (target == null) {
            binding.navBanner.visibility = View.GONE
            navLineOverlay?.setPoints(emptyList())
            return
        }
        binding.navBanner.visibility = View.VISIBLE
        val loc = lastLocation
        if (loc == null) {
            binding.tvNavInfo.text = "🧭 Đích: ${target.name}\nĐang chờ tín hiệu GPS để tính khoảng cách..."
            navLineOverlay?.setPoints(emptyList())
            return
        }

        val dist = Vn2000Projection.distanceMeters(loc.latitude, loc.longitude, target.lat, target.lon)
        val bearing = Vn2000Projection.bearingDegrees(loc.latitude, loc.longitude, target.lat, target.lon)
        val dirStr = Vn2000Projection.cardinalDirectionVi(bearing)
        val vnMe = Vn2000Projection.wgs84ToVn2000(loc.latitude, loc.longitude, loc.altitude, vnParams)
        val vnDst = Vn2000Projection.wgs84ToVn2000(target.lat, target.lon, 0.0, vnParams)
        val dx = vnDst.xNorthing - vnMe.xNorthing
        val dy = vnDst.yEasting - vnMe.yEasting

        val distStr = if (dist >= 1000.0) String.format(Locale.US, "%.3f km", dist / 1000.0)
        else String.format(Locale.US, "%.1f m", dist)

        binding.tvNavInfo.text = String.format(
            Locale.US,
            "🧭 Đích: %s | Cách: %s • Hướng: %.0f° (%s)\ndX: %+.1fm | dY: %+.1fm",
            target.name, distStr, bearing, dirStr, dx, dy
        )

        navLineOverlay?.setPoints(listOf(GeoPoint(loc.latitude, loc.longitude), GeoPoint(target.lat, target.lon)))
        binding.mapView.invalidate()
    }

    private fun openGoogleMapsDirections(lat: Double, lon: Double) {
        val navUri = Uri.parse(String.format(Locale.US, "google.navigation:q=%.6f,%.6f", lat, lon))
        val intent = Intent(Intent.ACTION_VIEW, navUri).apply { setPackage("com.google.android.apps.maps") }
        try {
            startActivity(intent)
        } catch (_: Exception) {
            val webUri = Uri.parse(String.format(Locale.US, "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f", lat, lon))
            startActivity(Intent(Intent.ACTION_VIEW, webUri))
        }
    }

    // ==================== 3D HD TERRAIN VIEWER (ITEM 8) ====================
    private fun open3DMapActivity() {
        val center = binding.mapView.mapCenter
        val geoJson = buildGeoJsonFor3D()
        val intent = Intent(this, Map3DActivity::class.java).apply {
            putExtra(Map3DActivity.EXTRA_LAT, center.latitude)
            putExtra(Map3DActivity.EXTRA_LON, center.longitude)
            putExtra(Map3DActivity.EXTRA_ZOOM, binding.mapView.zoomLevelDouble)
            putExtra(Map3DActivity.EXTRA_GEOJSON, geoJson)
            putExtra(Map3DActivity.EXTRA_KEEP_SCREEN, uiConfig.keepScreenOn)
        }
        startActivity(intent)
    }

    private fun colorToHex(c: Int): String = String.format(Locale.US, "#%06X", 0xFFFFFF and c)

    private fun buildGeoJsonFor3D(): String {
        val features = JSONArray()

        for (pt in surveyPoints) {
            features.put(JSONObject().apply {
                put("type", "Feature")
                put("properties", JSONObject().apply { put("name", pt.name); put("color", "#FF1744") })
                put("geometry", JSONObject().apply {
                    put("type", "Point")
                    put("coordinates", JSONArray().apply { put(pt.lon); put(pt.lat) })
                })
            })
        }

        for (trk in surveyTracks) {
            if (trk.points.size < 2) continue
            val coords = JSONArray()
            for (tp in trk.points) coords.put(JSONArray().apply { put(tp.lon); put(tp.lat) })
            if (trk.isPolygon && trk.points.size >= 3) {
                val first = trk.points.first()
                coords.put(JSONArray().apply { put(first.lon); put(first.lat) })
                features.put(JSONObject().apply {
                    put("type", "Feature")
                    put("properties", JSONObject().apply { put("name", trk.name); put("color", colorToHex(trk.colorInt)) })
                    put("geometry", JSONObject().apply {
                        put("type", "Polygon")
                        put("coordinates", JSONArray().apply { put(coords) })
                    })
                })
            } else {
                features.put(JSONObject().apply {
                    put("type", "Feature")
                    put("properties", JSONObject().apply { put("name", trk.name); put("color", colorToHex(trk.colorInt)) })
                    put("geometry", JSONObject().apply {
                        put("type", "LineString")
                        put("coordinates", coords)
                    })
                })
            }
        }

        // Limit imported features in 3D payload to avoid Intent size cap (~300 features max)
        var impCount = 0
        for (layer in importedLayers) {
            if (!layer.visible) continue
            for (l in layer.lines) {
                if (impCount++ > 300 || l.coords.size < 2) break
                val arr = JSONArray()
                for (c in l.coords) arr.put(JSONArray().apply { put(c.lon); put(c.lat) })
                features.put(JSONObject().apply {
                    put("type", "Feature")
                    put("properties", JSONObject().apply { put("name", l.name); put("color", colorToHex(l.colorInt)) })
                    put("geometry", JSONObject().apply { put("type", "LineString"); put("coordinates", arr) })
                })
            }
            for (p in layer.polygons) {
                if (impCount++ > 300 || p.coords.size < 3) break
                val arr = JSONArray()
                for (c in p.coords) arr.put(JSONArray().apply { put(c.lon); put(c.lat) })
                arr.put(JSONArray().apply { put(p.coords.first().lon); put(p.coords.first().lat) })
                features.put(JSONObject().apply {
                    put("type", "Feature")
                    put("properties", JSONObject().apply { put("name", p.name); put("color", colorToHex(p.strokeColorInt)) })
                    put("geometry", JSONObject().apply { put("type", "Polygon"); put("coordinates", JSONArray().apply { put(arr) }) })
                })
            }
        }

        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    // ==================== CONTOUR OVERLAY ====================
    private fun applyContourOverlay() {
        val map = binding.mapView
        contourOverlay?.let { map.overlays.remove(it) }
        contourTileProvider?.detach()
        contourOverlay = null
        contourTileProvider = null

        if (contourConfig.enabled) {
            val tileSource = CustomTileSources.contourSourceByIndex(contourConfig.sourceIndex)
            val provider = MapTileProviderBasic(applicationContext, tileSource)
            val alpha = (contourConfig.opacityPercent.coerceIn(20, 100) / 100f)
            val cm = ColorMatrix().apply { setScale(1f, 1f, 1f, alpha) }
            val overlay = TilesOverlay(provider, applicationContext).apply {
                loadingBackgroundColor = Color.TRANSPARENT
                loadingLineColor = Color.TRANSPARENT
                setColorFilter(ColorMatrixColorFilter(cm))
            }
            val insertIdx = if (map.overlays.isNotEmpty()) 1 else 0
            map.overlays.add(insertIdx, overlay)
            contourTileProvider = provider
            contourOverlay = overlay
            binding.btnContourToggle.setBackgroundResource(R.drawable.bg_fab_active)
        } else {
            binding.btnContourToggle.setBackgroundResource(R.drawable.bg_fab_circle)
        }
        map.invalidate()
    }

    private fun showContourOptionsDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val cbEnable = CheckBox(this).apply {
            text = "Bật lớp phủ Đường đồng mức / Đổ bóng 3D"
            isChecked = contourConfig.enabled
        }
        box.addView(cbEnable)

        box.addView(TextView(this).apply { text = "Nguồn lớp phủ:"; setPadding(0, 16, 0, 6) })
        val spSource = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, CustomTileSources.CONTOUR_OVERLAY_NAMES)
            setSelection(contourConfig.sourceIndex.coerceIn(0, CustomTileSources.CONTOUR_OVERLAY_NAMES.lastIndex))
        }
        box.addView(spSource)

        val opacityLevels = arrayOf("35% (Mờ nhẹ - nhìn rõ ảnh vệ tinh)", "50% (Cân bằng - khuyên dùng)", "70% (Đậm rõ)", "100% (Phủ kín)")
        val opacityValues = intArrayOf(35, 50, 70, 100)
        box.addView(TextView(this).apply { text = "Độ đậm lớp phủ:"; setPadding(0, 16, 0, 6) })
        val spOpacity = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, opacityLevels)
            val curIdx = opacityValues.indexOfFirst { it >= contourConfig.opacityPercent }.let { if (it < 0) 1 else it }
            setSelection(curIdx)
        }
        box.addView(spOpacity)

        AlertDialog.Builder(this)
            .setTitle("Tùy chọn Đường đồng mức & Đổ bóng 3D")
            .setView(box)
            .setPositiveButton("Áp dụng") { _, _ ->
                contourConfig = ContourConfig(
                    enabled = cbEnable.isChecked,
                    sourceIndex = spSource.selectedItemPosition,
                    opacityPercent = opacityValues[spOpacity.selectedItemPosition]
                )
                SurveyStorage.saveContourConfig(this, contourConfig)
                applyContourOverlay()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ==================== QUICK AUTO-SAVE CAMERA (ITEM 4) ====================
    private data class QuadCoord(
        val lat: Double,
        val lon: Double,
        val alt: Double,
        val acc: Float,
        val isCrosshair: Boolean
    )

    private fun getCurrentCaptureCoord(): QuadCoord {
        return if (useCrosshairCoord || lastLocation == null) {
            val c = binding.mapView.mapCenter
            QuadCoord(c.latitude, c.longitude, 0.0, 0f, true)
        } else {
            val loc = lastLocation!!
            QuadCoord(loc.latitude, loc.longitude, loc.altitude, loc.accuracy, false)
        }
    }

    private fun startQuickWatermarkedPhoto() {
        // For field photos, prefer live GPS position if available, else map center
        val loc = lastLocation
        val coord = if (loc != null) {
            QuadCoord(loc.latitude, loc.longitude, loc.altitude, loc.accuracy, false)
        } else {
            val c = binding.mapView.mapCenter
            QuadCoord(c.latitude, c.longitude, 0.0, 0f, true)
        }
        val captureTime = System.currentTimeMillis()
        launchRawCamera { rawFile ->
            if (cameraConfig.quickAutoSave) {
                // Auto watermark & auto save immediately with zero popups!
                Toast.makeText(this, "Đang tự đóng dấu & lưu ảnh...", Toast.LENGTH_SHORT).show()
                bgExecutor.execute {
                    try {
                        val safePrefix = PhotoWatermarkHelper.sanitizePrefix(cameraConfig.prefix)
                        val seq = SurveyStorage.nextPhotoSequence(this, safePrefix)
                        val resolvedAddr = if (cameraConfig.autoFetchAddress) {
                            PhotoWatermarkHelper.resolveAddressSync(this, coord.lat, coord.lon).ifBlank { cameraConfig.defaultLocation }
                        } else {
                            cameraConfig.defaultLocation
                        }
                        val meta = WatermarkMeta(
                            prefix = cameraConfig.prefix,
                            timestamp = captureTime,
                            lat = coord.lat,
                            lon = coord.lon,
                            alt = coord.alt,
                            accuracy = coord.acc,
                            locationName = resolvedAddr,
                            note = cameraConfig.defaultNote
                        )
                        val res = PhotoWatermarkHelper.applyWatermarkAndSave(this, rawFile, meta, vnParams, seq)
                        val ptName = "${safePrefix}_${String.format(Locale.US, "%03d", seq)}"
                        runOnUiThread {
                            if (cameraConfig.autoCreatePoint) {
                                surveyPoints.add(
                                    SurveyPoint(
                                        name = ptName,
                                        lat = coord.lat,
                                        lon = coord.lon,
                                        alt = coord.alt,
                                        accuracy = coord.acc,
                                        locationText = resolvedAddr,
                                        note = cameraConfig.defaultNote,
                                        photoPath = res.appFilePath,
                                        timestamp = captureTime
                                    )
                                )
                                SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                                redrawAllOverlays()
                            }
                            Toast.makeText(this, "✓ Đã tự lưu: ${res.fileName}", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Lỗi lưu ảnh: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } else {
                showCameraConfirmDialog(rawFile, coord, captureTime)
            }
        }
    }

    private fun showCameraConfirmDialog(rawFile: File, coord: QuadCoord, captureTime: Long) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 20, 44, 12)
        }
        val etPrefix = EditText(this).apply { hint = "Tiền tố tên file"; setText(cameraConfig.prefix) }
        val etLoc = EditText(this).apply { hint = "Địa điểm"; setText(cameraConfig.defaultLocation) }
        val etNote = EditText(this).apply { hint = "Ghi chú in trên ảnh"; setText(cameraConfig.defaultNote) }
        box.addView(TextView(this).apply { text = "Tiền tố tên file:" }); box.addView(etPrefix)
        box.addView(TextView(this).apply { text = "Địa điểm:"; setPadding(0, 8, 0, 0) }); box.addView(etLoc)
        box.addView(TextView(this).apply { text = "Ghi chú:"; setPadding(0, 8, 0, 0) }); box.addView(etNote)

        AlertDialog.Builder(this)
            .setTitle("Lưu ảnh có đóng dấu tọa độ")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Lưu") { _, _ ->
                val pref = etPrefix.text.toString().trim().ifBlank { "KhaoSat" }
                val locText = etLoc.text.toString().trim()
                val noteText = etNote.text.toString().trim()
                cameraConfig = cameraConfig.copy(prefix = pref, defaultLocation = locText, defaultNote = noteText)
                SurveyStorage.saveCameraConfig(this, cameraConfig)
                bgExecutor.execute {
                    val safePref = PhotoWatermarkHelper.sanitizePrefix(pref)
                    val seq = SurveyStorage.nextPhotoSequence(this, safePref)
                    val meta = WatermarkMeta(pref, captureTime, coord.lat, coord.lon, coord.alt, coord.acc, locText, noteText)
                    val res = PhotoWatermarkHelper.applyWatermarkAndSave(this, rawFile, meta, vnParams, seq)
                    val ptName = "${safePref}_${String.format(Locale.US, "%03d", seq)}"
                    runOnUiThread {
                        if (cameraConfig.autoCreatePoint) {
                            surveyPoints.add(SurveyPoint(name = ptName, lat = coord.lat, lon = coord.lon, alt = coord.alt, accuracy = coord.acc, locationText = locText, note = noteText, photoPath = res.appFilePath, timestamp = captureTime))
                            SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                            redrawAllOverlays()
                        }
                        Toast.makeText(this, "✓ Đã lưu: ${res.fileName}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Hủy") { _, _ -> if (rawFile.exists()) rawFile.delete() }
            .show()
    }

    private fun showCameraQuickSettingsDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 20, 44, 12)
        }
        val cbAuto = CheckBox(this).apply {
            text = "Chụp nhanh tự động lưu ngay (không hỏi lại)"
            isChecked = cameraConfig.quickAutoSave
        }
        val cbAutoAddr = CheckBox(this).apply {
            text = "Tự động lấy tên địa điểm GPS khi có mạng"
            isChecked = cameraConfig.autoFetchAddress
        }
        val cbAutoPt = CheckBox(this).apply {
            text = "Tự động chấm thành điểm mốc trên bản đồ"
            isChecked = cameraConfig.autoCreatePoint
        }
        val etPref = EditText(this).apply { hint = "VD: Km3_SatLo, CongHop..."; setText(cameraConfig.prefix) }
        val etLoc = EditText(this).apply { hint = "Địa điểm mặc định (khi mất sóng)"; setText(cameraConfig.defaultLocation) }
        val etNote = EditText(this).apply { hint = "Ghi chú cố định in trên nền ảnh..."; setText(cameraConfig.defaultNote) }

        box.addView(cbAuto)
        box.addView(cbAutoAddr)
        box.addView(cbAutoPt)
        box.addView(TextView(this).apply { text = "Tiền tố tên file ảnh:"; setPadding(0, 10, 0, 2) }); box.addView(etPref)
        box.addView(TextView(this).apply { text = "Địa điểm mặc định:"; setPadding(0, 8, 0, 2) }); box.addView(etLoc)
        box.addView(TextView(this).apply { text = "Ghi chú in trên ảnh:"; setPadding(0, 8, 0, 2) }); box.addView(etNote)

        AlertDialog.Builder(this)
            .setTitle("Cài đặt Chụp ảnh hiện trường")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Lưu") { _, _ ->
                cameraConfig = CameraConfig(
                    quickAutoSave = cbAuto.isChecked,
                    prefix = etPref.text.toString().trim().ifBlank { "KhaoSat" },
                    defaultNote = etNote.text.toString().trim(),
                    defaultLocation = etLoc.text.toString().trim().ifBlank { "Lai Châu" },
                    autoFetchAddress = cbAutoAddr.isChecked,
                    autoCreatePoint = cbAutoPt.isChecked
                )
                SurveyStorage.saveCameraConfig(this, cameraConfig)
                Toast.makeText(this, "Đã lưu cấu hình chụp ảnh (${cameraConfig.prefix})!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun launchRawCamera(onRawCaptured: (File) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 201)
            Toast.makeText(this, "Vui lòng cấp quyền Camera rồi bấm chụp lại.", Toast.LENGTH_SHORT).show()
            return
        }
        val tmpDir = File(cacheDir, "raw_photos").apply { if (!exists()) mkdirs() }
        val tmpFile = File(tmpDir, "RAW_${System.currentTimeMillis()}.jpg")
        pendingRawPhotoFile = tmpFile
        pendingRawPhotoCallback = onRawCaptured
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", tmpFile)
        takePictureLauncher.launch(uri)
    }

    // ==================== PERMISSIONS & LOCATION ====================
    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (!hasLocationPermission()) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permLauncher.launch(needed.toTypedArray())
        } else {
            startUiLocationUpdates()
            enableMyLocationOverlay()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startUiLocationUpdates() {
        if (!hasLocationPermission()) return
        stopUiLocationUpdates()
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1500L)
            .setMinUpdateIntervalMillis(1000L)
            .build()
        uiLocationCallback = object : LocationCallback() {
            override fun onLocationResult(res: LocationResult) {
                val loc = res.lastLocation ?: return
                lastLocation = loc
                if (!hasCenteredOnGps) {
                    hasCenteredOnGps = true
                    binding.mapView.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
                    binding.mapView.controller.setZoom(17.5)
                }
                if (TrackingState.isRecording && !TrackingState.isPaused && uiConfig.autoFollowTracking) {
                    binding.mapView.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
                }
                updateHud()
                updateNavigationUi()
            }
        }
        fusedClient.requestLocationUpdates(req, uiLocationCallback!!, Looper.getMainLooper())
    }

    private fun stopUiLocationUpdates() {
        uiLocationCallback?.let {
            fusedClient.removeLocationUpdates(it)
            uiLocationCallback = null
        }
    }

    // ==================== HUD & OVERLAYS (ITEMS 3 & 5) ====================
    private fun updateZoneHeader() {
        binding.tvZoneInfo.text = "VN-2000 | ${vnParams.zoneName}"
    }

    private fun updateHud() {
        val lat: Double
        val lon: Double
        val alt: Double
        val accText: String

        if (useCrosshairCoord) {
            val center = binding.mapView.mapCenter
            lat = center.latitude
            lon = center.longitude
            alt = 0.0
            accText = "Tâm chữ thập (+)"
        } else {
            val loc = lastLocation
            if (loc == null) {
                binding.tvVn2000XY.text = "X: ---.---   Y: ---.---"
                binding.tvWgsAndAlt.text = "Đang bắt tín hiệu vệ tinh GPS..."
                return
            }
            lat = loc.latitude
            lon = loc.longitude
            alt = loc.altitude
            accText = String.format(Locale.US, "H: %.1fm | ±%.1fm", alt, loc.accuracy)
        }

        val vn = Vn2000Projection.wgs84ToVn2000(lat, lon, alt, vnParams)
        binding.tvVn2000XY.text = String.format(Locale.US, "X: %.3f   Y: %.3f", vn.xNorthing, vn.yEasting)
        binding.tvWgsAndAlt.text = String.format(Locale.US, "%s | %.6f°, %.6f°", accText, lat, lon)
    }

    private fun tintedPinDrawable(colorInt: Int): android.graphics.drawable.Drawable? {
        val base = ContextCompat.getDrawable(this, R.drawable.ic_pin_red)?.constantState?.newDrawable()?.mutate() ?: return null
        DrawableCompat.setTint(DrawableCompat.wrap(base), colorInt)
        return base
    }

    private fun redrawAllOverlays() {
        val map = binding.mapView
        for (ov in dataOverlays) {
            map.overlays.remove(ov)
        }
        dataOverlays.clear()

        val labelItems = mutableListOf<MapLabelItem>()

        // 1. Imported KMZ/KML/DXF layers WITH ORIGINAL COLORS (Item 5) + CLICKABLE PROPERTIES (Item 3)
        for (layer in importedLayers) {
            if (!layer.visible) continue
            for (polyItem in layer.polygons) {
                val poly = Polygon(map).apply {
                    points = polyItem.coords.map { GeoPoint(it.lat, it.lon) }
                    fillPaint.color = polyItem.fillColorInt
                    outlinePaint.color = polyItem.strokeColorInt
                    outlinePaint.strokeWidth = polyItem.strokeWidth
                    title = polyItem.name
                    infoWindow = null
                    setOnClickListener { _, _, _ ->
                        showImportedPolygonProperties(polyItem, layer.name)
                        true
                    }
                }
                map.overlays.add(poly)
                dataOverlays.add(poly)
            }
            for (lineItem in layer.lines) {
                val pl = Polyline(map).apply {
                    setPoints(lineItem.coords.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.color = lineItem.colorInt
                    outlinePaint.strokeWidth = lineItem.strokeWidth
                    title = lineItem.name
                    infoWindow = null
                    setOnClickListener { _, _, _ ->
                        showImportedLineProperties(lineItem, layer.name)
                        true
                    }
                }
                map.overlays.add(pl)
                dataOverlays.add(pl)
            }
            if (uiConfig.showKmzPoints) {
                for (ptItem in layer.points) {
                    val gp = GeoPoint(ptItem.point.lat, ptItem.point.lon)
                    val m = Marker(map).apply {
                        position = gp
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        icon = tintedPinDrawable(ptItem.colorInt)
                        title = ptItem.point.name
                        infoWindow = null
                        setOnMarkerClickListener { _, _ ->
                            showPointDetailDialog(ptItem.point, isImported = true)
                            true
                        }
                    }
                    map.overlays.add(m)
                    dataOverlays.add(m)
                }
            }
            if (uiConfig.showKmzLabels) {
                for (ptItem in layer.points) {
                    labelItems.add(MapLabelItem(ptItem.point.name, GeoPoint(ptItem.point.lat, ptItem.point.lon), ptItem.colorInt))
                }
            }
        }

        // 2. Saved tracks & polygons — DIRECTLY CLICKABLE ON MAP (Item 3)
        for (trk in surveyTracks) {
            val gpts = trk.points.map { GeoPoint(it.lat, it.lon) }
            if (gpts.size < 2) continue
            if (trk.isPolygon && gpts.size >= 3) {
                val poly = Polygon(map).apply {
                    points = gpts
                    fillPaint.color = Color.argb(65, Color.red(trk.colorInt), Color.green(trk.colorInt), Color.blue(trk.colorInt))
                    outlinePaint.color = trk.colorInt
                    outlinePaint.strokeWidth = 5.5f
                    title = trk.name
                    infoWindow = null
                    setOnClickListener { _, _, _ ->
                        showTrackOptionsDialog(trk)
                        true
                    }
                }
                map.overlays.add(poly)
                dataOverlays.add(poly)
            } else {
                val pl = Polyline(map).apply {
                    setPoints(gpts)
                    outlinePaint.color = trk.colorInt
                    outlinePaint.strokeWidth = 6.5f
                    title = trk.name
                    infoWindow = null
                    setOnClickListener { _, _, _ ->
                        showTrackOptionsDialog(trk)
                        true
                    }
                }
                map.overlays.add(pl)
                dataOverlays.add(pl)
            }
        }

        // 3. Saved waypoints (Red Pins)
        val redIcon = ContextCompat.getDrawable(this, R.drawable.ic_pin_red)
        for (pt in surveyPoints) {
            val m = Marker(map).apply {
                position = GeoPoint(pt.lat, pt.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                icon = redIcon
                title = pt.name
                infoWindow = null
                setOnMarkerClickListener { _, _ ->
                    showPointDetailDialog(pt, isImported = false)
                    true
                }
            }
            map.overlays.add(m)
            dataOverlays.add(m)
        }

        // 4. Optional KMZ Text Labels Overlay (Item 5: completely disabled when showKmzLabels == false)
        if (uiConfig.showKmzLabels && labelItems.isNotEmpty()) {
            val lblOverlay = KmzLabelOverlay(labelItems)
            map.overlays.add(lblOverlay)
            dataOverlays.add(lblOverlay)
        }

        // 5. Measure / Freehand overlay (Orange / Cyan)
        if (measureMode != MeasureMode.NONE && measurePoints.isNotEmpty()) {
            if (measureMode == MeasureMode.AREA && measurePoints.size >= 3) {
                val poly = Polygon(map).apply {
                    points = measurePoints.toList()
                    fillPaint.color = Color.argb(65, 255, 111, 0)
                    outlinePaint.color = Color.parseColor("#FF9100")
                    outlinePaint.strokeWidth = 5.5f
                    infoWindow = null
                }
                map.overlays.add(poly)
                dataOverlays.add(poly)
            } else if (measurePoints.size >= 2) {
                val pl = Polyline(map).apply {
                    setPoints(measurePoints.toList())
                    outlinePaint.color = if (measureMode == MeasureMode.FREEHAND_POLYLINE) Color.parseColor("#00E5FF") else Color.parseColor("#FF9100")
                    outlinePaint.strokeWidth = 6.5f
                    infoWindow = null
                }
                map.overlays.add(pl)
                dataOverlays.add(pl)
            }

            if (measureMode != MeasureMode.FREEHAND_POLYLINE) {
                val orangeDot = ContextCompat.getDrawable(this, R.drawable.ic_pin_orange)
                for ((idx, gp) in measurePoints.withIndex()) {
                    val m = Marker(map).apply {
                        position = gp
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = orangeDot
                        title = "Đỉnh ${idx + 1}"
                        infoWindow = null
                    }
                    map.overlays.add(m)
                    dataOverlays.add(m)
                }
            }
        }

        map.invalidate()
    }

    // ==================== TRACKING (ITEM 9 AUTO-FOLLOW) ====================
    private fun handleTrackingButtonClick() {
        if (!hasLocationPermission()) {
            requestPermissionsIfNeeded()
            return
        }
        if (TrackingState.isRecording) {
            Toast.makeText(this, "Đang chạy Tracking! Dùng thanh đỏ phía trên để Bám/Tạm dừng/Lưu.", Toast.LENGTH_SHORT).show()
            return
        }
        uiConfig = uiConfig.copy(autoFollowTracking = true)
        SurveyStorage.saveUiConfig(this, uiConfig)
        sendTrackingCommand(TrackingService.ACTION_START)
        lastLocation?.let { binding.mapView.controller.animateTo(GeoPoint(it.latitude, it.longitude)) }
        Toast.makeText(this, "Bắt đầu Tracking (tự vẽ tuyến + tự bám theo vị trí)!", Toast.LENGTH_LONG).show()
    }

    private fun sendTrackingCommand(action: String) {
        val intent = Intent(this, TrackingService::class.java).apply { this.action = action }
        if (action == TrackingService.ACTION_START) {
            ContextCompat.startForegroundService(this, intent)
        } else {
            startService(intent)
        }
    }

    private fun updateTrackingUi() {
        if (TrackingState.isRecording) {
            binding.trackingBanner.visibility = View.VISIBLE
            val dist = TrackingState.totalDistanceMeters
            val distStr = if (dist >= 1000.0) String.format(Locale.US, "%.3f km", dist / 1000.0)
            else String.format(Locale.US, "%.1f m", dist)
            val prefix = if (TrackingState.isPaused) "⏸ TẠM DỪNG" else "● ĐANG TRACKING"
            binding.tvTrackingStatus.text = "$prefix: $distStr • ${TrackingState.points.size} đỉnh"
            binding.btnPauseTrack.text = if (TrackingState.isPaused) "Tiếp tục" else "Tạm dừng"
            binding.btnTrackFollow.text = if (uiConfig.autoFollowTracking) "Bám: BẬT" else "Bám: TẮT"
            binding.tvTrackBtnLabel.text = "Đang ghi..."
            binding.tvTrackBtnLabel.setTextColor(Color.parseColor("#FF5252"))
            liveTrackPolyline?.setPoints(TrackingState.points.map { GeoPoint(it.lat, it.lon) })
            binding.mapView.invalidate()
        } else {
            binding.trackingBanner.visibility = View.GONE
            binding.tvTrackBtnLabel.text = "Tracking"
            binding.tvTrackBtnLabel.setTextColor(Color.WHITE)
            liveTrackPolyline?.setPoints(emptyList())
            binding.mapView.invalidate()
        }
    }

    private fun showSaveTrackDialog() {
        val pts = TrackingState.points.toList()
        if (pts.size < 2) {
            Toast.makeText(this, "Cần ít nhất 2 điểm để lưu tuyến!", Toast.LENGTH_SHORT).show()
            return
        }
        val defaultName = "Tuyen_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val input = EditText(this).apply { setText(defaultName) }
        val cbPoly = CheckBox(this).apply { text = "Khép kín thành vùng (Polygon)" }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
            addView(input)
            addView(cbPoly)
        }
        AlertDialog.Builder(this)
            .setTitle("Lưu tuyến Tracking (${pts.size} đỉnh)")
            .setView(layout)
            .setPositiveButton("Lưu") { _, _ ->
                val name = input.text.toString().trim().ifBlank { defaultName }
                surveyTracks.add(SurveyTrack(name = name, points = pts, isPolygon = cbPoly.isChecked))
                SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                sendTrackingCommand(TrackingService.ACTION_STOP)
                TrackingState.clear()
                redrawAllOverlays()
                updateTrackingUi()
                Toast.makeText(this, "Đã lưu tuyến: $name (chạm trực tiếp lên tuyến để xem thuộc tính)", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Quay lại", null)
            .show()
    }

    // ==================== WAYPOINT AT CROSSHAIR OR GPS (ITEM 1) ====================
    private fun showAddWaypointDialog(forcedGeoPoint: GeoPoint? = null) {
        val center = binding.mapView.mapCenter
        val gpsLoc = lastLocation
        var selectedCrosshair = forcedGeoPoint != null || useCrosshairCoord || gpsLoc == null

        fun currentSelection(): QuadCoord {
            return if (forcedGeoPoint != null) {
                QuadCoord(forcedGeoPoint.latitude, forcedGeoPoint.longitude, 0.0, 0f, true)
            } else if (selectedCrosshair || gpsLoc == null) {
                QuadCoord(center.latitude, center.longitude, 0.0, 0f, true)
            } else {
                QuadCoord(gpsLoc.latitude, gpsLoc.longitude, gpsLoc.altitude, gpsLoc.accuracy, false)
            }
        }

        val defaultName = "D${surveyPoints.size + 1}"
        val tvCoord = TextView(this).apply { setPadding(0, 8, 0, 12) }

        fun refreshCoordText() {
            val c = currentSelection()
            val vn = Vn2000Projection.wgs84ToVn2000(c.lat, c.lon, c.alt, vnParams)
            val src = if (forcedGeoPoint != null) "Điểm vừa nhấn giữ trên bản đồ"
            else if (c.isCrosshair) "🎯 Vị trí Tâm chữ thập (+)"
            else String.format(Locale.US, "📍 Vị trí GPS đang đứng (±%.1fm)", c.acc)
            tvCoord.text = String.format(
                Locale.US,
                "%s\nX (Bắc): %.3f\nY (Đông): %.3f\nH: %.1f m",
                src, vn.xNorthing, vn.yEasting, c.alt
            )
        }
        refreshCoordText()

        val rgSource = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val rbCross = RadioButton(this).apply { id = View.generateViewId(); text = "🎯 Tâm chữ thập (+)"; isChecked = selectedCrosshair }
        val rbGps = RadioButton(this).apply {
            id = View.generateViewId()
            text = "📍 Vị trí GPS"
            isChecked = !selectedCrosshair
            isEnabled = gpsLoc != null
        }
        rgSource.addView(rbCross)
        rgSource.addView(rbGps)
        if (forcedGeoPoint != null) rgSource.visibility = View.GONE

        rgSource.setOnCheckedChangeListener { _, checkedId ->
            selectedCrosshair = (checkedId == rbCross.id)
            refreshCoordText()
        }

        val etName = EditText(this).apply { hint = "Tên điểm (VD: D1, Coc_Km1...)"; setText(defaultName) }
        val etLoc = EditText(this).apply { hint = "Địa điểm"; setText(cameraConfig.defaultLocation) }
        val etNote = EditText(this).apply { hint = "Ghi chú hiện trạng (VD: Cống hộp, đất đá C3...)" }

        var capturedPhotoPath = ""
        val tvPhotoStatus = TextView(this).apply { text = "Ảnh thực địa: Chưa chụp"; setPadding(0, 10, 0, 4) }
        val btnPhoto = Button(this).apply {
            text = "📷 Chụp ảnh gắn vào điểm"
            setOnClickListener {
                val capTime = System.currentTimeMillis()
                val c = currentSelection()
                launchRawCamera { rawFile ->
                    bgExecutor.execute {
                        val safePref = PhotoWatermarkHelper.sanitizePrefix(etName.text.toString().trim().ifBlank { cameraConfig.prefix })
                        val seq = SurveyStorage.nextPhotoSequence(this@MainActivity, safePref)
                        val meta = WatermarkMeta(safePref, capTime, c.lat, c.lon, c.alt, c.acc, etLoc.text.toString().trim(), etNote.text.toString().trim())
                        val res = PhotoWatermarkHelper.applyWatermarkAndSave(this@MainActivity, rawFile, meta, vnParams, seq)
                        runOnUiThread {
                            capturedPhotoPath = res.appFilePath
                            tvPhotoStatus.text = "✓ Ảnh đã đóng dấu: ${res.fileName}"
                        }
                    }
                }
            }
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 16, 44, 12)
            addView(rgSource)
            addView(tvCoord)
            addView(etName)
            addView(etLoc)
            addView(etNote)
            addView(tvPhotoStatus)
            addView(btnPhoto)
        }

        AlertDialog.Builder(this)
            .setTitle("Chấm điểm khảo sát")
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Lưu điểm") { _, _ ->
                val c = currentSelection()
                val name = etName.text.toString().trim().ifBlank { defaultName }
                surveyPoints.add(
                    SurveyPoint(
                        name = name,
                        lat = c.lat,
                        lon = c.lon,
                        alt = c.alt,
                        accuracy = c.acc,
                        locationText = etLoc.text.toString().trim(),
                        note = etNote.text.toString().trim(),
                        photoPath = capturedPhotoPath
                    )
                )
                SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                redrawAllOverlays()
                Toast.makeText(this, "Đã lưu điểm $name", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showPointDetailDialog(pt: SurveyPoint, isImported: Boolean) {
        val vn = Vn2000Projection.wgs84ToVn2000(pt.lat, pt.lon, pt.alt, vnParams)
        val info = StringBuilder()
        info.append("Hệ: ${vnParams.zoneName}\n")
        info.append(String.format(Locale.US, "X (Bắc): %.3f m\n", vn.xNorthing))
        info.append(String.format(Locale.US, "Y (Đông): %.3f m\n", vn.yEasting))
        info.append(String.format(Locale.US, "H (Cao độ): %.2f m\n", pt.alt))
        info.append(String.format(Locale.US, "WGS84: %.6f, %.6f\n", pt.lat, pt.lon))
        if (pt.locationText.isNotBlank()) info.append("Địa điểm: ${pt.locationText}\n")
        if (pt.note.isNotBlank()) info.append("Ghi chú: ${pt.note}\n")
        if (pt.photoPath.isNotBlank()) info.append("File ảnh: ${File(pt.photoPath).name}\n")

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 18, 44, 12)
            addView(TextView(this@MainActivity).apply { text = info.toString() })
        }

        if (pt.photoPath.isNotBlank()) {
            val f = File(pt.photoPath)
            if (f.exists()) {
                val bmp = BitmapFactory.decodeFile(f.absolutePath)
                if (bmp != null) {
                    layout.addView(ImageView(this).apply {
                        setImageBitmap(bmp)
                        adjustViewBounds = true
                        maxHeight = 620
                    })
                }
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }
        val btnNav = Button(this).apply {
            text = "🧭 Chỉ đường tới đây"
            textSize = 12f
        }
        btnRow.addView(btnNav)
        if (pt.photoPath.isNotBlank() && File(pt.photoPath).exists()) {
            val btnSharePhoto = Button(this).apply {
                text = "Gửi ảnh"
                textSize = 12f
                setOnClickListener {
                    val uri = FileProvider.getUriForFile(this@MainActivity, "${packageName}.fileprovider", File(pt.photoPath))
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Gửi ảnh hiện trường"))
                }
            }
            btnRow.addView(btnSharePhoto)
        }
        layout.addView(btnRow)

        val builder = AlertDialog.Builder(this)
            .setTitle(pt.name)
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Đóng", null)

        if (!isImported) {
            builder.setNeutralButton("Sửa") { _, _ -> showEditPointDialog(pt) }
            builder.setNegativeButton("Xóa") { _, _ ->
                surveyPoints.removeAll { it.id == pt.id }
                SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                redrawAllOverlays()
            }
        }
        val dlg = builder.create()
        btnNav.setOnClickListener {
            dlg.dismiss()
            startNavigation(pt.name, pt.lat, pt.lon)
        }
        dlg.show()
    }

    private fun showEditPointDialog(pt: SurveyPoint) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(44, 20, 44, 12) }
        val etName = EditText(this).apply { hint = "Tên điểm"; setText(pt.name) }
        val etLoc = EditText(this).apply { hint = "Địa điểm"; setText(pt.locationText) }
        val etNote = EditText(this).apply { hint = "Ghi chú"; setText(pt.note) }
        box.addView(etName); box.addView(etLoc); box.addView(etNote)

        AlertDialog.Builder(this)
            .setTitle("Sửa thông tin điểm")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val idx = surveyPoints.indexOfFirst { it.id == pt.id }
                if (idx >= 0) {
                    surveyPoints[idx] = pt.copy(
                        name = etName.text.toString().trim().ifBlank { pt.name },
                        locationText = etLoc.text.toString().trim(),
                        note = etNote.text.toString().trim()
                    )
                    SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                    redrawAllOverlays()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ==================== SEPARATE LENGTH / AREA / FREEHAND DRAW (ITEMS 2 & 3) ====================
    private fun showMeasureDrawMenu() {
        if (measureMode != MeasureMode.NONE) {
            exitMeasureMode()
            return
        }
        val options = arrayOf(
            "📏 Đo chiều dài (Chấm đỉnh tạo Polyline)",
            "📐 Đo diện tích (Chấm đỉnh tạo Vùng Polygon)",
            "✏️ Vẽ Polyline tự do bằng tay (Di ngón tay theo đường)",
            "🚶 Vẽ Polyline tự động theo đường di chuyển GPS (Tracking)"
        )
        AlertDialog.Builder(this)
            .setTitle("Chọn chế độ Đo đạc / Vẽ tuyến")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> enterMeasureMode(MeasureMode.LENGTH)
                    1 -> enterMeasureMode(MeasureMode.AREA)
                    2 -> enterMeasureMode(MeasureMode.FREEHAND_POLYLINE)
                    3 -> handleTrackingButtonClick()
                }
            }
            .show()
    }

    private fun enterMeasureMode(mode: MeasureMode) {
        measureMode = mode
        measurePoints.clear()
        binding.measureBanner.visibility = View.VISIBLE
        binding.btnMeasureAddCenter.visibility = if (mode == MeasureMode.FREEHAND_POLYLINE) View.GONE else View.VISIBLE
        binding.measureBanner.setBackgroundColor(
            when (mode) {
                MeasureMode.LENGTH -> Color.parseColor("#E6E65100")
                MeasureMode.AREA -> Color.parseColor("#E62E7D32")
                MeasureMode.FREEHAND_POLYLINE -> Color.parseColor("#E6006064")
                MeasureMode.NONE -> Color.TRANSPARENT
            }
        )
        updateMeasureBanner()
        val tip = when (mode) {
            MeasureMode.LENGTH -> "ĐO DÀI: Chạm lên bản đồ hoặc bấm '+ Tâm' để đo tuyến."
            MeasureMode.AREA -> "ĐO DIỆN TÍCH: Chạm ít nhất 3 đỉnh quanh khu vực cần đo."
            MeasureMode.FREEHAND_POLYLINE -> "VẼ TAY: Di 1 ngón tay trực tiếp lên màn hình để vẽ tuyến (dùng 2 ngón để phóng to/thu nhỏ)."
            MeasureMode.NONE -> ""
        }
        Toast.makeText(this, tip, Toast.LENGTH_LONG).show()
    }

    private fun exitMeasureMode() {
        measureMode = MeasureMode.NONE
        measurePoints.clear()
        binding.measureBanner.visibility = View.GONE
        redrawAllOverlays()
    }

    private fun updateMeasureBanner() {
        val wgs = measurePoints.map { Wgs84Coord(it.latitude, it.longitude, 0.0) }
        when (measureMode) {
            MeasureMode.LENGTH -> {
                val len = Vn2000Projection.polylineLengthVn2000(wgs, vnParams)
                val lenStr = if (len >= 1000.0) String.format(Locale.US, "%.3f km", len / 1000.0) else String.format(Locale.US, "%.2f m", len)
                binding.tvMeasureInfo.text = "📏 ĐO DÀI (${measurePoints.size} đỉnh): $lenStr"
            }
            MeasureMode.AREA -> {
                val perim = Vn2000Projection.polygonPerimeterVn2000(wgs, vnParams)
                val area = Vn2000Projection.polygonAreaVn2000(wgs, vnParams)
                binding.tvMeasureInfo.text = if (measurePoints.size >= 3) {
                    String.format(Locale.US, "📐 DIỆN TÍCH: %.1f m² (%.4f ha) | Chu vi: %.1f m", area, area / 10000.0, perim)
                } else {
                    "📐 ĐO DIỆN TÍCH (${measurePoints.size}/3 đỉnh tối thiểu)"
                }
            }
            MeasureMode.FREEHAND_POLYLINE -> {
                val len = Vn2000Projection.polylineLengthVn2000(wgs, vnParams)
                val lenStr = if (len >= 1000.0) String.format(Locale.US, "%.3f km", len / 1000.0) else String.format(Locale.US, "%.2f m", len)
                binding.tvMeasureInfo.text = "✏️ VẼ TAY PL (${measurePoints.size} đỉnh): $lenStr"
            }
            MeasureMode.NONE -> {}
        }
    }

    private fun showSaveMeasureDialog() {
        val minPts = if (measureMode == MeasureMode.AREA) 3 else 2
        if (measurePoints.size < minPts) {
            Toast.makeText(this, "Cần ít nhất $minPts đỉnh để lưu!", Toast.LENGTH_SHORT).show()
            return
        }
        val isPoly = (measureMode == MeasureMode.AREA)
        val prefix = if (isPoly) "VungDo_" else if (measureMode == MeasureMode.FREEHAND_POLYLINE) "VeTay_" else "DoDai_"
        val defaultName = prefix + SimpleDateFormat("HHmmss", Locale.US).format(Date())
        val et = EditText(this).apply { setText(defaultName) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
            addView(et)
        }
        val colorChoice = when (measureMode) {
            MeasureMode.AREA -> Color.parseColor("#FF9100")
            MeasureMode.FREEHAND_POLYLINE -> Color.parseColor("#00E5FF")
            else -> Color.parseColor("#76FF03")
        }
        AlertDialog.Builder(this)
            .setTitle(if (isPoly) "Lưu Vùng đo diện tích" else "Lưu Tuyến Polyline")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val tps = measurePoints.map { TrackPoint(it.latitude, it.longitude, 0.0, 0f, System.currentTimeMillis()) }
                surveyTracks.add(
                    SurveyTrack(
                        name = et.text.toString().trim().ifBlank { defaultName },
                        points = tps,
                        isPolygon = isPoly,
                        colorInt = colorChoice
                    )
                )
                SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                exitMeasureMode()
                Toast.makeText(this, "Đã lưu! Chạm trực tiếp vào đường/vùng trên bản đồ để xem thuộc tính.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ==================== DIRECT PROPERTY POPUPS FOR LINES & POLYGONS (ITEM 3) ====================
    private fun showTrackOptionsDialog(trk: SurveyTrack) {
        val wgs = trk.points.map { Wgs84Coord(it.lat, it.lon, it.alt) }
        val len = Vn2000Projection.polylineLengthVn2000(wgs, vnParams)
        val perim = Vn2000Projection.polygonPerimeterVn2000(wgs, vnParams)
        val area = if (trk.isPolygon) Vn2000Projection.polygonAreaVn2000(wgs, vnParams) else 0.0

        val msg = StringBuilder()
        msg.append("Loại: ${if (trk.isPolygon) "Vùng (Polygon)" else "Tuyến (Polyline)"}\n")
        msg.append("Số đỉnh: ${trk.points.size}\n")
        if (trk.isPolygon) {
            msg.append(String.format(Locale.US, "Diện tích VN-2000: %.2f m² (%.4f ha)\n", area, area / 10000.0))
            msg.append(String.format(Locale.US, "Chu vi VN-2000: %.2f m (%.3f km)\n", perim, perim / 1000.0))
        } else {
            msg.append(String.format(Locale.US, "Chiều dài VN-2000: %.2f m (%.3f km)\n", len, len / 1000.0))
        }

        // Elevation & Slope stats if GPS altitude was recorded
        val alts = trk.points.map { it.alt }.filter { abs(it) > 0.1 }
        if (alts.size >= 2 && len > 1.0) {
            val minH = alts.minOrNull() ?: 0.0
            val maxH = alts.maxOrNull() ?: 0.0
            var gain = 0.0
            var loss = 0.0
            for (i in 1 until alts.size) {
                val d = alts[i] - alts[i - 1]
                if (d > 0) gain += d else loss += -d
            }
            val avgSlopePct = (abs(alts.last() - alts.first()) / len) * 100.0
            msg.append(String.format(Locale.US, "Cao độ: Min %.1fm / Max %.1fm\n", minH, maxH))
            msg.append(String.format(Locale.US, "Tổng lên: +%.1fm | Xuống: -%.1fm | Độ dốc TB: %.1f%%\n", gain, loss, avgSlopePct))
        }

        val firstPt = trk.points.firstOrNull()

        AlertDialog.Builder(this)
            .setTitle(trk.name)
            .setMessage(msg.toString())
            .setPositiveButton("Đóng", null)
            .setNeutralButton("🧭 Chỉ đường tới đầu tuyến") { _, _ ->
                if (firstPt != null) startNavigation(trk.name, firstPt.lat, firstPt.lon)
            }
            .setNegativeButton("Xóa") { _, _ ->
                surveyTracks.removeAll { it.id == trk.id }
                SurveyStorage.saveData(this, surveyPoints, surveyTracks)
                redrawAllOverlays()
            }
            .show()
    }

    private fun showImportedLineProperties(line: StyledImportedLine, layerName: String) {
        val len = Vn2000Projection.polylineLengthVn2000(line.coords, vnParams)
        val first = line.coords.firstOrNull()
        val msg = String.format(
            Locale.US,
            "Tệp nguồn: %s\nLoại: Tuyến Polyline\nSố đỉnh: %d\nChiều dài VN-2000: %.2f m (%.3f km)",
            layerName, line.coords.size, len, len / 1000.0
        )
        AlertDialog.Builder(this)
            .setTitle(line.name)
            .setMessage(msg)
            .setPositiveButton("Đóng", null)
            .setNeutralButton("🧭 Chỉ đường tới đây") { _, _ ->
                if (first != null) startNavigation(line.name, first.lat, first.lon)
            }
            .show()
    }

    private fun showImportedPolygonProperties(poly: StyledImportedPolygon, layerName: String) {
        val area = Vn2000Projection.polygonAreaVn2000(poly.coords, vnParams)
        val perim = Vn2000Projection.polygonPerimeterVn2000(poly.coords, vnParams)
        val first = poly.coords.firstOrNull()
        val msg = String.format(
            Locale.US,
            "Tệp nguồn: %s\nLoại: Vùng Polygon\nSố đỉnh: %d\nDiện tích VN-2000: %.2f m² (%.4f ha)\nChu vi VN-2000: %.2f m",
            layerName, poly.coords.size, area, area / 10000.0, perim
        )
        AlertDialog.Builder(this)
            .setTitle(poly.name)
            .setMessage(msg)
            .setPositiveButton("Đóng", null)
            .setNeutralButton("🧭 Chỉ đường tới đây") { _, _ ->
                if (first != null) startNavigation(poly.name, first.lat, first.lon)
            }
            .show()
    }

    // ==================== MAP LAYERS & KMZ LABEL CONTROLS (ITEM 5) ====================
    private fun showMapLayerDialog() {
        val labelBtnText = if (uiConfig.showKmzLabels) "Tắt chữ KMZ" else "Bật chữ KMZ"
        AlertDialog.Builder(this)
            .setTitle("Chọn nền bản đồ 2D")
            .setSingleChoiceItems(CustomTileSources.NAMES, currentMapType) { dialog, which ->
                currentMapType = which
                SurveyStorage.saveMapType(this, which)
                binding.mapView.setTileSource(CustomTileSources.byIndex(which))
                dialog.dismiss()
            }
            .setPositiveButton("Đồng mức / Đổ bóng 3D") { _, _ -> showContourOptionsDialog() }
            .setNeutralButton(labelBtnText) { _, _ ->
                uiConfig = uiConfig.copy(showKmzLabels = !uiConfig.showKmzLabels)
                SurveyStorage.saveUiConfig(this, uiConfig)
                redrawAllOverlays()
                Toast.makeText(this, if (uiConfig.showKmzLabels) "Đã BẬT chữ (nhãn) file KMZ" else "Đã TẮT toàn bộ chữ (nhãn) file KMZ", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showOfflineDownloadDialog() {
        val map = binding.mapView
        val bbox: BoundingBox = map.boundingBox
        val curZoom = map.zoomLevelDouble.toInt().coerceIn(10, 18)
        val maxZoom = (curZoom + 2).coerceAtMost(18)
        val cm = CacheManager(map)
        val count = cm.possibleTilesInArea(bbox, curZoom, maxZoom)

        if (count > 1800) {
            AlertDialog.Builder(this)
                .setTitle("Vùng chọn quá rộng ($count ô ảnh)")
                .setMessage("Vui lòng phóng to (zoom gần hơn) vào đúng khu vực tuyến khảo sát rồi bấm tải lại (giới hạn mỗi lần < 1800 ô).")
                .setPositiveButton("Đã hiểu", null)
                .show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Tải vùng bản đồ Offline")
            .setMessage("Tải vùng đang hiển thị trên màn hình (zoom $curZoom–$maxZoom, khoảng $count ô ảnh) vào bộ nhớ máy để xem khi mất sóng?")
            .setPositiveButton("Tải ngay") { _, _ -> startOfflineDownload(cm, bbox, curZoom, maxZoom) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun startOfflineDownload(cm: CacheManager, bbox: BoundingBox, zMin: Int, zMax: Int) {
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = false; max = 100 }
        val tv = TextView(this).apply { text = "Đang chuẩn bị tải ảnh bản đồ..." }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 24)
            addView(tv); addView(progressBar)
        }
        val dlg = AlertDialog.Builder(this).setTitle("Đang tải bản đồ Offline").setView(box).setCancelable(false).create()
        dlg.show()

        var totalTiles = 1
        cm.downloadAreaAsync(this, bbox, zMin, zMax, object : CacheManager.CacheManagerCallback {
            override fun downloadStarted() { runOnUiThread { tv.text = "Đang tải dữ liệu..." } }
            override fun setPossibleTilesInArea(total: Int) {
                totalTiles = maxOf(1, total)
                runOnUiThread { progressBar.max = totalTiles }
            }
            override fun updateProgress(progress: Int, currentZoomLevel: Int, zoomMin: Int, zoomMax: Int) {
                runOnUiThread {
                    progressBar.progress = progress
                    tv.text = "Đã tải $progress / $totalTiles ô (Zoom $currentZoomLevel)"
                }
            }
            override fun onTaskComplete() {
                runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(this@MainActivity, "Tải xong bản đồ Offline!", Toast.LENGTH_LONG).show()
                }
            }
            override fun onTaskFailed(errors: Int) {
                runOnUiThread {
                    dlg.dismiss()
                    Toast.makeText(this@MainActivity, "Hoàn tất (có $errors ô lỗi mạng).", Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    // ==================== IMPORT / EXPORT ====================
    private fun showImportExportDialog() {
        val options = arrayOf(
            "📥 Nhập file lên bản đồ (KMZ / KML / DXF / CSV)",
            "🎨 Tùy chọn hiển thị chữ & điểm file KMZ đang nạp",
            "📤 Xuất AutoCAD (.DXF - Hệ VN-2000)",
            "📤 Xuất Google Earth (.KMZ - Kèm ảnh đã đóng dấu)",
            "📤 Xuất Google Earth (.KML)",
            "📤 Xuất bảng tọa độ Excel (.CSV - VN-2000 & WGS84)",
            "🔗 Chia sẻ nhanh qua Zalo / Gmail (DXF / KMZ / CSV)"
        )
        AlertDialog.Builder(this)
            .setTitle("Nhập / Xuất dữ liệu khảo sát")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> importFileLauncher.launch(arrayOf("*/*"))
                    1 -> showKmzDisplayOptionsDialog()
                    2 -> triggerSaveExport("DXF")
                    3 -> triggerSaveExport("KMZ")
                    4 -> triggerSaveExport("KML")
                    5 -> triggerSaveExport("CSV")
                    6 -> showQuickShareDialog()
                }
            }
            .show()
    }

    private fun showKmzDisplayOptionsDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(44, 20, 44, 12) }
        val cbLabels = CheckBox(this).apply {
            text = "Hiện chữ (nhãn tên) trong file KMZ / KML / DXF"
            isChecked = uiConfig.showKmzLabels
        }
        val cbPoints = CheckBox(this).apply {
            text = "Hiện biểu tượng ghim điểm trong file KMZ / KML / DXF"
            isChecked = uiConfig.showKmzPoints
        }
        box.addView(cbLabels)
        box.addView(cbPoints)

        AlertDialog.Builder(this)
            .setTitle("Hiển thị file KMZ / KML / DXF")
            .setView(box)
            .setPositiveButton("Áp dụng") { _, _ ->
                uiConfig = uiConfig.copy(showKmzLabels = cbLabels.isChecked, showKmzPoints = cbPoints.isChecked)
                SurveyStorage.saveUiConfig(this, uiConfig)
                redrawAllOverlays()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun triggerSaveExport(format: String) {
        if (surveyPoints.isEmpty() && surveyTracks.isEmpty()) {
            Toast.makeText(this, "Chưa có điểm hoặc tuyến nào để xuất!", Toast.LENGTH_SHORT).show()
            return
        }
        pendingExportFormat = format
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        exportFileLauncher.launch("VN2000_KhaoSat_${stamp}.${format.lowercase(Locale.US)}")
    }

    private fun handleExportToUri(uri: Uri, format: String) {
        try {
            contentResolver.openOutputStream(uri)?.use { out ->
                when (format) {
                    "DXF" -> out.write(FormatHandlers.exportDxf(surveyPoints, surveyTracks, vnParams).toByteArray(Charsets.UTF_8))
                    "KML" -> out.write(FormatHandlers.exportKml(surveyPoints, surveyTracks, vnParams, false).toByteArray(Charsets.UTF_8))
                    "KMZ" -> FormatHandlers.exportKmz(out, surveyPoints, surveyTracks, vnParams)
                    "CSV" -> out.write(FormatHandlers.exportCsv(surveyPoints, surveyTracks, vnParams))
                }
            }
            Toast.makeText(this, "Đã xuất file $format thành công!", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi xuất file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showQuickShareDialog() {
        if (surveyPoints.isEmpty() && surveyTracks.isEmpty()) {
            Toast.makeText(this, "Chưa có điểm hoặc tuyến nào để chia sẻ!", Toast.LENGTH_SHORT).show()
            return
        }
        val formats = arrayOf("AutoCAD (.DXF)", "Google Earth kèm ảnh (.KMZ)", "Google Earth (.KML)", "Bảng tọa độ Excel (.CSV)")
        AlertDialog.Builder(this)
            .setTitle("Chọn định dạng gửi Zalo / Gmail")
            .setItems(formats) { _, idx ->
                val ext = listOf("dxf", "kmz", "kml", "csv")[idx]
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val exportDir = File(cacheDir, "exports").apply { mkdirs() }
                val file = File(exportDir, "VN2000_KhaoSat_${stamp}.$ext")
                try {
                    file.outputStream().use { out ->
                        when (ext) {
                            "dxf" -> out.write(FormatHandlers.exportDxf(surveyPoints, surveyTracks, vnParams).toByteArray(Charsets.UTF_8))
                            "kml" -> out.write(FormatHandlers.exportKml(surveyPoints, surveyTracks, vnParams, false).toByteArray(Charsets.UTF_8))
                            "kmz" -> FormatHandlers.exportKmz(out, surveyPoints, surveyTracks, vnParams)
                            "csv" -> out.write(FormatHandlers.exportCsv(surveyPoints, surveyTracks, vnParams))
                        }
                    }
                    val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Gửi file khảo sát"))
                } catch (e: Exception) {
                    Toast.makeText(this, "Lỗi tạo file chia sẻ: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    private fun handleImportUri(uri: Uri) {
        val fileName = getFileNameFromUri(uri) ?: "File_Nhap"
        val lower = fileName.lowercase(Locale.US)
        try {
            contentResolver.openInputStream(uri)?.use { stream ->
                val layer = when {
                    lower.endsWith(".kmz") -> FormatHandlers.importKmz(stream, fileName)
                    lower.endsWith(".kml") -> FormatHandlers.importKml(stream, fileName)
                    lower.endsWith(".dxf") -> FormatHandlers.importDxf(stream, vnParams, fileName)
                    lower.endsWith(".csv") || lower.endsWith(".txt") -> FormatHandlers.importCsv(stream, vnParams, fileName)
                    else -> {
                        Toast.makeText(this, "Hãy chọn file .kmz, .kml, .dxf hoặc .csv", Toast.LENGTH_LONG).show()
                        return
                    }
                }
                val totalObjs = layer.points.size + layer.lines.size + layer.polygons.size
                if (totalObjs == 0) {
                    Toast.makeText(this, "Không đọc được đối tượng hợp lệ trong $fileName.", Toast.LENGTH_LONG).show()
                    return
                }
                importedLayers.add(layer)
                redrawAllOverlays()
                zoomToImportedLayer(layer)
                Toast.makeText(
                    this,
                    "Đã nạp $fileName (giữ nguyên màu gốc): ${layer.points.size} điểm, ${layer.lines.size} tuyến, ${layer.polygons.size} vùng.",
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi đọc file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun zoomToImportedLayer(layer: ImportedLayer) {
        val allPts = mutableListOf<GeoPoint>()
        layer.points.forEach { allPts.add(GeoPoint(it.point.lat, it.point.lon)) }
        layer.lines.forEach { l -> l.coords.forEach { allPts.add(GeoPoint(it.lat, it.lon)) } }
        layer.polygons.forEach { p -> p.coords.forEach { allPts.add(GeoPoint(it.lat, it.lon)) } }
        if (allPts.isEmpty()) return
        if (allPts.size == 1) {
            binding.mapView.controller.animateTo(allPts[0])
            binding.mapView.controller.setZoom(17.5)
        } else {
            binding.mapView.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(allPts), true, 80)
        }
    }

    private fun getFileNameFromUri(uri: Uri): String? {
        var name: String? = null
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx)
        }
        return name ?: uri.lastPathSegment
    }

    // ==================== DATA MANAGER ====================
    private fun showDataListDialog() {
        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        for (pt in surveyPoints) {
            val vn = Vn2000Projection.wgs84ToVn2000(pt.lat, pt.lon, pt.alt, vnParams)
            val camTag = if (pt.photoPath.isNotBlank()) "📷 " else ""
            items.add("📍 $camTag${pt.name} (X:${String.format(Locale.US, "%.1f", vn.xNorthing)}, Y:${String.format(Locale.US, "%.1f", vn.yEasting)})")
            actions.add {
                binding.mapView.controller.animateTo(GeoPoint(pt.lat, pt.lon))
                binding.mapView.controller.setZoom(18.5)
                showPointDetailDialog(pt, isImported = false)
            }
        }
        for (trk in surveyTracks) {
            val len = Vn2000Projection.polylineLengthVn2000(trk.points.map { Wgs84Coord(it.lat, it.lon, it.alt) }, vnParams)
            val icon = if (trk.isPolygon) "⬟" else "〰️"
            items.add("$icon ${trk.name} (${String.format(Locale.US, "%.1f", len)} m • ${trk.points.size} đỉnh)")
            actions.add {
                val gpts = trk.points.map { GeoPoint(it.lat, it.lon) }
                if (gpts.isNotEmpty()) binding.mapView.zoomToBoundingBox(BoundingBox.fromGeoPointsSafe(gpts), true, 80)
                showTrackOptionsDialog(trk)
            }
        }
        for (imp in importedLayers) {
            val eye = if (imp.visible) "👁" else "🚫"
            items.add("$eye [KMZ/DXF] ${imp.name} (${imp.points.size}đ, ${imp.lines.size}t, ${imp.polygons.size}v)")
            actions.add {
                val opts = arrayOf("Phóng tới vùng dữ liệu", if (imp.visible) "Ẩn lớp này" else "Hiện lớp này", "Tắt/Bật chữ & điểm KMZ", "Xóa lớp này")
                AlertDialog.Builder(this)
                    .setTitle(imp.name)
                    .setItems(opts) { _, w ->
                        when (w) {
                            0 -> zoomToImportedLayer(imp)
                            1 -> { imp.visible = !imp.visible; redrawAllOverlays() }
                            2 -> showKmzDisplayOptionsDialog()
                            3 -> { importedLayers.remove(imp); redrawAllOverlays() }
                        }
                    }
                    .show()
            }
        }

        if (items.isEmpty()) {
            Toast.makeText(this, "Chưa có dữ liệu nào được lưu.", Toast.LENGTH_SHORT).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Dữ liệu (${surveyPoints.size} điểm, ${surveyTracks.size} tuyến, ${importedLayers.size} tệp nạp)")
            .setItems(items.toTypedArray()) { _, which -> actions[which]() }
            .setNeutralButton("Chữ KMZ: ${if (uiConfig.showKmzLabels) "BẬT" else "TẮT"}") { _, _ ->
                uiConfig = uiConfig.copy(showKmzLabels = !uiConfig.showKmzLabels)
                SurveyStorage.saveUiConfig(this, uiConfig)
                redrawAllOverlays()
            }
            .setPositiveButton("Đóng", null)
            .show()
    }

    // ==================== ABOUT DIALOG (ITEM 11) ====================
    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle("VN2000 Survey v2.0")
            .setMessage(
                "Ứng dụng khảo sát thực địa VN-2000\n\n" +
                    "• Made by: Duy Phan\n" +
                    "• Phone: 0967.191.189\n\n" +
                    "Hỗ trợ: Tọa độ VN-2000 63 tỉnh (mặc định Lai Châu 103°00'), Đường đồng mức, Địa hình 3D HD, Tracking chạy ngầm, Chụp ảnh tự đóng dấu tọa độ, Nhập/Xuất KMZ giữ nguyên màu, DXF AutoCAD & Excel CSV."
            )
            .setPositiveButton("Đóng", null)
            .setNeutralButton("📞 Gọi 0967.191.189") { _, _ ->
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:0967191189")))
            }
            .show()
    }

    // ==================== SETTINGS (ITEMS 4, 5, 9, 10, 11) ====================
    private fun showSettingsDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 20, 44, 16)
        }

        fun addSection(t: String) {
            container.addView(TextView(this).apply {
                text = t
                textSize = 14f
                setTextColor(Color.parseColor("#0D47A1"))
                setPadding(0, 18, 0, 6)
            })
        }

        fun addLabel(t: String) {
            container.addView(TextView(this).apply {
                text = t
                textSize = 12.5f
                setPadding(0, 10, 0, 2)
            })
        }

        fun addNumInput(value: String): EditText {
            return EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                setText(value)
                container.addView(this)
            }
        }

        // Section 1: General & Display (Items 5, 9, 10)
        addSection("1. Hiển thị & Màn hình")
        val cbKeepScreen = CheckBox(this).apply {
            text = "Không tắt màn hình khi đang dùng app"
            isChecked = uiConfig.keepScreenOn
        }
        val cbAutoFollow = CheckBox(this).apply {
            text = "Tự di chuyển bản đồ bám theo khi Tracking"
            isChecked = uiConfig.autoFollowTracking
        }
        val cbKmzLabels = CheckBox(this).apply {
            text = "Hiển thị chữ (nhãn tên) trong file KMZ / KML"
            isChecked = uiConfig.showKmzLabels
        }
        val cbKmzPoints = CheckBox(this).apply {
            text = "Hiển thị biểu tượng điểm chấm trong file KMZ / KML"
            isChecked = uiConfig.showKmzPoints
        }
        container.addView(cbKeepScreen)
        container.addView(cbAutoFollow)
        container.addView(cbKmzLabels)
        container.addView(cbKmzPoints)

        // Section 2: Quick Auto-Save Camera (Item 4)
        addSection("2. Chụp ảnh đóng dấu tọa độ (Chụp nhanh tự lưu)")
        val cbCamAuto = CheckBox(this).apply {
            text = "Chụp xong tự đóng dấu & tự lưu luôn (không hỏi lại)"
            isChecked = cameraConfig.quickAutoSave
        }
        val cbCamAddr = CheckBox(this).apply {
            text = "Tự lấy địa điểm GPS khi có mạng"
            isChecked = cameraConfig.autoFetchAddress
        }
        val cbCamPoint = CheckBox(this).apply {
            text = "Tự chấm điểm mốc trên bản đồ khi chụp"
            isChecked = cameraConfig.autoCreatePoint
        }
        container.addView(cbCamAuto)
        container.addView(cbCamAddr)
        container.addView(cbCamPoint)

        addLabel("Tiền tố tên file ảnh (VD: Km3_SatLo -> Km3_SatLo_001_...jpg):")
        val etCamPrefix = EditText(this).apply { setText(cameraConfig.prefix) }
        container.addView(etCamPrefix)

        addLabel("Địa điểm mặc định in lên ảnh (dùng khi mất sóng):")
        val etCamLoc = EditText(this).apply { setText(cameraConfig.defaultLocation) }
        container.addView(etCamLoc)

        addLabel("Ghi chú mặc định in lên nền ảnh:")
        val etCamNote = EditText(this).apply { setText(cameraConfig.defaultNote); hint = "VD: Sạt lở taluy dương, đất đá C3..." }
        container.addView(etCamNote)

        // Section 3: VN-2000 Zone & CAD
        addSection("3. Hệ tọa độ VN-2000 & AutoCAD")
        addLabel("Tỉnh / Kinh tuyến trục:")
        val zoneNames = Vn2000Projection.ZONES.map { it.name }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, zoneNames)
            val idx = Vn2000Projection.ZONES.indexOfFirst { it.name == vnParams.zoneName }.coerceAtLeast(0)
            setSelection(idx)
        }
        container.addView(spinner)

        val cbCadSwap = CheckBox(this).apply {
            text = "Chuẩn AutoCAD VN (DXF: X_CAD = Y_Đông, Y_CAD = X_Bắc)"
            isChecked = vnParams.cadSwapXY
        }
        container.addView(cbCadSwap)

        // Section 4: Tracking Filter
        addSection("4. Bộ lọc Tracking chạy ngầm")
        addLabel("Khoảng cách tối thiểu giữa 2 đỉnh (mét):")
        val etMinDist = addNumInput(trackingConfig.minDistanceMeters.toString())
        addLabel("Chu kỳ đọc GPS (giây):")
        val etMinSec = addNumInput((trackingConfig.minTimeMs / 1000.0).toString())
        addLabel("Bỏ qua điểm GPS sai số lớn hơn (mét):")
        val etMaxAcc = addNumInput(trackingConfig.maxAccuracyMeters.toString())

        // Section 5: 7 Parameters
        addSection("5. 7 Tham số chuyển đổi (QĐ 05/2007)")
        val etDx = addNumInput(vnParams.dx.toString()).apply { hint = "dX" }
        val etDy = addNumInput(vnParams.dy.toString()).apply { hint = "dY" }
        val etDz = addNumInput(vnParams.dz.toString()).apply { hint = "dZ" }
        val etRx = addNumInput(vnParams.rxArcSec.toString()).apply { hint = "rX (giây)" }
        val etRy = addNumInput(vnParams.ryArcSec.toString()).apply { hint = "rY (giây)" }
        val etRz = addNumInput(vnParams.rzArcSec.toString()).apply { hint = "rZ (giây)" }
        val etDs = addNumInput(vnParams.dsPpm.toString()).apply { hint = "dS (ppm)" }

        // Author Footer (Item 11)
        container.addView(TextView(this).apply {
            text = "\nVN2000 Survey v2.0\nMade by Duy Phan • Phone: 0967.191.189"
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(0, 16, 0, 8)
        })

        AlertDialog.Builder(this)
            .setTitle("Cài đặt VN2000 Survey v2.0")
            .setView(ScrollView(this).apply { addView(container) })
            .setPositiveButton("Lưu tất cả") { _, _ ->
                uiConfig = AppUiConfig(
                    keepScreenOn = cbKeepScreen.isChecked,
                    showKmzLabels = cbKmzLabels.isChecked,
                    showKmzPoints = cbKmzPoints.isChecked,
                    autoFollowTracking = cbAutoFollow.isChecked
                )
                cameraConfig = CameraConfig(
                    quickAutoSave = cbCamAuto.isChecked,
                    prefix = etCamPrefix.text.toString().trim().ifBlank { "KhaoSat" },
                    defaultNote = etCamNote.text.toString().trim(),
                    defaultLocation = etCamLoc.text.toString().trim().ifBlank { "Lai Châu" },
                    autoFetchAddress = cbCamAddr.isChecked,
                    autoCreatePoint = cbCamPoint.isChecked
                )
                val z = Vn2000Projection.ZONES[spinner.selectedItemPosition]
                vnParams = Vn2000Params(
                    zoneName = z.name,
                    centralMeridianDeg = z.centralMeridianDeg,
                    scaleFactor = z.scaleFactor,
                    dx = etDx.text.toString().toDoubleOrNull() ?: vnParams.dx,
                    dy = etDy.text.toString().toDoubleOrNull() ?: vnParams.dy,
                    dz = etDz.text.toString().toDoubleOrNull() ?: vnParams.dz,
                    rxArcSec = etRx.text.toString().toDoubleOrNull() ?: vnParams.rxArcSec,
                    ryArcSec = etRy.text.toString().toDoubleOrNull() ?: vnParams.ryArcSec,
                    rzArcSec = etRz.text.toString().toDoubleOrNull() ?: vnParams.rzArcSec,
                    dsPpm = etDs.text.toString().toDoubleOrNull() ?: vnParams.dsPpm,
                    cadSwapXY = cbCadSwap.isChecked
                )
                trackingConfig = TrackingConfig(
                    minDistanceMeters = etMinDist.text.toString().toFloatOrNull()?.coerceAtLeast(0.5f) ?: 3.0f,
                    minTimeMs = ((etMinSec.text.toString().toDoubleOrNull() ?: 2.0).coerceAtLeast(1.0) * 1000.0).toLong(),
                    maxAccuracyMeters = etMaxAcc.text.toString().toFloatOrNull()?.coerceAtLeast(5.0f) ?: 30.0f
                )
                SurveyStorage.saveUiConfig(this, uiConfig)
                SurveyStorage.saveCameraConfig(this, cameraConfig)
                SurveyStorage.saveParams(this, vnParams)
                SurveyStorage.saveTrackingConfig(this, trackingConfig)
                applyKeepScreenOn()
                updateZoneHeader()
                updateHud()
                updateTrackingUi()
                redrawAllOverlays()
                Toast.makeText(this, "Đã lưu toàn bộ cài đặt!", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Mặc định Lai Châu") { _, _ ->
                vnParams = Vn2000Params()
                trackingConfig = TrackingConfig()
                SurveyStorage.saveParams(this, vnParams)
                SurveyStorage.saveTrackingConfig(this, trackingConfig)
                updateZoneHeader()
                updateHud()
                Toast.makeText(this, "Đã khôi phục mặc định Lai Châu 103°00' (Múi 3°)", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }
}
