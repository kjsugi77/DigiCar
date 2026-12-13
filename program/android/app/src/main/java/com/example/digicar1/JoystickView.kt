package com.example.digicar1

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

class JoystickView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var centerX = 0f
    private var centerY = 0f
    private var baseRadius = 0f
    private var hatRadius = 0f

    private var joystickX = 0f
    private var joystickY = 0f

    // 0: Both, 1: Vertical only, 2: Horizontal only
    var axisMode = 0

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E0E0E0")
        style = Paint.Style.FILL
    }

    private val hatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#757575")
        style = Paint.Style.FILL
    }

    interface OnJoystickMoveListener {
        fun onValueChanged(x: Float, y: Float) // Range: -1.0 to 1.0
    }

    private var listener: OnJoystickMoveListener? = null

    fun setOnJoystickMoveListener(listener: OnJoystickMoveListener) {
        this.listener = listener
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        centerX = w / 2f
        centerY = h / 2f
        baseRadius = min(w, h) / 2.5f
        hatRadius = baseRadius / 2f
        resetJoystick()
    }

    private fun resetJoystick() {
        joystickX = centerX
        joystickY = centerY
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(centerX, centerY, baseRadius, basePaint)
        canvas.drawCircle(joystickX, joystickY, hatRadius, hatPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                var dx = if (axisMode == 1) 0f else event.x - centerX
                var dy = if (axisMode == 2) 0f else event.y - centerY
                val distance = hypot(dx, dy)

                if (distance < baseRadius) {
                    joystickX = centerX + dx
                    joystickY = centerY + dy
                } else {
                    val ratio = baseRadius / distance
                    joystickX = centerX + dx * ratio
                    joystickY = centerY + dy * ratio
                }
                notifyListener()
            }
            MotionEvent.ACTION_UP -> {
                resetJoystick()
                notifyListener()
            }
        }
        invalidate()
        return true
    }

    private fun notifyListener() {
        val x = (joystickX - centerX) / baseRadius
        val y = (centerY - joystickY) / baseRadius // Invert Y so up is positive
        listener?.onValueChanged(x, y)
    }
}
