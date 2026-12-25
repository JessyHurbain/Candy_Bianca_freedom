package com.candybianca.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Service visible en arrière-plan : interroge la machine avec une cadence adaptative
 * (30 s pendant un cycle, 5 min quand elle est prête, arrêtée ou hors ligne), reprend
 * immédiatement au retour du Wi-Fi, et affiche une notification quand le cycle est
 * terminé ou en erreur.
 */
class CycleMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var lastStatus: MachineStatus? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile
    private var networkEventAt = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val pollLock = Mutex()
    private val anomalyDetector = AnomalyDetector()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        registerNetworkWake()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initial = buildOngoing("Surveillance active", "En attente d'un cycle")
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ONGOING, initial, type)
        Prefs(applicationContext).monitorHeartbeatAt = System.currentTimeMillis()
        MonitorWatchdog.cancelStopped(this)
        if (job?.isActive != true) {
            job = scope.launch { loop() }
        }
        when (intent?.action) {
            ACTION_PAUSE -> scope.launch { handleCommand(QuickActions.PAUSE) }
            ACTION_STOP -> scope.launch { handleCommand(QuickActions.STOP) }
            ACTION_REPLAY -> scope.launch { handleReplay() }
            ACTION_LAUNCH_FAVORITE -> scope.launch { handleLaunchFavorite() }
            ACTION_MAINTENANCE_DONE -> markMaintenanceDone()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        job?.cancel()
        unregisterNetworkWake()
        wake.close()
        scope.cancel()
        super.onDestroy()
    }

    // -------------------------------------------------------------- boucle

    /** Réveille la boucle dès qu'un réseau (le Wi-Fi maison) revient. */
    private fun registerNetworkWake() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkEventAt = System.currentTimeMillis()
                wake.trySend(Unit)
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkWake() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private suspend fun loop() {
        val prefs = Prefs(applicationContext)
        val history = HistoryStore(applicationContext)
        while (currentCoroutineContext().isActive) {
            prefs.monitorHeartbeatAt = System.currentTimeMillis()
            if (!prefs.monitorEnabled) {
                prefs.monitorHeartbeatAt = 0L
                stopSelf()
                return
            }
            if (PairingUi.pairingActive) {
                // Appairage en cours : le téléphone est sur le réseau de la machine, ne pas l'interroger.
                delay(2_000L)
                continue
            }
            val now = System.currentTimeMillis()
            val interval = MonitorSchedule.intervalMs(
                online = lastStatus?.online ?: true,
                state = lastStatus?.state,
                consecutiveFailures = prefs.offlineFailures,
                cycleAlerted = prefs.offlineAlerted,
            )
            // Premier relevé du service, ou délai écoulé depuis le dernier relevé (application comprise).
            var wait = if (lastStatus == null) 0L else MonitorSchedule.waitMs(prefs.lastPollAt, now, interval)
            // Réseau revenu depuis le dernier relevé : relevé immédiat sans attendre la cadence lente.
            if (networkEventAt > prefs.lastPollAt) wait = 0L
            if (wait > 0) {
                val woken = withTimeoutOrNull(wait) { wake.receive() } != null
                if (!woken) continue
                if (networkEventAt <= prefs.lastPollAt) continue
                if (PairingUi.pairingActive) continue
            }
            pollOnce(prefs, history)
        }
    }

    private suspend fun pollOnce(prefs: Prefs, history: HistoryStore) = pollLock.withLock {
        pollOnceLocked(prefs, history)
    }

    private suspend fun pollOnceLocked(prefs: Prefs, history: HistoryStore) {
        val started = System.currentTimeMillis()
        val previousPollAt = prefs.lastPollAt
        prefs.lastPollAt = started
        val result = runCatching { MachineClient(prefs.ip, prefs.port, prefs.key).read() }
        val now = System.currentTimeMillis()
        result.onSuccess { r ->
            val st = Protocol.normalizeStatus(r.fields, prefs.remtimeUnit).copy(
                online = true,
                latencyMs = r.latencyMs,
                rawJson = r.rawJson,
                encoding = r.encoding,
                polledAt = now,
            )
            lastStatus = st
            // Ouvre ou ferme le cycle dans l'historique, même si l'application est fermée.
            history.update(st, now)
            val alert = CycleAlert.detect(
                previousState = prefs.monitorLastState,
                newState = st.state,
                program = st.programLabel,
                errorCode = st.errorCode,
                errorLabel = st.errorLabel,
            )
            prefs.monitorLastState = st.state
            resetOffline(prefs)
            notifyOngoing(st)
            if (alert != null) {
                if (alert.kind == "finished") {
                    // Mémorise le cycle terminé pour l'action « Relancer le même cycle ».
                    prefs.lastFinishedFields = runCatching { JSONObject(st.rawFields).toString() }.getOrNull()
                }
                notifyAlert(alert)
            }
            if (prefs.pendingStartAt > 0L && st.state in Protocol.ACTIVE_STATES) prefs.pendingStartAt = 0L
            val anomaly = anomalyDetector.onStatus(st, now, prefs.pendingStartAt)
            if (anomaly != null) {
                if (anomaly.kind == AnomalyDetector.KIND_START) prefs.pendingStartAt = 0L
                notifyAlert(anomaly)
            }
            trackFinished(prefs, st, now)
            trackMaintenance(prefs, st)
        }.onFailure { e ->
            val previousState = lastStatus?.state
            val cycleActive = previousState != null && previousState in Protocol.ACTIVE_STATES
            val st = (lastStatus ?: MachineStatus()).copy(
                online = false,
                commError = e.message ?: "Erreur réseau",
                polledAt = now,
            )
            lastStatus = st
            val failures = prefs.offlineFailures + 1
            prefs.offlineFailures = failures
            notifyOngoing(st, failures)
            if (cycleActive) {
                // Coupure pendant un cycle : alerte après N minutes sans réponse, avec la durée réelle.
                if (prefs.offlineSince == 0L) prefs.offlineSince = if (previousPollAt > 0L) previousPollAt else started
                if (CycleOffline.shouldAlert(prefs.offlineSince, now, prefs.offlineAlerted)) {
                    prefs.offlineAlerted = true
                    notifyAlert(
                        CycleAlert.Alert(
                            "offline",
                            CycleOffline.title(),
                            CycleOffline.message(st.programLabel, now - prefs.offlineSince),
                        )
                    )
                }
            } else if (OfflineAlert.shouldAlert(failures, prefs.offlineAlerted)) {
                prefs.offlineAlerted = true
                notifyAlert(CycleAlert.Alert("offline", OfflineAlert.title(), OfflineAlert.message(failures)))
            }
        }
    }

    // ---------------------------------------------------- actions directes

    /** Pause ou Arrêter demandé depuis la notification permanente. */
    private suspend fun handleCommand(action: String) {
        val prefs = Prefs(applicationContext)
        val history = HistoryStore(applicationContext)
        if (lastStatus == null) pollOnce(prefs, history)
        val st = lastStatus
        if (st == null || !st.online) {
            notifyActionError("Machine injoignable : commande non envoyée.")
            return
        }
        if (st.remoteControlActive != true) {
            notifyActionError("Télécommande inactive sur la machine. Activez-la sur le bandeau de la machine.")
            return
        }
        val payload = try {
            Protocol.buildCommand(action, st.rawFields)
        } catch (e: Exception) {
            notifyActionError(e.message ?: "Commande impossible.")
            return
        }
        sendPayload(prefs, history, payload)
    }

    /** « Relancer le même cycle » demandé depuis la notification de fin de cycle. */
    private suspend fun handleReplay() {
        val prefs = Prefs(applicationContext)
        val history = HistoryStore(applicationContext)
        val payload = QuickActions.replayPayload(prefs.lastFinishedFields)
        if (payload == null) {
            notifyActionError("Cycle précédent introuvable : relancez-le depuis l'application.")
            return
        }
        val st = lastStatus
        if (st != null && st.online) {
            if (st.remoteControlActive == false) {
                notifyActionError("Télécommande inactive sur la machine. Activez-la sur le bandeau de la machine.")
                return
            }
            if (st.state in Protocol.ACTIVE_STATES) {
                notifyActionError("Un cycle est déjà en cours sur la machine.")
                return
            }
        }
        // Relance = lancement en attente : la surveillance vérifie que le cycle démarre bien.
        prefs.pendingStartAt = System.currentTimeMillis()
        if (!sendPayload(prefs, history, payload)) prefs.pendingStartAt = 0L
    }

    /** Premier favori demandé depuis le widget. Vérifie la machine avant d'envoyer le programme. */
    private suspend fun handleLaunchFavorite() {
        val prefs = Prefs(applicationContext)
        val history = HistoryStore(applicationContext)
        val fav = Favorites.load(prefs.favoritesJson).firstOrNull()
        val program = fav?.let { Programs.byKey(it.programKey) }
        if (fav == null || program == null) {
            notifyActionError("Aucun favori à lancer. Ajoutez-en dans l'onglet Programmes.")
            return
        }
        val payload = try {
            Protocol.buildProgramStart(program, fav.temperatureC, fav.spinRpm, null, null)
        } catch (e: Exception) {
            notifyActionError(e.message ?: "Réglages du favori non lançables.")
            return
        }
        if (lastStatus == null) pollOnce(prefs, history)
        val st = lastStatus
        if (st != null && st.online) {
            if (st.remoteControlActive == false) {
                notifyActionError("Télécommande inactive sur la machine. Activez-la sur le bandeau de la machine.")
                return
            }
            if (st.state in Protocol.ACTIVE_STATES) {
                notifyActionError("Un cycle est déjà en cours sur la machine.")
                return
            }
        }
        prefs.lastLaunch = JSONObject().apply {
            put("program", program.key)
            if (fav.temperatureC != null) put("temp", fav.temperatureC)
            if (fav.spinRpm != null) put("spin", fav.spinRpm)
        }.toString()
        prefs.pendingStartAt = System.currentTimeMillis()
        if (!sendPayload(prefs, history, payload)) prefs.pendingStartAt = 0L
    }

    private suspend fun sendPayload(prefs: Prefs, history: HistoryStore, payload: String): Boolean {
        val res = withContext(Dispatchers.IO) {
            runCatching { MachineClient(prefs.ip, prefs.port, prefs.key).write(payload) }
        }
        if (res.isFailure) {
            notifyActionError(res.exceptionOrNull()?.message ?: "Commande refusée par la machine.")
            return false
        }
        cancelActionError()
        delay(900L)
        // Relevé immédiat pour mettre à jour la notification permanente.
        pollOnce(prefs, history)
        return true
    }

    private fun notifyActionError(message: String) {
        val pi = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_cycle)
            .setContentTitle("Commande non envoyée")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ACTION_ERROR, notif)
        } catch (_: SecurityException) {
        }
    }

    private fun cancelActionError() {
        try {
            NotificationManagerCompat.from(this).cancel(NOTIF_ACTION_ERROR)
        } catch (_: SecurityException) {
        }
    }

    /** Suit l'état « Terminé » pour le rappel « linge oublié » (une fois, 20 min après la fin). */
    private fun trackFinished(prefs: Prefs, st: MachineStatus, now: Long) {
        if (st.state == "finished") {
            if (prefs.finishedSince == 0L) prefs.finishedSince = now
            if (ForgottenLaundry.shouldRemind(st.state, prefs.finishedSince, now, prefs.forgottenReminded)) {
                prefs.forgottenReminded = true
                notifyAlert(ForgottenLaundry.alert(st.programLabel))
            }
        } else {
            if (prefs.finishedSince != 0L) prefs.finishedSince = 0L
            if (prefs.forgottenReminded) prefs.forgottenReminded = false
        }
    }

    /**
     * Rappel d'entretien dès que le compteur de cycles atteint 30 (une fois par période).
     * Déclenché aussi après un cycle oublié (machine restée sur « Terminé » puis libérée).
     */
    private fun trackMaintenance(prefs: Prefs, st: MachineStatus) {
        if (st.state in Protocol.ACTIVE_STATES) return
        val cycles = prefs.cyclesSinceMaintenance
        if (Maintenance.shouldRemind(cycles, prefs.maintenanceReminded)) {
            prefs.maintenanceReminded = true
            notifyAlert(Maintenance.alert(cycles))
        }
    }

    /** Action « C'est fait » du rappel d'entretien : remet le compteur à zéro. */
    private fun markMaintenanceDone() {
        Maintenance.markDone(Prefs(applicationContext))
        try {
            NotificationManagerCompat.from(this).cancel(NOTIF_MAINTENANCE)
        } catch (_: SecurityException) {
        }
    }

    /** La machine répond de nouveau : remet le compteur à zéro et retire l'alerte injoignable. */
    private fun resetOffline(prefs: Prefs) {
        if (prefs.offlineFailures != 0) prefs.offlineFailures = 0
        if (prefs.offlineSince != 0L) prefs.offlineSince = 0L
        if (prefs.offlineAlerted) {
            prefs.offlineAlerted = false
            try {
                NotificationManagerCompat.from(this).cancel(NOTIF_OFFLINE)
            } catch (_: SecurityException) {
            }
        }
    }

    // -------------------------------------------------------- notifications

    private fun ongoingText(st: MachineStatus, failures: Int = 0, retryIn: String = "30 s"): Pair<String, String> =
        OngoingStatus.text(st, failures, retryIn)

    private fun notifyOngoing(st: MachineStatus, failures: Int = 0) {
        val prefs = Prefs(applicationContext)
        val retry = MonitorSchedule.label(
            MonitorSchedule.intervalMs(st.online, st.state, failures, prefs.offlineAlerted)
        )
        val (title, text) = ongoingText(st, failures, retry)
        val commands = QuickActions.ongoingCommands(st.online, st.state)
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ONGOING, buildOngoing(title, text, commands))
        } catch (_: SecurityException) {
        }
        // Le widget de l'écran d'accueil affiche le même relevé que la notification permanente.
        CandyWidget.update(this, st, failures)
    }

    private fun buildOngoing(title: String, text: String, commands: List<String> = emptyList()): Notification {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_stat_cycle)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        for (cmd in commands) {
            if (cmd == QuickActions.PAUSE) {
                builder.addAction(R.drawable.ic_stat_cycle, "Pause", actionPendingIntent(ACTION_PAUSE, REQ_PAUSE))
            } else {
                builder.addAction(R.drawable.ic_stat_cycle, "Arrêter", actionPendingIntent(ACTION_STOP, REQ_STOP))
            }
        }
        return builder.build()
    }

    /** Intent de service pour une action de notification (Pause, Arrêter, Relancer). */
    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, CycleMonitorService::class.java).setAction(action)
        return PendingIntent.getService(this, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notifyAlert(alert: CycleAlert.Alert) {
        val pi = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val quiet = isQuietNow()
        val builder = NotificationCompat.Builder(this, if (quiet) CHANNEL_ALERT_SILENT else CHANNEL_ALERT)
            .setSmallIcon(R.drawable.ic_stat_cycle)
            .setContentTitle(alert.title)
            .setContentText(alert.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
        if (quiet) {
            builder.setSilent(true)
        } else {
            builder.setDefaults(NotificationCompat.DEFAULT_ALL)
        }
        if (QuickActions.replayOffered(alert.kind)) {
            builder.addAction(
                R.drawable.ic_stat_cycle,
                "Relancer le même cycle",
                actionPendingIntent(ACTION_REPLAY, REQ_REPLAY),
            )
        }
        if (alert.kind == Maintenance.KIND_REMINDER) {
            builder.addAction(
                R.drawable.ic_stat_cycle,
                "C'est fait",
                actionPendingIntent(ACTION_MAINTENANCE_DONE, REQ_MAINTENANCE),
            )
        }
        val notif = builder.build()
        val id = when {
            alert.kind == "offline" -> NOTIF_OFFLINE
            AnomalyDetector.isAnomaly(alert.kind) -> NOTIF_ANOMALY
            alert.kind == ForgottenLaundry.KIND -> NOTIF_FORGOTTEN
            alert.kind == Maintenance.KIND_REMINDER -> NOTIF_MAINTENANCE
            else -> NOTIF_ALERT
        }
        try {
            NotificationManagerCompat.from(this).notify(id, notif)
        } catch (_: SecurityException) {
        }
    }

    private fun ensureChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        val ongoing = NotificationChannel(
            CHANNEL_ONGOING,
            "Surveillance du cycle",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Affiche l'état du cycle pendant que l'application surveille la machine."
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        val alert = NotificationChannel(
            CHANNEL_ALERT,
            "Alertes machine",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Prévient quand le cycle est terminé, en erreur, ou quand la machine ne répond plus."
            enableVibration(true)
        }
        val alertSilent = NotificationChannel(
            CHANNEL_ALERT_SILENT,
            "Alertes machine silencieuses (nuit)",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Alertes visibles sans son pendant la plage silencieuse ou le mode Ne pas déranger."
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(ongoing)
        nm.createNotificationChannel(alert)
        nm.createNotificationChannel(alertSilent)
    }

    /** Vrai si les alertes doivent être silencieuses (plage silencieuse ou Ne pas déranger). */
    private fun isQuietNow(): Boolean {
        val prefs = Prefs(applicationContext)
        val nm = getSystemService(NotificationManager::class.java)
        val filter = try {
            nm.currentInterruptionFilter
        } catch (_: Exception) {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        val dnd = filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        return QuietHours.shouldSilence(
            nowMinutes = QuietHours.minutesOfDay(System.currentTimeMillis()),
            enabled = prefs.quietEnabled,
            startMinutes = prefs.quietStartMinutes,
            endMinutes = prefs.quietEndMinutes,
            dndActive = dnd,
        )
    }

    companion object {
        private const val CHANNEL_ONGOING = "surveillance"
        private const val CHANNEL_ALERT = "fin_cycle"
        private const val CHANNEL_ALERT_SILENT = "fin_cycle_silencieux"
        private const val NOTIF_ONGOING = 1001
        private const val NOTIF_ALERT = 1002
        private const val NOTIF_OFFLINE = 1003
        private const val NOTIF_ACTION_ERROR = 1004
        private const val NOTIF_ANOMALY = 1005
        private const val NOTIF_FORGOTTEN = 1006
        private const val NOTIF_MAINTENANCE = 1007
        const val ACTION_PAUSE = "com.candybianca.app.action.PAUSE"
        const val ACTION_STOP = "com.candybianca.app.action.STOP"
        const val ACTION_REPLAY = "com.candybianca.app.action.REPLAY"
        const val ACTION_LAUNCH_FAVORITE = "com.candybianca.app.action.LAUNCH_FAVORITE"
        const val ACTION_MAINTENANCE_DONE = "com.candybianca.app.action.MAINTENANCE_DONE"
        const val ACTION_RESTART = "com.candybianca.app.action.RESTART"
        private const val REQ_PAUSE = 10
        private const val REQ_STOP = 11
        private const val REQ_REPLAY = 12
        private const val REQ_MAINTENANCE = 13

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CycleMonitorService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CycleMonitorService::class.java))
        }
    }
}
