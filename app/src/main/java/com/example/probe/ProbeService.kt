package com.example.probe

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProbeService : AccessibilityService() {

    private lateinit var wm: WindowManager
    private var bubble: TextView? = null

    private val sinceTake = ArrayList<String>()
    private var take = 0
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    companion object {
        const val FILE_NAME = "probe_dump.txt"
        const val MAX_LINES = 400
        var outFile: File? = null
    }

    override fun onServiceConnected() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dir = getExternalFilesDir(null) ?: filesDir
        outFile = File(dir, FILE_NAME)
        write("\n\n# SESI BARU ${stamp.format(Date())}\n" +
              "# device: ${Build.MANUFACTURER} ${Build.MODEL} | API ${Build.VERSION.SDK_INT}\n" +
              "# screen: ${resources.displayMetrics.widthPixels}x${resources.displayMetrics.heightPixels}\n")
        showBubble()
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        e ?: return
        val sb = StringBuilder()
        sb.append("[").append(clock.format(Date())).append("] ")
            .append(AccessibilityEvent.eventTypeToString(e.eventType))
            .append(" pkg=").append(e.packageName)
            .append(" cls=").append(e.className)
        if (e.text.isNotEmpty()) sb.append(" text=").append(e.text)
        e.contentDescription?.let { sb.append(" desc=").append(it) }
        if (e.itemCount >= 0) sb.append(" items=").append(e.itemCount)
        if (e.fromIndex >= 0 || e.toIndex >= 0)
            sb.append(" idx=").append(e.fromIndex).append("..").append(e.toIndex)
        if (e.action != 0) sb.append(" action=").append(e.action)
        try { e.source?.let { sb.append("\n        src: ").append(brief(it)) } } catch (_: Throwable) {}
        val line = sb.toString()
        sinceTake.add(line)
        if (sinceTake.size > MAX_LINES) sinceTake.removeAt(0)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showBubble() {
        if (bubble != null) return
        val tv = TextView(this).apply {
            text = "T1"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE62E7D32.toInt())
            }
        }
        val p = WindowManager.LayoutParams(
            dp(50), dp(50),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(6); y = dp(220)
        }

        var startX = 0; var startY = 0
        var downX = 0f; var downY = 0f
        var downAt = 0L; var moved = false

        tv.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = p.x; startY = p.y
                    downX = ev.rawX; downY = ev.rawY
                    downAt = SystemClock.uptimeMillis(); moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).toInt(); val dy = (ev.rawY - downY).toInt()
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true
                    if (moved) { p.x = startX + dx; p.y = startY + dy; wm.updateViewLayout(tv, p) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (SystemClock.uptimeMillis() - downAt > 600) marker() else take()
                    }
                    true
                }
                else -> false
            }
        }
        wm.addView(tv, p)
        bubble = tv
    }

    private fun marker() {
        write("\n>>>> MARK ${stamp.format(Date())} <<<<\n")
        Toast.makeText(this, "Marker ditulis", Toast.LENGTH_SHORT).show()
    }

    private fun take() {
        take++
        val sb = StringBuilder()
        sb.append("\n\n==================== TAKE ").append(take)
            .append("  ").append(stamp.format(Date())).append(" ====================\n")

        val root = try { rootInActiveWindow } catch (_: Throwable) { null }
        sb.append("active_root_pkg: ").append(root?.packageName ?: "NULL").append('\n')

        sb.append("\n--- EVENTS sejak take sebelumnya (").append(sinceTake.size).append(") ---\n")
        sinceTake.forEach { sb.append(it).append('\n') }
        sinceTake.clear()

        sb.append("\n--- WINDOWS ---\n")
        try {
            for (w in windows) {
                val b = Rect().also { w.getBoundsInScreen(it) }
                sb.append("win#").append(w.id)
                    .append(" type=").append(winType(w.type))
                    .append(" active=").append(w.isActive)
                    .append(" focused=").append(w.isFocused)
                    .append(" layer=").append(w.layer)
                    .append(" bounds=").append(b.toShortString())
                    .append(" rootPkg=").append(w.root?.packageName ?: "-")
                    .append(" rootCls=").append(w.root?.className ?: "-").append('\n')
            }
        } catch (t: Throwable) { sb.append("windows error: ").append(t).append('\n') }

        sb.append("\n--- NODE TREE (active window) ---\n")
        if (root == null) sb.append("(rootInActiveWindow NULL)\n")
        else dump(root, 0, "0", sb)

        try {
            for (w in windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && !w.isActive) {
                    w.root?.let {
                        sb.append("\n--- NODE TREE window #").append(w.id).append(" (inactive) ---\n")
                        dump(it, 0, "w${w.id}", sb)
                    }
                }
            }
        } catch (_: Throwable) {}

        sb.append("\n==================== END TAKE ").append(take).append(" ====================\n")
        write(sb.toString())
        bubble?.text = "T${take + 1}"
        Toast.makeText(this, "Take $take tersimpan", Toast.LENGTH_SHORT).show()
    }

    private fun dump(n: AccessibilityNodeInfo, depth: Int, path: String, sb: StringBuilder) {
        if (depth > 40) return
        val b = Rect().also { n.getBoundsInScreen(it) }
        sb.append("  ".repeat(depth)).append('[').append(path).append("] ")
            .append(n.className ?: "?")
        n.viewIdResourceName?.let { sb.append(" id=").append(it) }
        n.text?.let { if (it.isNotEmpty()) sb.append(" text=\"").append(it).append('"') }
        n.contentDescription?.let { if (it.isNotEmpty()) sb.append(" desc=\"").append(it).append('"') }
        if (Build.VERSION.SDK_INT >= 26) n.hintText?.let { sb.append(" hint=\"").append(it).append('"') }
        if (Build.VERSION.SDK_INT >= 30) n.stateDescription?.let { sb.append(" state=\"").append(it).append('"') }
        sb.append(" bounds=").append(b.toShortString())

        val f = ArrayList<String>()
        if (n.isClickable) f += "clickable"
        if (n.isLongClickable) f += "longClickable"
        if (n.isScrollable) f += "scrollable"
        if (n.isEditable) f += "editable"
        if (n.isFocusable) f += "focusable"
        if (n.isFocused) f += "focused"
        if (n.isSelected) f += "selected"
        if (n.isCheckable) f += "checkable"
        if (n.isChecked) f += "checked"
        if (n.isPassword) f += "password"
        if (!n.isEnabled) f += "DISABLED"
        if (!n.isVisibleToUser) f += "offscreen"
        if (f.isNotEmpty()) sb.append(" {").append(f.joinToString(",")).append('}')

        val acts = n.actionList
        if (!acts.isNullOrEmpty()) sb.append(" acts=").append(acts.joinToString("/") { actName(it.id) })
        sb.append('\n')

        for (i in 0 until n.childCount) {
            val c = try { n.getChild(i) } catch (_: Throwable) { null } ?: continue
            dump(c, depth + 1, "$path/$i", sb)
        }
    }

    private fun brief(n: AccessibilityNodeInfo): String {
        val b = Rect().also { n.getBoundsInScreen(it) }
        return "${n.className} id=${n.viewIdResourceName} text=\"${n.text}\" " +
               "desc=\"${n.contentDescription}\" bounds=${b.toShortString()} clickable=${n.isClickable}"
    }

    private fun actName(id: Int) = when (id) {
        AccessibilityNodeInfo.ACTION_CLICK -> "CLICK"
        AccessibilityNodeInfo.ACTION_LONG_CLICK -> "LONG_CLICK"
        AccessibilityNodeInfo.ACTION_FOCUS -> "FOCUS"
        AccessibilityNodeInfo.ACTION_SET_TEXT -> "SET_TEXT"
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> "SCROLL_FWD"
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> "SCROLL_BWD"
        AccessibilityNodeInfo.ACTION_EXPAND -> "EXPAND"
        AccessibilityNodeInfo.ACTION_COLLAPSE -> "COLLAPSE"
        AccessibilityNodeInfo.ACTION_DISMISS -> "DISMISS"
        AccessibilityNodeInfo.ACTION_SET_SELECTION -> "SET_SEL"
        else -> "0x${Integer.toHexString(id)}"
    }

    private fun winType(t: Int) = when (t) {
        AccessibilityWindowInfo.TYPE_APPLICATION -> "APP"
        AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "KEYBOARD"
        AccessibilityWindowInfo.TYPE_SYSTEM -> "SYSTEM"
        AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "A11Y_OVERLAY"
        else -> "OTHER($t)"
    }

    private fun write(s: String) {
        try {
            val f = outFile ?: return
            f.parentFile?.mkdirs()
            f.appendText(s)
        } catch (t: Throwable) {
            Toast.makeText(this, "tulis gagal: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }
}
