package app.absentmotion.mcp

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class McpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        val path = "/mcp/${McpService.secret(this)}"
        val command = "cloudflared tunnel --url http://127.0.0.1:${McpService.PORT}"
        var on = McpService.running
        val toggle = Button(this)
        fun label() { toggle.text = if (on) "Stop server" else "Start server" }
        label()
        toggle.setOnClickListener {
            val service = Intent(this, McpService::class.java)
            if (on) stopService(service) else startForegroundService(service)
            on = !on
            label()
        }
        val info = TextView(this).apply {
            textSize = 15f
            setTextIsSelectable(true)
            text = "1. Start the server.\n2. In Termux run:\n$command\n3. In Claude, add a custom connector with the https://….trycloudflare.com address followed by:\n$path\n\nAnyone with the full address can edit your projects. Do not share it. Close a project in the editor before an AI app changes it."
        }
        fun copy(title: String, value: String) = Button(this).apply {
            text = title
            setOnClickListener { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, value)) }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(toggle)
            addView(info)
            addView(copy("Copy Termux command", command))
            addView(copy("Copy secret path", path))
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(column) })
    }
}
