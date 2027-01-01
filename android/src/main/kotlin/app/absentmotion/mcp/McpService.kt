package app.absentmotion.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import app.absentmotion.MainActivity
import app.absentmotion.R
import app.absentmotion.library.AppSettings

class McpService : Service() {
    private var wake: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.mcp_service_running), NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val settings = AppSettings(applicationContext)
        if (!settings.mcpEnabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(NOTIFY_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NOTIFY_ID, notification())
        if (!McpHost.listening || McpHost.port != settings.mcpPort || McpHost.token != settings.mcpToken) {
            val ok = McpHost.start(applicationContext, filesDir, settings.mcpPort, settings.mcpToken, { AppSettings(applicationContext).mcpEnabled }, app.absentmotion.BuildConfig.VERSION_NAME)
            if (!ok) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (settings.mcpRelayEnabled && settings.mcpRelayUrl.isNotBlank()) {
            if (!McpRelay.running || McpRelay.baseUrl != settings.mcpRelayUrl.trim().trimEnd('/')) {
                McpRelay.start(settings.mcpRelayUrl, settings.mcpToken)
            }
        } else {
            McpRelay.stop()
        }
        acquireWake()
        return START_STICKY
    }
    override fun onDestroy() {
        McpRelay.stop()
        McpHost.stop()
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        super.onDestroy()
    }

    private fun acquireWake() {
        if (wake?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AbsentMotion:mcp").apply {
            setReferenceCounted(false)
            acquire()
        }
    }
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, McpService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.mcp_service_running))
            .setContentText(getString(R.string.mcp_running, McpHost.port))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, getString(R.string.mcp_service_stop), stop)
            .build()
    }

    companion object {
        const val ACTION_STOP = "app.absentmotion.mcp.STOP"
        private const val CHANNEL = "mcp"
        private const val NOTIFY_ID = 47822
    }
}
