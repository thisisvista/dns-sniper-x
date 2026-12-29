package com.thisisvista.dnssniperx.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.thisisvista.dnssniperx.MainActivity
import com.thisisvista.dnssniperx.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns long-running user-initiated DNS scans independently of the Activity/Compose
 * lifecycle. Progress is persisted so the UI can be recreated while the service runs.
 */
class DnsScanForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.thisisvista.dnssniperx.action.START_SCAN"
        const val ACTION_STOP = "com.thisisvista.dnssniperx.action.STOP_SCAN"
        const val EXTRA_RETRY_UNSUCCESSFUL = "retry_unsuccessful"
        const val EXTRA_SOURCE_FILTER = "source_filter"
        const val PREFERENCES = "dns_scan_runtime"
        const val KEY_SPEED_MODE = "speed_mode"

        internal fun resolveSourceFilter(
            requestedFilter: String?,
            resumePrevious: Boolean,
            savedFilter: String?
        ): String {
            return requestedFilter?.takeIf { it.isNotBlank() }
                ?: if (resumePrevious) savedFilter?.takeIf { it.isNotBlank() } ?: "ALL"
                else "ALL"
        }
        private const val CHANNEL_ID = "dns_scan_channel"
        private const val NOTIFICATION_ID = 4107
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var scanJob: Job? = null
    @Volatile private var latestStartId: Int = 0
    private val state by lazy {
        getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    }
    private val notifications by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (intent?.action) {
            ACTION_STOP -> {
                state.edit()
                    .putBoolean("paused", true)
                    .putString("message", "Pausing scan…")
                    .apply()
                val job = scanJob
                if (job != null) {
                    job.cancel()
                } else {
                    publishState(false, state.getString("progress", "") ?: "", "Scan paused. Completed results are saved; resume to continue.")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val resumePrevious = state.getBoolean("paused", false)
                val retry = if (resumePrevious) state.getBoolean("retry", false)
                    else intent.getBooleanExtra(EXTRA_RETRY_UNSUCCESSFUL, false)
                val filter = resolveSourceFilter(
                    requestedFilter = intent.getStringExtra(EXTRA_SOURCE_FILTER),
                    resumePrevious = resumePrevious,
                    savedFilter = state.getString("source_filter", "ALL")
                )
                state.edit()
                    .putBoolean("retry", retry)
                    .putString("source_filter", filter)
                    .putBoolean("paused", false)
                    .apply()
                if (scanJob?.isActive != true) {
                    startAsForeground()
                    launchScan(retry, filter)
                }
                return START_STICKY
            }

            null -> {
                // Android may recreate a sticky foreground service after process pressure.
                if (state.getBoolean("running", false)) {
                    startAsForeground()
                    launchScan(
                        state.getBoolean("retry", false),
                        state.getString("source_filter", "ALL") ?: "ALL"
                    )
                    return START_STICKY
                }
                stopSelf(startId)
                return START_NOT_STICKY
            }

            else -> return START_NOT_STICKY
        }
    }

    private fun launchScan(retryUnsuccessful: Boolean, sourceFilter: String) {
        val previous = scanJob
        scanJob = serviceScope.launch {
            // F-01: never overlap a cancelling scan; wait for it to unwind first.
            previous?.cancelAndJoin()
            val completedCounter = AtomicInteger(0)
            var total = 0
            var pausedForThermal = false
            var diagnosticsDao: ResolverDao? = null
            try {
                publishState(true, "0 / 0", "Preparing DNS scan…")
                val dao = ResolverDatabase.getInstance(applicationContext).resolverDao()
                diagnosticsDao = dao
                AppLogger.record(dao, applicationContext, "INFO", "dns-scan", "DNS scan started", stage = "startup", identifier = if (retryUnsuccessful) "retry:$sourceFilter" else sourceFilter)
                total = dao.countPendingScan(retryUnsuccessful, sourceFilter)
                if (total == 0) {
                    val emptyMessage = if (retryUnsuccessful) {
                        "No previously tested DNS entries need a retry."
                    } else {
                        "No untested DNS entries remain. Use Retry unsuccessful / warnings to test them again."
                    }
                    publishState(false, "0 / 0", emptyMessage)
                    return@launch
                }

                publishState(true, "0 / $total", "DNS scan started.")
                var lastId = 0L
                var batchIndex = 0

                while (true) {
                    // Re-read per batch so a speed change applies to the next
                    // batch; the mode is only a ceiling (see ScanResourcePolicy).
                    val speedMode = ScanSpeedMode.fromName(state.getString(KEY_SPEED_MODE, null))
                    val batchSize = ScanResourcePolicy.batchSize(speedMode)
                    val batch = dao.getPendingScanBatch(
                        retryUnsuccessful = retryUnsuccessful,
                        sourceFilter = sourceFilter,
                        afterId = lastId,
                        limit = batchSize
                    )
                    if (batch.isEmpty()) break
                    lastId = batch.last().id
                    batchIndex++

                    val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                    val batteryManager = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                    val batteryPercent = batteryManager
                        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                        .takeIf { it in 0..100 } ?: -1
                    val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        powerManager.currentThermalStatus
                    } else {
                        PowerManager.THERMAL_STATUS_NONE
                    }

                    if (ScanResourcePolicy.shouldPauseForThermal(thermalStatus)) {
                        pausedForThermal = true
                        state.edit().putBoolean("paused", true).apply()
                        publishState(
                            false,
                            "${completedCounter.get()} / $total",
                            "Scan paused automatically because the device is critically hot. Let it cool, then resume."
                        )
                        AppLogger.record(dao, applicationContext, "WARN", "dns-scan", "Scan paused because the device reached a critical thermal state", stage = "thermal-pause", identifier = "${completedCounter.get()}/$total")
                        break
                    }

                    val parallelism = ScanResourcePolicy.recommendedParallelism(
                        thermalStatus = thermalStatus,
                        batteryPercent = batteryPercent,
                        powerSaveMode = powerManager.isPowerSaveMode,
                        mode = speedMode
                    )
                    val totalBatches = (total + batchSize - 1) / batchSize
                    val capReason = ScanResourcePolicy.capReason(
                        thermalStatus = thermalStatus,
                        batteryPercent = batteryPercent,
                        powerSaveMode = powerManager.isPowerSaveMode,
                        mode = speedMode
                    )
                    state.edit()
                        .putString("speed_mode_label", speedMode.label)
                        .putInt("parallelism", parallelism)
                        .putInt("speed_mode_workers", speedMode.workers)
                        .putString("parallelism_cap_reason", capReason ?: "")
                        .apply()
                    publishState(
                        true,
                        "${completedCounter.get()} / $total",
                        "Scanning batch $batchIndex of $totalBatches… (${speedMode.label}, parallelism $parallelism)"
                    )

                    DnsProbe.scan(batch, parallelism = parallelism) { result ->
                        val best = listOfNotNull(
                            result.udp.latencyMs.takeIf { result.udp.status == "PASS" },
                            result.tcp.latencyMs.takeIf { result.tcp.status == "PASS" }
                        ).minOrNull()
                        val overall = when {
                            result.udp.status == "PASS" || result.tcp.status == "PASS" -> "DNS_PASS"
                            result.udp.status == "TIMEOUT" || result.tcp.status == "TIMEOUT" -> "TIMEOUT"
                            else -> "FAILED"
                        }
                        val resolver = batch.firstOrNull { it.id == result.resolverId }
                        val testedAt = System.currentTimeMillis()
                        dao.saveScanResult(
                            history = ScanHistoryEntity(
                                resolverAddress = resolver?.address ?: "Unknown",
                                resolverPort = resolver?.port ?: 53,
                                testedAt = testedAt,
                                udpStatus = result.udp.status,
                                udpLatencyMs = result.udp.latencyMs,
                                tcpStatus = result.tcp.status,
                                tcpLatencyMs = result.tcp.latencyMs,
                                scanMode = if (retryUnsuccessful) "RETRY" else "SCAN"
                            ),
                            resolverId = result.resolverId,
                            udpStatus = result.udp.status,
                            udpLatencyMs = result.udp.latencyMs,
                            tcpStatus = result.tcp.status,
                            tcpLatencyMs = result.tcp.latencyMs,
                            testedAt = testedAt,
                            overallStatus = overall,
                            bestLatency = best,
                            note = DnsProbe.buildDiagnosticNote(result.udp.detail, result.tcp.detail)
                        )
                        val completedNow = completedCounter.incrementAndGet()
                        // Refresh progress every second result: smooth numbers
                        // without a prefs write + notification per DNS entry.
                        if (completedNow % 2 == 0 || completedNow == total) {
                            publishState(true, "$completedNow / $total", "Scanning DNS…")
                        }
                    }
                    publishState(true, "${completedCounter.get()} / $total", "Scanning DNS…")
                }

                if (!pausedForThermal) {
                    publishState(false, "${completedCounter.get()} / $total", "Scan complete: ${completedCounter.get()} DNS entries tested and saved.")
                    AppLogger.record(dao, applicationContext, "INFO", "dns-scan", "DNS scan completed", stage = "complete", identifier = "${completedCounter.get()}/$total")
                }
            } catch (cancelled: CancellationException) {
                val pauseDetail = if (cancelled.message?.contains("time limit", ignoreCase = true) == true) {
                    "Scan paused by Android's background time limit. Open the app and resume; completed results are saved."
                } else {
                    "Scan paused. Completed results are saved; resume to continue with the remaining DNS entries."
                }
                publishState(false, "${completedCounter.get()} / $total", pauseDetail)
                if (cancelled.message?.contains("time limit", ignoreCase = true) == true) {
                    diagnosticsDao?.let { AppLogger.record(it, applicationContext, "WARN", "dns-scan", "Scan paused by Android foreground-service time limit", stage = "service-timeout", identifier = "${completedCounter.get()}/$total") }
                }
                throw cancelled
            } catch (exception: Exception) {
                diagnosticsDao?.let { AppLogger.record(it, applicationContext, "ERROR", "dns-scan", "DNS scan failed", error = exception, stage = "scan", identifier = "${completedCounter.get()}/$total") }
                publishState(false, "${completedCounter.get()} / $total", "Scan stopped: ${exception.message ?: "Unknown error"}. Completed results remain saved; you can retry.")
            } finally {
                // F-01: only the current job may tear the service down.
                if (scanJob === currentCoroutineContext()[Job]) {
                    scanJob = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(latestStartId)
                }
            }
        }
    }

    private fun publishState(running: Boolean, progress: String, message: String) {
        state.edit()
            .putBoolean("running", running)
            .putString("progress", progress)
            .putString("message", message)
            .apply()

        if (running) {
            notifications.notify(NOTIFICATION_ID, buildNotification(message, progress))
        }
    }

    private fun startAsForeground() {
        val notification = buildNotification("Preparing DNS scan…", "Starting")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "DNS scan",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress while DNS SniperX scans resolvers in the background."
            }
            notifications.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String, progress: String): Notification {
        val stopIntent = Intent(this, DnsScanForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            2,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("DNS SniperX scan")
            .setContentText("$message ($progress)")
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(null, "Pause", stopPendingIntent).build()
            )
            .build()
    }

    /** Android 15+ limits dataSync foreground services to six hours per 24-hour window. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        if ((fgsType and ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) != 0) {
            state.edit()
                .putBoolean("paused", true)
                .putBoolean("running", false)
                .putString("message", "Scan paused by Android's background time limit. Open the app and resume; completed results are saved.")
                .commit()
            scanJob?.cancel(CancellationException("Android dataSync foreground-service time limit reached"))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        } else {
            stopSelf(startId)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scanJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
