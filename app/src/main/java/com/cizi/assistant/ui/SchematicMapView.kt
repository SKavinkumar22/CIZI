package com.cizi.assistant.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.cizi.assistant.travel.DemoPlace
import com.cizi.assistant.travel.RouteEstimate
import kotlin.math.max
import kotlin.math.min

/** A touch/pinch interactive schematic. It has no map tiles, coordinates, GPS, or network source. */
class SchematicMapView(context: Context, private val route: RouteEstimate) : View(context) {
    private val road = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(48, 48, 66)
        style = Paint.Style.STROKE
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val sideRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(31, 31, 45)
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(132, 108, 255)
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(117, 195, 255) }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(230, 227, 245)
        textSize = context.resources.displayMetrics.density * 12f
    }
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var previousX = 0f
    private var previousY = 0f
    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom = (zoom * detector.scaleFactor).coerceIn(0.85f, 2.2f)
            invalidate()
            return true
        }
    })

    init {
        minimumHeight = (190f * context.resources.displayMetrics.density).toInt()
        isFocusable = true
        contentDescription = "Interactive offline schematic route between demo places. Drag to pan; pinch to zoom."
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(8, 8, 14))
        val save = canvas.save()
        canvas.translate(width * 0.5f + panX, height * 0.5f + panY)
        canvas.scale(zoom, zoom)
        val w = width * 0.42f
        val h = height * 0.36f
        val path = Path().apply {
            moveTo(-w, -h * 0.72f)
            cubicTo(-w * 0.2f, -h * 1.2f, w * 0.12f, h * 0.95f, w, h * 0.55f)
        }
        canvas.drawPath(path, road)
        val cross = Path().apply {
            moveTo(-w, h * 0.2f)
            cubicTo(-w * 0.1f, h * 0.65f, w * 0.1f, -h * 0.8f, w, -h * 0.45f)
            moveTo(-w * 0.55f, -h)
            lineTo(w * 0.42f, h)
        }
        canvas.drawPath(cross, sideRoad)
        val from = point(route.origin, w, h)
        val to = point(route.destination, w, h)
        val routePath = Path().apply {
            moveTo(from.first, from.second)
            cubicTo(from.first * 0.3f, from.second - h * 0.18f,
                to.first * 0.3f, to.second + h * 0.22f, to.first, to.second)
        }
        canvas.drawPath(routePath, routePaint)
        canvas.drawCircle(from.first, from.second, 8f, marker)
        canvas.drawCircle(to.first, to.second, 8f, Paint(marker).apply { color = Color.rgb(255, 155, 203) })
        canvas.drawText("Demo origin", from.first - 35f, from.second - 14f, text)
        canvas.drawText(route.destination.name, to.first - 36f, to.second + 26f, text)
        canvas.restoreToCount(save)
    }

    private fun point(place: DemoPlace, w: Float, h: Float): Pair<Float, Float> {
        val x = (place.x / 6f).coerceIn(0f, 1f)
        val y = (place.y / 5f).coerceIn(0f, 1f)
        return -w + 2f * w * x to (-h + 2f * h * y)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaler.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                previousX = event.x
                previousY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaler.isInProgress && event.pointerCount == 1) {
                    panX = (panX + event.x - previousX).coerceIn(-width * 0.35f, width * 0.35f)
                    panY = (panY + event.y - previousY).coerceIn(-height * 0.35f, height * 0.35f)
                    previousX = event.x
                    previousY = event.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }
}