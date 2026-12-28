package com.vn2000.survey

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale

class Map3DActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LON = "extra_lon"
        const val EXTRA_ZOOM = "extra_zoom"
        const val EXTRA_GEOJSON = "extra_geojson"
        const val EXTRA_KEEP_SCREEN = "extra_keep_screen"
    }

    private lateinit var webView: WebView
    private var currentExaggeration = 1.4

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (intent.getBooleanExtra(EXTRA_KEEP_SCREEN, true)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val lat = intent.getDoubleExtra(EXTRA_LAT, 22.3964)
        val lon = intent.getDoubleExtra(EXTRA_LON, 103.4702)
        val zoom = intent.getDoubleExtra(EXTRA_ZOOM, 15.0).coerceIn(10.0, 17.5)
        val geoJson = intent.getStringExtra(EXTRA_GEOJSON) ?: "{\"type\":\"FeatureCollection\",\"features\":[]}"

        val root = FrameLayout(this)

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            webViewClient = WebViewClient()
        }
        root.addView(webView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.argb(205, 16, 24, 32))
            setPadding(20, 16, 20, 16)
        }
        val btnBack = Button(this).apply {
            text = "← Về 2D"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#0D47A1"))
            textSize = 12f
            setOnClickListener { finish() }
        }
        val tvTitle = TextView(this).apply {
            text = "  Địa hình 3D HD (Vuốt 2 ngón nghiêng/xoay)"
            setTextColor(Color.parseColor("#FFD54F"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnExag = Button(this).apply {
            text = "Độ nổi: 1.4x"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2E7D32"))
            textSize = 11.5f
            setOnClickListener {
                currentExaggeration = when {
                    currentExaggeration < 1.3 -> 1.4
                    currentExaggeration < 1.8 -> 2.0
                    else -> 1.0
                }
                text = String.format(Locale.US, "Độ nổi: %.1fx", currentExaggeration)
                webView.evaluateJavascript("setExaggeration($currentExaggeration);", null)
            }
        }
        topBar.addView(btnBack)
        topBar.addView(tvTitle)
        topBar.addView(btnExag)

        root.addView(
            topBar,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        val credit = TextView(this).apply {
            text = "Made by Duy Phan • Phone: 0967.191.189"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(170, 16, 24, 32))
            setPadding(14, 6, 14, 6)
            textSize = 10f
        }
        root.addView(
            credit,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(16, 0, 0, 16)
            }
        )

        setContentView(root)

        val html = build3DHtml(lat, lon, zoom, geoJson)
        webView.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
    }

    private fun build3DHtml(lat: Double, lon: Double, zoom: Double, geoJsonStr: String): String {
        return """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no"/>
<link href="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.css" rel="stylesheet"/>
<script src="https://unpkg.com/maplibre-gl@4.7.1/dist/maplibre-gl.js"></script>
<style>
  html, body, #map { margin: 0; padding: 0; width: 100%; height: 100%; background: #0b1218; }
</style>
</head>
<body>
<div id="map"></div>
<script>
  const overlayData = $geoJsonStr;
  const map = new maplibregl.Map({
    container: 'map',
    center: [$lon, $lat],
    zoom: $zoom,
    pitch: 62,
    bearing: 0,
    maxPitch: 85,
    antialias: true,
    style: {
      version: 8,
      sources: {
        'google-sat-hd': {
          type: 'raster',
          tiles: [
            'https://mt0.google.com/vt/lyrs=y&scale=2&hl=vi&x={x}&y={y}&z={z}',
            'https://mt1.google.com/vt/lyrs=y&scale=2&hl=vi&x={x}&y={y}&z={z}',
            'https://mt2.google.com/vt/lyrs=y&scale=2&hl=vi&x={x}&y={y}&z={z}'
          ],
          tileSize: 256,
          maxzoom: 20
        },
        'terrarium-dem': {
          type: 'raster-dem',
          tiles: ['https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png'],
          encoding: 'terrarium',
          tileSize: 256,
          maxzoom: 15
        },
        'hillshade-dem': {
          type: 'raster-dem',
          tiles: ['https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png'],
          encoding: 'terrarium',
          tileSize: 256,
          maxzoom: 15
        }
      },
      layers: [
        { id: 'sat', type: 'raster', source: 'google-sat-hd' },
        {
          id: 'hills',
          type: 'hillshade',
          source: 'hillshade-dem',
          paint: {
            'hillshade-shadow-color': '#1a1a1a',
            'hillshade-exaggeration': 0.35
          }
        }
      ],
      terrain: { source: 'terrarium-dem', exaggeration: 1.4 }
    }
  });

  map.addControl(new maplibregl.NavigationControl({ visualizePitch: true }), 'bottom-right');

  map.on('load', function() {
    map.addSource('survey-data', { type: 'geojson', data: overlayData });
    map.addLayer({
      id: 'survey-polygons',
      type: 'fill',
      source: 'survey-data',
      filter: ['==', ['geometry-type'], 'Polygon'],
      paint: { 'fill-color': ['coalesce', ['get', 'color'], '#00E5FF'], 'fill-opacity': 0.28 }
    });
    map.addLayer({
      id: 'survey-lines',
      type: 'line',
      source: 'survey-data',
      filter: ['in', ['geometry-type'], ['literal', ['LineString', 'Polygon']]],
      paint: { 'line-color': ['coalesce', ['get', 'color'], '#76FF03'], 'line-width': 3.5 }
    });
    map.addLayer({
      id: 'survey-points',
      type: 'circle',
      source: 'survey-data',
      filter: ['==', ['geometry-type'], 'Point'],
      paint: {
        'circle-radius': 6,
        'circle-color': ['coalesce', ['get', 'color'], '#FF1744'],
        'circle-stroke-width': 2,
        'circle-stroke-color': '#FFFFFF'
      }
    });
  });

  function setExaggeration(val) {
    map.setTerrain({ source: 'terrarium-dem', exaggeration: val });
  }
</script>
</body>
</html>
""".trimIndent()
    }
}
