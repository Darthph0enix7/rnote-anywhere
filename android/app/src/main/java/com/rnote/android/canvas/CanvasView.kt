package com.rnote.android.canvas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.text.InputType
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import com.rnote.android.engine.now

/** The drawing area. Shows one [Editor] at a time and passes all input on to it. */
class CanvasView(context: Context) : ViewGroup(context) {
    private val density = resources.displayMetrics.density.toDouble()
    private val inputMethods = context.getSystemService(InputMethodManager::class.java)
    val frontBuffer = FrontBuffer(context)

    var editor: Editor? = null
        set(value) {
            if (field === value) return
            field?.detach()
            field = value
            value?.attach(this)
            if (width > 0) value?.resize(width, height, density)
        }

    init {
        setWillNotDraw(false)
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
        addView(frontBuffer.view)
    }

    // Cursor

    private var regularCursor: PointerIcon? = null
    private var drawingCursor: PointerIcon? = null
    private var drawing = false

    /** What a mouse shows over the page, and from Android 14 on also a hovering pen. */
    fun setCursors(regular: PointerIcon, whileDrawing: PointerIcon) {
        regularCursor = regular
        drawingCursor = whileDrawing
        pointerIcon = if (drawing) whileDrawing else regular
    }

    internal fun showDrawing(on: Boolean) {
        if (drawing == on) return
        drawing = on
        pointerIcon = if (on) drawingCursor else regularCursor
    }

    // Size and drawing

    override fun onMeasure(width: Int, height: Int) {
        setMeasuredDimension(MeasureSpec.getSize(width), MeasureSpec.getSize(height))
        // As large as the window, because a new size is slow and the view changes while the sidebar moves
        fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        val root = rootView
        frontBuffer.view.measure(exactly(maxOf(measuredWidth, root.width)), exactly(maxOf(measuredHeight, root.height)))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        frontBuffer.view.layout(0, 0, frontBuffer.view.measuredWidth, frontBuffer.view.measuredHeight)
        frontBuffer.clip = Rect(0, 0, width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        editor?.resize(w, h, density)
        // In this frame, because the next one would be late
        editor?.renderer?.prepare()
    }

    private var frameRequested = false

    fun requestFrame() {
        if (frameRequested) return
        frameRequested = true
        postOnAnimation {
            frameRequested = false
            editor?.prepareFrame(now())
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.clipRect(0, 0, width, height)
        editor?.renderer?.draw(canvas)
    }

    // Pen, touch and mouse

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val editor = editor ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == SPEN_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            // Get every sample when it is measured, not once per frame
            requestUnbufferedDispatch(event)
            requestFocus()
        }
        translate(event, density)?.let(editor.input::handle)
        return true
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        translate(event, density)?.let { editor?.input?.handle(it) }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_SCROLL) return super.onGenericMotionEvent(event)
        val dx = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
        val dy = -event.getAxisValue(MotionEvent.AXIS_VSCROLL)
        editor?.input?.scroll(dx * WHEEL_DP, dy * WHEEL_DP, event.x / density, event.y / density, modifiers(event.metaState))
        return true
    }

    // Keyboard

    override fun onCheckIsTextEditor() = editor?.typing == true

    override fun onCreateInputConnection(info: EditorInfo): InputConnection? {
        val editor = editor?.takeIf { it.typing } ?: return null
        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_ENTER_ACTION
        info.initialSelStart = 1
        info.initialSelEnd = 1
        return TextConnection(this, editor)
    }

    /** The cursor moved, so the keyboard must forget what was typed before. */
    fun restartInput() = inputMethods.restartInput(this)

    fun showKeyboard(show: Boolean) {
        if (show) {
            requestFocus()
            inputMethods.showSoftInput(this, 0)
        } else inputMethods.hideSoftInputFromWindow(windowToken, 0)
    }

    override fun onKeyDown(code: Int, event: KeyEvent) = editor?.keyDown(event) == true || super.onKeyDown(code, event)

    override fun onKeyUp(code: Int, event: KeyEvent): Boolean {
        editor?.keyUp(event)
        return super.onKeyUp(code, event)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        if (Build.VERSION.SDK_INT >= 30) {
            val place = IntArray(2).also(::getLocationInWindow)
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            val below = rootView.height - place[1] - height
            editor?.covered = maxOf(0, keyboard - below) / density
        }
        return super.onApplyWindowInsets(insets)
    }

    companion object {
        /** A finger contact wider than this is the palm. In dp: a fingertip is about 60 dp, a palm much more. */
        const val PALM_MAJOR_DP = 110.0

        /** One step of a mouse wheel. */
        private const val WHEEL_DP = 64.0

        // Samsung reports these instead while the button of its pen is held
        private const val SPEN_DOWN = 211
        private const val SPEN_UP = 212
        private const val SPEN_MOVE = 213
        private const val SPEN_CANCEL = 214

        /** Bits of held keys: 1 shift, 2 ctrl, 4 alt. */
        fun modifiers(meta: Int): Int {
            fun bit(keys: Int, bit: Int) = if (meta and keys != 0) bit else 0
            return bit(KeyEvent.META_SHIFT_ON, 1) or bit(KeyEvent.META_CTRL_ON or KeyEvent.META_META_ON, 2) or
                bit(KeyEvent.META_ALT_ON, 4)
        }

        /** To dp and to the terms of [PointerInput]. Null if it is not for the drawing area. */
        fun translate(e: MotionEvent, density: Double): PointerEvent? {
            val action = when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN, SPEN_DOWN -> Action.DOWN
                MotionEvent.ACTION_MOVE, SPEN_MOVE -> Action.MOVE
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, SPEN_UP -> Action.UP
                MotionEvent.ACTION_CANCEL, SPEN_CANCEL -> Action.CANCEL
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> Action.HOVER
                MotionEvent.ACTION_HOVER_EXIT -> Action.HOVER_EXIT
                else -> return null
            }
            val history = if (action == Action.MOVE) e.historySize else 0
            val pointers = List(e.pointerCount) { pointer(e, it, history, density) }
            val changed = e.actionIndex.coerceIn(0, pointers.size - 1)
            fun held(button: Int) = e.buttonState and button != 0
            val mouse = pointers[changed].tool == Tool.MOUSE
            val spen = e.actionMasked in SPEN_DOWN..SPEN_CANCEL
            return PointerEvent(
                action, e.eventTime.toDouble(), pointers, changed,
                // Some devices report the buttons of a pen like those of a mouse
                primaryButton = !mouse && (spen || held(MotionEvent.BUTTON_STYLUS_PRIMARY) || held(MotionEvent.BUTTON_SECONDARY)),
                secondaryButton = if (mouse) held(MotionEvent.BUTTON_SECONDARY)
                    else held(MotionEvent.BUTTON_STYLUS_SECONDARY) || held(MotionEvent.BUTTON_TERTIARY),
                middleButton = mouse && held(MotionEvent.BUTTON_TERTIARY),
                modifiers = modifiers(e.metaState),
                canceled = Build.VERSION.SDK_INT >= 33 && e.flags and MotionEvent.FLAG_CANCELED != 0,
            )
        }

        private fun pointer(e: MotionEvent, i: Int, history: Int, density: Double): Pointer {
            val tool = when (e.getToolType(i)) {
                MotionEvent.TOOL_TYPE_STYLUS -> Tool.PEN
                MotionEvent.TOOL_TYPE_ERASER -> Tool.ERASER
                MotionEvent.TOOL_TYPE_MOUSE -> Tool.MOUSE
                MotionEvent.TOOL_TYPE_FINGER -> Tool.FINGER
                else -> if (e.isFromSource(InputDevice.SOURCE_STYLUS)) Tool.PEN else Tool.FINGER
            }
            // A wide contact is a palm, not a finger that taps or long-presses
            val palm = tool == Tool.FINGER && e.getTouchMajor(i) / density > PALM_MAJOR_DP
            // The pressure of a finger or a mouse says nothing
            val hasPressure = tool == Tool.PEN || tool == Tool.ERASER
            val samples = DoubleArray((history + 1) * 4)
            fun put(at: Int, x: Float, y: Float, pressure: Float, time: Long) {
                samples[at * 4] = x / density
                samples[at * 4 + 1] = y / density
                samples[at * 4 + 2] = if (hasPressure) pressure.toDouble().coerceIn(0.0, 1.0) else 0.5
                samples[at * 4 + 3] = time.toDouble()
            }
            for (h in 0 until history) {
                put(h, e.getHistoricalX(i, h), e.getHistoricalY(i, h), e.getHistoricalPressure(i, h), e.getHistoricalEventTime(h))
            }
            put(history, e.getX(i), e.getY(i), e.getPressure(i), e.eventTime)
            return Pointer(e.getPointerId(i), tool, samples, palm)
        }
    }
}
