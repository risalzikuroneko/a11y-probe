package com.example.probe

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File

class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        val info = TextView(this)
        fun refresh() {
            val f = File(getExternalFilesDir(null), ProbeService.FILE_NAME)
            info.text = "File:\n${f.absolutePath}\n\nUkuran: ${if (f.exists()) f.length() / 1024 else 0} KB"
        }
        refresh()

        fun btn(label: String, act: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { act(); refresh() }
        }

        root.addView(info)
        root.addView(btn("Buka Setting Aksesibilitas") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(btn("Share file dump") {
            val f = File(getExternalFilesDir(null), ProbeService.FILE_NAME)
            if (!f.exists()) return@btn
            val uri = FileProvider.getUriForFile(this, "$packageName.fp", f)
            startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Kirim dump"))
        })
        root.addView(btn("Hapus file dump") {
            File(getExternalFilesDir(null), ProbeService.FILE_NAME).delete()
        })
        setContentView(root)
    }
}
