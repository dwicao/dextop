package com.dextop.browser.mcp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.dextop.browser.DextopApp
import com.dextop.browser.R
import com.dextop.browser.ui.BrowserActivity

/**
 * Optional foreground service keeping the Dextop loopback MCP HTTP server active
 * when Dextop is minimized behind Antigravity Go on a phone screen.
 */
class DextopMcpService : Service() {

    companion object {
        private const val CHANNEL_ID = "dextop_mcp_server"
        private const val NOTIF_ID = 4401

        fun syncServiceState(context: Context, state: McpServerState) {
            val appCtx = context.applicationContext
            if (state.enabled && state.keepAliveBackground) {
                val intent = Intent(appCtx, DextopMcpService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } else {
                appCtx.stopService(Intent(appCtx, DextopMcpService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as DextopApp
        val port = app.mcpServer.startIfEnabled() ?: DextopMcpServer.DEFAULT_PORT
        ensureChannel()

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, BrowserActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_desktop)
            .setContentTitle("Dextop MCP Server active")
            .setContentText("Listening on 127.0.0.1:$port/mcp for Antigravity Go")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Antigravity MCP Server",
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }
}
