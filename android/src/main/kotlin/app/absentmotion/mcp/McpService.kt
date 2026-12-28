package app.absentmotion.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import app.absentmotion.BuildConfig
import app.absentmotion.R
import app.absentmotion.pc.mcp.McpProjects
import app.absentmotion.pc.mcp.McpServer
import app.absentmotion.pc.mcp.McpTools
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom

class McpService : Service() {
    private var http: McpHttp? = null
    private var projects: McpProjects? = null
    private var awake: PowerManager.WakeLock? = null
    private val calls = Any()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        foreground()
        if (http != null) return START_NOT_STICKY
        val open = McpProjects(applicationContext)
        val tools by lazy { McpTools(open).all }
        try {
            http = McpHttp(PORT, secret(this)) { body ->
                val line = body.replace('\r', ' ').replace('\n', ' ') + "\n"
                val out = ByteArrayOutputStream()
                fun run() = McpServer(tools, { true }, BuildConfig.VERSION_NAME).serve(ByteArrayInputStream(line.toByteArray(Charsets.UTF_8)), out)
                if (line.contains("tools/call")) synchronized(calls) { run() } else run()
                out.toString("UTF-8").lineSequence().lastOrNull { it.isNotBlank() }
            }.also { it.start() }
        } catch (e: java.io.IOException) {
            android.util.Log.e("McpService", "Could not open port $PORT", e)
            stopSelf()
            return START_NOT_STICKY
        }
        projects = open
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "absentmotion:mcp").also { it.acquire(6 * 60 * 60 * 1000L) }
        running = true
        return START_NOT_STICKY
    }

    private fun foreground() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "MCP server", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, McpActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("MCP server is on").setContentText("127.0.0.1:$PORT").setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, notification)
    }

    override fun onDestroy() {
        running = false
        http?.stop()
        http = null
        projects?.let { open -> Thread { open.finish() }.start() }
        awake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        const val PORT = 8765
        private const val CHANNEL = "mcp"
        private const val ID = 8765

        @Volatile var running = false
            private set

        fun secret(context: Context): String {
            val prefs = context.getSharedPreferences("mcp", Context.MODE_PRIVATE)
            prefs.getString("secret", null)?.let { return it }
            val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
            val made = bytes.joinToString("") { "%02x".format(it) }
            prefs.edit().putString("secret", made).apply()
            return made
        }
    }
}
