package com.example.awmassist

import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.*
import android.widget.*
import org.json.JSONObject

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private val prefs by lazy { getSharedPreferences("awm_assist", MODE_PRIVATE) }
    private val blue = Color.rgb(0, 174, 255)
    private val dark = Color.rgb(12, 20, 36)
    private var bubbleSize = 58
    private var opacity = 85

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        bubbleSize = prefs.getInt("size", 58)
        opacity = prefs.getInt("opacity", 85)
        startAsForeground()
        showBubble()
    }

    private fun startAsForeground() {
        val channelId = "awm_assist_overlay"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(channelId, "AWM ASSIST", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, channelId)
        } else Notification.Builder(this)
        notification.setContentTitle("AWM ASSIST is running")
            .setContentText("Tap the floating button to open the control panel")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
        startForeground(41, notification.build())
    }

    private fun overlayType() = if (Build.VERSION.SDK_INT >= 26)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

    private fun showBubble() {
        if (bubble != null) return
        val view = TextView(this).apply {
            text = "AWM"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = shape(blue, 255, true)
            elevation = 12f
        }
        val sizePx = dp(bubbleSize)
        val params = WindowManager.LayoutParams(sizePx, sizePx, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12); y = dp(180)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(5)) moved = true
                    params.x = startX + dx; params.y = startY + dy
                    wm.updateViewLayout(view, params); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) togglePanel(); true }
                else -> true
            }
        }
        wm.addView(view, params)
        bubble = view; bubbleParams = params
    }

    private fun togglePanel() {
        if (panel != null) { removePanel(); return }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = shape(dark, 245, false)
            elevation = 18f
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply { text = "AWM ASSIST"; textSize = 18f; setTextColor(blue); setTypeface(null, 1) }
        val close = Button(this).apply { text = "CLOSE"; setOnClickListener { removePanel() } }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f)); header.addView(close)
        box.addView(header)
        box.addView(label("Floating button size: ${bubbleSize}dp"))
        val sizeSeek = SeekBar(this).apply { max = 100; progress = bubbleSize - 30 }
        sizeSeek.setOnSeekBarChangeListener(simpleSeek { value ->
            bubbleSize = value + 30; prefs.edit().putInt("size", bubbleSize).apply(); resizeBubble()
            (box.getChildAt(1) as TextView).text = "Floating button size: ${bubbleSize}dp"
        })
        box.addView(sizeSeek)
        box.addView(label("Opacity: $opacity%"))
        val alphaSeek = SeekBar(this).apply { max = 100; progress = opacity }
        alphaSeek.setOnSeekBarChangeListener(simpleSeek { value ->
            opacity = value; prefs.edit().putInt("opacity", opacity).apply(); bubble?.alpha = opacity / 100f
            (box.getChildAt(3) as TextView).text = "Opacity: $opacity%"
        })
        box.addView(alphaSeek)
        box.addView(label("Saved profiles"))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val spinner = Spinner(this)
        val names = getPresetNames().toMutableList()
        if (names.isEmpty()) names.add("No saved profiles")
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        val load = Button(this).apply { text = "LOAD"; setOnClickListener { val n = spinner.selectedItem?.toString(); if (n != null) loadPreset(n, sizeSeek, alphaSeek, box) } }
        val save = Button(this).apply { text = "SAVE"; setOnClickListener { askPresetName { name -> savePreset(name); val updated = getPresetNames(); spinner.adapter = ArrayAdapter(this@OverlayService, android.R.layout.simple_spinner_dropdown_item, updated); Toast.makeText(this@OverlayService, "Saved $name", Toast.LENGTH_SHORT).show() } } }
        row.addView(spinner, LinearLayout.LayoutParams(0, dp(48), 1f)); row.addView(load); row.addView(save)
        box.addView(row)
        box.addView(label("Floating button and interface customization only; no automated firing or aiming."))
        val params = WindowManager.LayoutParams(dp(300), -2, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER; x = 0; y = 0 }
        wm.addView(box, params); panel = box; panelParams = params
    }

    private fun loadPreset(name: String, sizeSeek: SeekBar, alphaSeek: SeekBar, box: LinearLayout) {
        val raw = prefs.getString("preset_$name", null) ?: return
        val data = JSONObject(raw)
        bubbleSize = data.optInt("size", 58); opacity = data.optInt("opacity", 85)
        prefs.edit().putInt("size", bubbleSize).putInt("opacity", opacity).apply()
        sizeSeek.progress = bubbleSize - 30; alphaSeek.progress = opacity; resizeBubble(); bubble?.alpha = opacity / 100f
        (box.getChildAt(1) as TextView).text = "Floating button size: ${bubbleSize}dp"
        (box.getChildAt(3) as TextView).text = "Opacity: $opacity%"
    }

    private fun savePreset(name: String) {
        val json = JSONObject().put("size", bubbleSize).put("opacity", opacity)
        prefs.edit().putString("preset_$name", json.toString()).apply()
        val set = prefs.getStringSet("preset_names", emptySet())!!.toMutableSet(); set.add(name)
        prefs.edit().putStringSet("preset_names", set).apply()
    }

    private fun getPresetNames(): List<String> = prefs.getStringSet("preset_names", emptySet())!!.toList().sorted()

    private fun askPresetName(done: (String) -> Unit) {
        val input = EditText(this).apply { hint = "Example: Default AWM" }
        AlertDialog.Builder(this).setTitle("Save profile") .setView(input)
            .setNegativeButton("CANCEL", null).setPositiveButton("SAVE") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && name.length <= 30) done(name) else Toast.makeText(this, "Name must be 1–30 characters", Toast.LENGTH_SHORT).show()
            }.create().apply { window?.setType(overlayType()); show() }
    }

    private fun resizeBubble() {
        val v = bubble ?: return; val p = bubbleParams ?: return
        p.width = dp(bubbleSize); p.height = dp(bubbleSize); wm.updateViewLayout(v, p)
    }
    private fun removePanel() { panel?.let { try { wm.removeView(it) } catch (_: Exception) {} }; panel = null; panelParams = null }
    private fun label(value: String) = TextView(this).apply { text = value; setTextColor(Color.WHITE); textSize = 13f; setPadding(0, dp(8), 0, dp(3)) }
    private fun shape(color: Int, alpha: Int, circle: Boolean) = GradientDrawable().apply {
        shape = if (circle) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
        setColor(Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color)))
        if (!circle) { cornerRadius = dp(18).toFloat(); setStroke(dp(1), blue) }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun simpleSeek(change: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) change(progress) }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
    }

    override fun onDestroy() {
        removePanel(); bubble?.let { try { wm.removeView(it) } catch (_: Exception) {} }; bubble = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
