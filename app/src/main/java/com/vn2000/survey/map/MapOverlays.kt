package com.vn2000.survey.map

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Typeface
import android.view.MotionEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import kotlin.math.hypot

data class MapLabelItem(
    val text: String,
    val geoPoint: GeoPoint,
    val colorInt: Int
)

class KmzLabelOverlay(
    private val items: List<MapLabelItem>
) : Overlay() {

    private val screenPt = Point()

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 0, 0, 0)
        textSize = 26f
        style = Paint.Style.STROKE
        strokeWidth = 5f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 26f
        style = Paint.Style.FILL
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    override fun draw(pCanvas: Canvas, pProjection: Projection) {
        if (items.isEmpty()) return
        val w = pCanvas.width
        val h = pCanvas.height
        var drawn = 0
        for (item in items) {
            if (drawn >= 400) break
            pProjection.toPixels(item.geoPoint, screenPt)
            if (screenPt.x < -80 || screenPt.x > w + 80 || screenPt.y < -40 || screenPt.y > h + 40) continue
            val x = screenPt.x.toFloat()
            val y = screenPt.y.toFloat() - 18f
            fillPaint.color = if (item.colorInt == Color.TRANSPARENT) Color.WHITE else item.colorInt
            pCanvas.drawText(item.text, x, y, strokePaint)
            pCanvas.drawText(item.text, x, y, fillPaint)
            drawn++
        }
    }
}

class FreehandDrawOverlay(
    private val isActiveProvider: () -> Boolean,
    private val onPointAdded: (GeoPoint) -> Unit
) : Overlay() {

    private var lastX = Float.NaN
    private var lastY = Float.NaN
    private val minStepPx = 16f

    override fun onTouchEvent(event: MotionEvent, mapView: MapView): Boolean {
        if (!isActiveProvider()) return false
        if (event.pointerCount > 1) {
            // Allow 2-finger pinch zoom even in freehand mode
            lastX = Float.NaN
            lastY = Float.NaN
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
                val gp = mapView.projection.fromPixels(event.x.toInt(), event.y.toInt()) as GeoPoint
                onPointAdded(gp)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (lastX.isNaN() || hypot(event.x - lastX, event.y - lastY) >= minStepPx) {
                    lastX = event.x
                    lastY = event.y
                    val gp = mapView.projection.fromPixels(event.x.toInt(), event.y.toInt()) as GeoPoint
                    onPointAdded(gp)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                lastX = Float.NaN
                lastY = Float.NaN
                return true
            }
        }
        return true
    }
}
