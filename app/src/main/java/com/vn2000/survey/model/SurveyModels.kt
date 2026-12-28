package com.vn2000.survey.model

import android.content.Context
import android.graphics.Color
import com.vn2000.survey.geo.Vn2000Params
import com.vn2000.survey.geo.Wgs84Coord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SurveyPoint(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val lat: Double,
    val lon: Double,
    val alt: Double = 0.0,
    val accuracy: Float = 0f,
    val locationText: String = "",
    val note: String = "",
    val photoPath: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class TrackPoint(
    val lat: Double,
    val lon: Double,
    val alt: Double = 0.0,
    val accuracy: Float = 0f,
    val timestamp: Long = System.currentTimeMillis()
)

data class SurveyTrack(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val points: List<TrackPoint>,
    val isPolygon: Boolean = false,
    val colorInt: Int = Color.parseColor("#76FF03"),
    val timestamp: Long = System.currentTimeMillis()
)

data class StyledImportedPoint(
    val point: SurveyPoint,
    val colorInt: Int = Color.parseColor("#00E5FF")
)

data class StyledImportedLine(
    val name: String,
    val coords: List<Wgs84Coord>,
    val colorInt: Int = Color.parseColor("#00E5FF"),
    val strokeWidth: Float = 5f
)

data class StyledImportedPolygon(
    val name: String,
    val coords: List<Wgs84Coord>,
    val strokeColorInt: Int = Color.parseColor("#00E5FF"),
    val fillColorInt: Int = Color.argb(65, 0, 176, 255),
    val strokeWidth: Float = 4f
)

data class ImportedLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val points: List<StyledImportedPoint>,
    val lines: List<StyledImportedLine>,
    val polygons: List<StyledImportedPolygon>,
    var visible: Boolean = true
)

data class TrackingConfig(
    val minDistanceMeters: Float = 3.0f,
    val minTimeMs: Long = 2000L,
    val maxAccuracyMeters: Float = 30.0f
)

data class ContourConfig(
    val enabled: Boolean = false,
    val sourceIndex: Int = 0,
    val opacityPercent: Int = 50
)

data class CameraConfig(
    val quickAutoSave: Boolean = true,
    val prefix: String = "KhaoSat",
    val defaultNote: String = "",
    val defaultLocation: String = "Lai Châu",
    val autoFetchAddress: Boolean = true,
    val autoCreatePoint: Boolean = true
)

data class AppUiConfig(
    val keepScreenOn: Boolean = true,
    val showKmzLabels: Boolean = true,
    val showKmzPoints: Boolean = true,
    val autoFollowTracking: Boolean = true
)

object SurveyStorage {
    private const val PREF_NAME = "vn2000_survey_prefs"
    private const val DATA_FILE = "survey_data.json"

    fun saveParams(ctx: Context, p: Vn2000Params) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("zoneName", p.zoneName)
            .putString("centralMeridian", p.centralMeridianDeg.toString())
            .putString("scaleFactor", p.scaleFactor.toString())
            .putString("dx", p.dx.toString())
            .putString("dy", p.dy.toString())
            .putString("dz", p.dz.toString())
            .putString("rx", p.rxArcSec.toString())
            .putString("ry", p.ryArcSec.toString())
            .putString("rz", p.rzArcSec.toString())
            .putString("ds", p.dsPpm.toString())
            .putBoolean("cadSwapXY", p.cadSwapXY)
            .apply()
    }

    fun loadParams(ctx: Context): Vn2000Params {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val def = Vn2000Params()
        return Vn2000Params(
            zoneName = sp.getString("zoneName", def.zoneName) ?: def.zoneName,
            centralMeridianDeg = sp.getString("centralMeridian", null)?.toDoubleOrNull() ?: def.centralMeridianDeg,
            scaleFactor = sp.getString("scaleFactor", null)?.toDoubleOrNull() ?: def.scaleFactor,
            dx = sp.getString("dx", null)?.toDoubleOrNull() ?: def.dx,
            dy = sp.getString("dy", null)?.toDoubleOrNull() ?: def.dy,
            dz = sp.getString("dz", null)?.toDoubleOrNull() ?: def.dz,
            rxArcSec = sp.getString("rx", null)?.toDoubleOrNull() ?: def.rxArcSec,
            ryArcSec = sp.getString("ry", null)?.toDoubleOrNull() ?: def.ryArcSec,
            rzArcSec = sp.getString("rz", null)?.toDoubleOrNull() ?: def.rzArcSec,
            dsPpm = sp.getString("ds", null)?.toDoubleOrNull() ?: def.dsPpm,
            cadSwapXY = sp.getBoolean("cadSwapXY", true)
        )
    }

    fun saveTrackingConfig(ctx: Context, cfg: TrackingConfig) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putFloat("minDist", cfg.minDistanceMeters)
            .putLong("minTime", cfg.minTimeMs)
            .putFloat("maxAcc", cfg.maxAccuracyMeters)
            .apply()
    }

    fun loadTrackingConfig(ctx: Context): TrackingConfig {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return TrackingConfig(
            minDistanceMeters = sp.getFloat("minDist", 3.0f),
            minTimeMs = sp.getLong("minTime", 2000L),
            maxAccuracyMeters = sp.getFloat("maxAcc", 30.0f)
        )
    }

    fun saveContourConfig(ctx: Context, cfg: ContourConfig) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("contourEnabled", cfg.enabled)
            .putInt("contourSource", cfg.sourceIndex)
            .putInt("contourOpacity", cfg.opacityPercent)
            .apply()
    }

    fun loadContourConfig(ctx: Context): ContourConfig {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return ContourConfig(
            enabled = sp.getBoolean("contourEnabled", false),
            sourceIndex = sp.getInt("contourSource", 0),
            opacityPercent = sp.getInt("contourOpacity", 50)
        )
    }

    fun saveCameraConfig(ctx: Context, cfg: CameraConfig) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("camQuickAutoSave", cfg.quickAutoSave)
            .putString("photoPrefix", cfg.prefix)
            .putString("camDefaultNote", cfg.defaultNote)
            .putString("lastLocationText", cfg.defaultLocation)
            .putBoolean("camAutoAddress", cfg.autoFetchAddress)
            .putBoolean("camAutoPoint", cfg.autoCreatePoint)
            .apply()
    }

    fun loadCameraConfig(ctx: Context): CameraConfig {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return CameraConfig(
            quickAutoSave = sp.getBoolean("camQuickAutoSave", true),
            prefix = sp.getString("photoPrefix", "KhaoSat") ?: "KhaoSat",
            defaultNote = sp.getString("camDefaultNote", "") ?: "",
            defaultLocation = sp.getString("lastLocationText", "Lai Châu") ?: "Lai Châu",
            autoFetchAddress = sp.getBoolean("camAutoAddress", true),
            autoCreatePoint = sp.getBoolean("camAutoPoint", true)
        )
    }

    fun saveUiConfig(ctx: Context, cfg: AppUiConfig) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("keepScreenOn", cfg.keepScreenOn)
            .putBoolean("showKmzLabels", cfg.showKmzLabels)
            .putBoolean("showKmzPoints", cfg.showKmzPoints)
            .putBoolean("autoFollowTracking", cfg.autoFollowTracking)
            .apply()
    }

    fun loadUiConfig(ctx: Context): AppUiConfig {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        return AppUiConfig(
            keepScreenOn = sp.getBoolean("keepScreenOn", true),
            showKmzLabels = sp.getBoolean("showKmzLabels", true),
            showKmzPoints = sp.getBoolean("showKmzPoints", true),
            autoFollowTracking = sp.getBoolean("autoFollowTracking", true)
        )
    }

    fun nextPhotoSequence(ctx: Context, prefix: String): Int {
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val key = "photo_seq_${prefix.lowercase()}"
        val next = sp.getInt(key, 0) + 1
        sp.edit().putInt(key, next).apply()
        return next
    }

    fun saveMapType(ctx: Context, index: Int) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putInt("mapType", index).apply()
    }

    fun loadMapType(ctx: Context): Int {
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getInt("mapType", 1)
    }

    fun saveData(ctx: Context, points: List<SurveyPoint>, tracks: List<SurveyTrack>) {
        val root = JSONObject()
        val ptsArr = JSONArray()
        for (p in points) {
            ptsArr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("lat", p.lat)
                put("lon", p.lon)
                put("alt", p.alt)
                put("acc", p.accuracy.toDouble())
                put("locText", p.locationText)
                put("note", p.note)
                put("photo", p.photoPath)
                put("ts", p.timestamp)
            })
        }
        val trkArr = JSONArray()
        for (t in tracks) {
            val tpArr = JSONArray()
            for (tp in t.points) {
                tpArr.put(JSONObject().apply {
                    put("lat", tp.lat)
                    put("lon", tp.lon)
                    put("alt", tp.alt)
                    put("acc", tp.accuracy.toDouble())
                    put("ts", tp.timestamp)
                })
            }
            trkArr.put(JSONObject().apply {
                put("id", t.id)
                put("name", t.name)
                put("isPoly", t.isPolygon)
                put("color", t.colorInt)
                put("ts", t.timestamp)
                put("pts", tpArr)
            })
        }
        root.put("points", ptsArr)
        root.put("tracks", trkArr)
        File(ctx.filesDir, DATA_FILE).writeText(root.toString())
    }

    fun loadData(ctx: Context): Pair<MutableList<SurveyPoint>, MutableList<SurveyTrack>> {
        val points = mutableListOf<SurveyPoint>()
        val tracks = mutableListOf<SurveyTrack>()
        val file = File(ctx.filesDir, DATA_FILE)
        if (!file.exists()) return Pair(points, tracks)
        try {
            val root = JSONObject(file.readText())
            val ptsArr = root.optJSONArray("points")
            if (ptsArr != null) {
                for (i in 0 until ptsArr.length()) {
                    val o = ptsArr.getJSONObject(i)
                    points.add(
                        SurveyPoint(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            name = o.optString("name", "D${i + 1}"),
                            lat = o.getDouble("lat"),
                            lon = o.getDouble("lon"),
                            alt = o.optDouble("alt", 0.0),
                            accuracy = o.optDouble("acc", 0.0).toFloat(),
                            locationText = o.optString("locText", ""),
                            note = o.optString("note", ""),
                            photoPath = o.optString("photo", ""),
                            timestamp = o.optLong("ts", System.currentTimeMillis())
                        )
                    )
                }
            }
            val trkArr = root.optJSONArray("tracks")
            if (trkArr != null) {
                for (i in 0 until trkArr.length()) {
                    val o = trkArr.getJSONObject(i)
                    val tpArr = o.optJSONArray("pts") ?: JSONArray()
                    val tps = mutableListOf<TrackPoint>()
                    for (j in 0 until tpArr.length()) {
                        val to = tpArr.getJSONObject(j)
                        tps.add(
                            TrackPoint(
                                lat = to.getDouble("lat"),
                                lon = to.getDouble("lon"),
                                alt = to.optDouble("alt", 0.0),
                                accuracy = to.optDouble("acc", 0.0).toFloat(),
                                timestamp = to.optLong("ts", System.currentTimeMillis())
                            )
                        )
                    }
                    tracks.add(
                        SurveyTrack(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            name = o.optString("name", "Tuyen_${i + 1}"),
                            points = tps,
                            isPolygon = o.optBoolean("isPoly", false),
                            colorInt = o.optInt("color", Color.parseColor("#76FF03")),
                            timestamp = o.optLong("ts", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return Pair(points, tracks)
    }
}
