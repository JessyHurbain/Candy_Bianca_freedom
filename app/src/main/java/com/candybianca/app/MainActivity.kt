package com.candybianca.app

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var history: HistoryStore

    private var status: MachineStatus? = null
    private var cycleTotalSeconds: Int? = null
    private var currentTab = 0
    private lateinit var pairingUi: PairingUi

    // Verrou de l'application : déverrouillé pour la session en cours, reverrouillé au départ.
    private var locked = false
    private var unlocking = false
    private var lockPending = false
    private var pendingScanQr = false
    private val unlockLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            unlocking = false
            if (result.resultCode == Activity.RESULT_OK) {
                locked = false
                resumeAfterUnlock()
            } else {
                finish()
            }
        }

    // Sauvegarde / restauration : sélecteurs de fichiers Android et option « inclure la clé ».
    private var backupIncludeKey = false
    private val backupSaveLauncher: ActivityResultLauncher<String> =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) writeBackup(uri)
        }
    private val backupOpenLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) readBackup(uri)
        }
    private var qrPhotoFile: java.io.File? = null
    private val qrScanLauncher: ActivityResultLauncher<Uri> =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok) {
                scanQrPhoto()
            } else {
                cleanupQrPhoto()
                Toast.makeText(this, "Aucune photo prise. Vous pouvez choisir une image à la place.", Toast.LENGTH_LONG).show()
            }
        }
    private val qrImageLauncher: ActivityResultLauncher<Array<String>> =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) startQrImageImport(uri)
        }
    private val qrLiveScanLauncher: ActivityResultLauncher<Intent> =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            if (res.resultCode == RESULT_OK) {
                res.data?.getStringExtra(QrScanActivity.EXTRA_QR_TEXT)?.let { handleScannedQrText(it) }
            }
        }

    private var selectedProgram: Program = Programs.ALL.first()
    private var selTemp: Int? = null
    private var selSpin: Int? = null
    private var selSoil: Int? = null
    private var selDelay: Int = 0

    // Vues
    private lateinit var dotStatus: View
    private lateinit var tvSubtitle: TextView
    private lateinit var tvRemotePill: TextView
    private lateinit var scrollHome: ScrollView
    private lateinit var scrollPrograms: ScrollView
    private lateinit var scrollHistory: ScrollView
    private lateinit var tvGreeting: TextView
    private lateinit var tvGreetingSub: TextView
    private lateinit var tvErrorBanner: TextView
    private lateinit var ringView: RingView
    private lateinit var chipsRow: LinearLayout
    private lateinit var phaseRow: LinearLayout
    private lateinit var tvInfoLine: TextView
    private lateinit var btnStart: TextView
    private lateinit var btnPause: TextView
    private lateinit var btnStop: TextView
    private lateinit var tvCommandFeedback: TextView
    private lateinit var quickContainer: LinearLayout
    private lateinit var favoritesRow: LinearLayout
    private lateinit var tvLanIp: TextView
    private lateinit var tvLanPing: TextView
    private lateinit var tvLastCycle: TextView
    private lateinit var etSearch: EditText
    private lateinit var favGrid: LinearLayout
    private lateinit var programsList: LinearLayout
    private lateinit var tvAdjustProgram: TextView
    private lateinit var tvTempLabel: TextView
    private lateinit var tempChips: LinearLayout
    private lateinit var tvSpinLabel: TextView
    private lateinit var spinChips: LinearLayout
    private lateinit var soilChips: LinearLayout
    private lateinit var btnDelayMinus: TextView
    private lateinit var tvDelayValue: TextView
    private lateinit var btnDelayPlus: TextView
    private lateinit var btnLaunchProgram: TextView
    private lateinit var tvLaunchFeedback: TextView
    private lateinit var tvStatsTitle: TextView
    private lateinit var tvStatCycles: TextView
    private lateinit var tvStatTime: TextView
    private lateinit var tvStatDone: TextView
    private lateinit var statsExtra: LinearLayout
    private lateinit var historyList: LinearLayout
    private lateinit var tvHistoryEmpty: TextView
    private lateinit var tvDiagLine1: TextView
    private lateinit var tvDiagLine2: TextView

    // Couleurs lues une seule fois (au lieu d'une recherche de ressource à chaque usage).
    private val cBg by lazy { getColor(R.color.bg) }
    private val cSurface2 by lazy { getColor(R.color.surface_2) }
    private val cBorder by lazy { getColor(R.color.border) }
    private val cText by lazy { getColor(R.color.text) }
    private val cMuted by lazy { getColor(R.color.text_muted) }
    private val cDim by lazy { getColor(R.color.text_dim) }
    private val cAccent by lazy { getColor(R.color.accent) }
    private val cAccent2 by lazy { getColor(R.color.accent_2) }
    private val cGreen by lazy { getColor(R.color.green) }
    private val cAmber by lazy { getColor(R.color.amber) }
    private val cRed by lazy { getColor(R.color.red) }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = Prefs(this)
        history = HistoryStore(this)
        pairingUi = PairingUi(this, prefs) {
            lifecycleScope.launch {
                refreshNow()
                renderHistory()
            }
        }
        bindViews()
        wireEvents()
        selectProgram(Programs.ALL.first())
        switchTab(0)
        renderHeader()
        renderPrograms()
        renderHistory()
        if (intent.getBooleanExtra("open_settings", false) || prefs.ip.isEmpty()) showSettingsDialog()
        prefs.lastPollAt = System.currentTimeMillis()
        updateMonitor()
        startPolling()
        locked = prefs.appLockEnabled
        if (locked) showUnlock() else maybeShowBatteryHint()
        handleShortcutIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("start_monitor", false)) updateMonitor()
        if (intent.getBooleanExtra("open_settings", false)) showSettingsDialog()
        handleShortcutIntent(intent)
    }

    /** Raccourcis de l'icône (appui long) : ouvre directement un onglet ou le scan QR. */
    private fun handleShortcutIntent(intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            ACTION_OPEN_PROGRAMS -> {
                intent.action = null
                switchTab(1)
            }
            ACTION_OPEN_HISTORY -> {
                intent.action = null
                switchTab(2)
            }
            ACTION_SCAN_QR -> {
                intent.action = null
                if (locked) {
                    pendingScanQr = true
                } else {
                    pendingScanQr = false
                    startQrLiveScan()
                }
            }
        }
    }

    /** Après déverrouillage, poursuit l'action du raccourci « Scanner un QR ». */
    private fun resumeAfterUnlock() {
        if (pendingScanQr) {
            pendingScanQr = false
            startQrLiveScan()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !unlocking && prefs.appLockEnabled) {
            lockPending = true
            locked = true
        }
    }

    override fun onResume() {
        super.onResume()
        if (unlocking) return
        if (lockPending) {
            lockPending = false
            if (prefs.appLockEnabled && locked) showUnlock()
        }
        pairingUi.onResume()
        refreshSetupGuide()
    }

    // ------------------------------------------------------------- verrou

    private fun deviceIsSecure(): Boolean {
        val km = getSystemService(KeyguardManager::class.java)
        return km != null && km.isDeviceSecure
    }

    /** Demande le déverrouillage : écran de verrouillage du téléphone, sinon code de l'application. */
    private fun showUnlock() {
        if (!locked || unlocking) return
        val km = getSystemService(KeyguardManager::class.java)
        val intent = if (km != null && km.isDeviceSecure) {
            km.createConfirmDeviceCredentialIntent(
                "Candy Bianca est verrouillée",
                "Déverrouillez pour piloter la machine",
            )
        } else null
        if (intent != null) {
            unlocking = true
            unlockLauncher.launch(intent)
            return
        }
        if (prefs.appLockPinHash != null) {
            showPinUnlockDialog()
        } else {
            // Ni verrou d'écran ni code d'application : impossible de verrouiller.
            prefs.appLockEnabled = false
            locked = false
            resumeAfterUnlock()
        }
    }

    private fun showPinUnlockDialog() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Code (4 à 6 chiffres)"
            contentDescription = "Code de l'application"
            textSize = 16f
            minHeight = dp(48)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Candy Bianca est verrouillée")
            .setMessage("Saisissez votre code pour ouvrir l'application.")
            .setView(input)
            .setPositiveButton("Déverrouiller", null)
            .setNegativeButton("Quitter") { _, _ -> finish() }
            .setCancelable(false)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (AppLock.verifyPin(input.text.toString(), prefs.appLockPinHash)) {
                    locked = false
                    resumeAfterUnlock()
                    dialog.dismiss()
                } else {
                    input.setText("")
                    Toast.makeText(this, "Code incorrect.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    /** Définit ou change le code de l'application (4 à 6 chiffres, stocké haché). */
    private fun showPinSetupDialog(onDone: () -> Unit = {}) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val input1 = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Code (4 à 6 chiffres)"
            contentDescription = "Nouveau code"
            textSize = 16f
            minHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val input2 = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Confirmer le code"
            contentDescription = "Confirmation du code"
            textSize = 16f
            minHeight = dp(48)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        container.addView(input1)
        container.addView(input2)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Code de l'application")
            .setMessage("Choisissez un code de 4 à 6 chiffres. Il servira à ouvrir l'application.")
            .setView(container)
            .setPositiveButton("Enregistrer", null)
            .setNegativeButton("Annuler", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val p1 = input1.text.toString()
                val p2 = input2.text.toString()
                when {
                    !AppLock.isValidPin(p1) ->
                        Toast.makeText(this, "Le code doit contenir 4 à 6 chiffres.", Toast.LENGTH_LONG).show()
                    p1 != p2 -> {
                        input2.setText("")
                        Toast.makeText(this, "Les deux codes ne sont pas identiques.", Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        prefs.appLockPinHash = AppLock.encodePin(p1)
                        dialog.dismiss()
                        Toast.makeText(this, "Code enregistré.", Toast.LENGTH_SHORT).show()
                        onDone()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun bindViews() {
        dotStatus = findViewById(R.id.dotStatus)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvRemotePill = findViewById(R.id.tvRemotePill)
        scrollHome = findViewById(R.id.scrollHome)
        scrollPrograms = findViewById(R.id.scrollPrograms)
        scrollHistory = findViewById(R.id.scrollHistory)
        tvGreeting = findViewById(R.id.tvGreeting)
        tvGreetingSub = findViewById(R.id.tvGreetingSub)
        tvErrorBanner = findViewById(R.id.tvErrorBanner)
        ringView = findViewById(R.id.ringView)
        chipsRow = findViewById(R.id.chipsRow)
        phaseRow = findViewById(R.id.phaseRow)
        tvInfoLine = findViewById(R.id.tvInfoLine)
        btnStart = findViewById(R.id.btnStart)
        btnPause = findViewById(R.id.btnPause)
        btnStop = findViewById(R.id.btnStop)
        tvCommandFeedback = findViewById(R.id.tvCommandFeedback)
        quickContainer = findViewById(R.id.quickContainer)
        favoritesRow = findViewById(R.id.favoritesRow)
        tvLanIp = findViewById(R.id.tvLanIp)
        tvLanPing = findViewById(R.id.tvLanPing)
        tvLastCycle = findViewById(R.id.tvLastCycle)
        etSearch = findViewById(R.id.etSearch)
        favGrid = findViewById(R.id.favGrid)
        programsList = findViewById(R.id.programsList)
        tvAdjustProgram = findViewById(R.id.tvAdjustProgram)
        tvTempLabel = findViewById(R.id.tvTempLabel)
        tempChips = findViewById(R.id.tempChips)
        tvSpinLabel = findViewById(R.id.tvSpinLabel)
        spinChips = findViewById(R.id.spinChips)
        soilChips = findViewById(R.id.soilChips)
        btnDelayMinus = findViewById(R.id.btnDelayMinus)
        tvDelayValue = findViewById(R.id.tvDelayValue)
        btnDelayPlus = findViewById(R.id.btnDelayPlus)
        btnLaunchProgram = findViewById(R.id.btnLaunchProgram)
        tvLaunchFeedback = findViewById(R.id.tvLaunchFeedback)
        tvStatsTitle = findViewById(R.id.tvStatsTitle)
        tvStatCycles = findViewById(R.id.tvStatCycles)
        tvStatTime = findViewById(R.id.tvStatTime)
        tvStatDone = findViewById(R.id.tvStatDone)
        statsExtra = findViewById(R.id.statsExtra)
        historyList = findViewById(R.id.historyList)
        tvHistoryEmpty = findViewById(R.id.tvHistoryEmpty)
        tvDiagLine1 = findViewById(R.id.tvDiagLine1)
        tvDiagLine2 = findViewById(R.id.tvDiagLine2)
    }

    private fun wireEvents() {
        findViewById<View>(R.id.btnSettings).setOnClickListener { showSettingsDialog() }
        findViewById<View>(R.id.btnGoPrograms).setOnClickListener { switchTab(1) }
        findViewById<View>(R.id.navHome).setOnClickListener { switchTab(0) }
        findViewById<View>(R.id.navPrograms).setOnClickListener { switchTab(1) }
        findViewById<View>(R.id.navHistory).setOnClickListener { switchTab(2) }
        findViewById<View>(R.id.btnRawJson).setOnClickListener { showRawDialog() }
        findViewById<View>(R.id.btnExport).setOnClickListener { showExportDialog() }
        findViewById<View>(R.id.btnClearHistory).setOnClickListener { confirmClearHistory() }
        findViewById<View>(R.id.btnManageFavorites).setOnClickListener { showFavoritesManager() }

        btnStart.setOnClickListener { if (btnStart.isEnabled) sendCommand("start") }
        btnPause.setOnClickListener { if (btnPause.isEnabled) sendCommand("pause") }
        btnStop.setOnClickListener { if (btnStop.isEnabled) sendCommand("stop") }
        findViewById<TextView>(R.id.tvErrorBanner).setOnClickListener {
            val code = status?.errorCode
            if (code != null) showErrorHelpDialog(code) else showErrorGuideDialog()
        }
        btnLaunchProgram.setOnClickListener { launchSelectedProgram() }

        btnDelayMinus.setOnClickListener {
            selDelay = (selDelay - 30).coerceAtLeast(0)
            renderPrograms()
        }
        btnDelayPlus.setOnClickListener {
            selDelay = (selDelay + 30).coerceAtMost(1410)
            renderPrograms()
        }
        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { renderPrograms() }
        })
    }

    // -------------------------------------------------------------- réseau

    private fun startPolling() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    refreshNow()
                    delay(4000L)
                }
            }
        }
    }

    private suspend fun refreshNow() {
        if (::pairingUi.isInitialized && pairingUi.isRunning) return
        val client = MachineClient(prefs.ip, prefs.port, prefs.key)
        prefs.lastPollAt = System.currentTimeMillis()
        val result = withContext(Dispatchers.IO) { runCatching { client.read() } }
        val now = System.currentTimeMillis()
        result.onSuccess { r ->
            val st = Protocol.normalizeStatus(r.fields, prefs.remtimeUnit).copy(
                online = true,
                latencyMs = r.latencyMs,
                rawJson = r.rawJson,
                encoding = r.encoding,
                polledAt = now,
            )
            status = applyProgress(st)
            prefs.lastRawJson = r.rawJson
            history.update(status!!, now)
            // Ne pas écrire monitorLastState ici : il appartient au service de surveillance,
            // sinon l'activité peut masquer une fin de cycle avant la détection de l'alerte.
            // Garde le widget à jour quand l'application est ouverte.
            CandyWidget.update(this, status!!, prefs.offlineFailures)
        }.onFailure { e ->
            status = (status ?: MachineStatus()).copy(
                online = false,
                commError = e.message ?: "Erreur réseau",
                polledAt = now,
            )
            cycleTotalSeconds = null
        }
        renderAll()
    }

    private fun applyProgress(st: MachineStatus): MachineStatus {
        if (st.state in Protocol.ACTIVE_STATES) {
            if (cycleTotalSeconds == null && st.remainingSeconds != null && st.remainingSeconds!! > 0) {
                cycleTotalSeconds = st.remainingSeconds
            }
            val total = cycleTotalSeconds
            if (total != null && total > 0 && st.remainingSeconds != null) {
                val ratio = 1f - (st.remainingSeconds!!.toFloat() / total.toFloat())
                return st.copy(progressPercent = (ratio * 100f).coerceIn(0f, 100f))
            }
            return st.copy(progressPercent = st.progressPercent ?: 0f)
        }
        cycleTotalSeconds = null
        if (st.state == "finished") return st.copy(progressPercent = 100f)
        return st.copy(progressPercent = null)
    }

    private fun sendCommand(action: String) {
        val s = status
        if (s == null || !s.online) {
            setFeedback("Machine hors ligne : commande refusée.", ok = false)
            return
        }
        if (s.remoteControlActive != true) {
            setFeedback("Télécommande inactive sur la machine. Activez-la sur le bandeau de la machine.", ok = false)
            return
        }
        val payload = try {
            Protocol.buildCommand(action, s.rawFields)
        } catch (e: Exception) {
            setFeedback(e.message ?: "Commande impossible.", ok = false)
            return
        }
        setFeedback("Envoi de la commande…", ok = true)
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { MachineClient(prefs.ip, prefs.port, prefs.key).write(payload) }
            }
            res.onSuccess {
                val msg = when (action) {
                    "start" -> Protocol.COMMAND_MESSAGES_START
                    "pause" -> Protocol.COMMAND_MESSAGES_PAUSE
                    else -> Protocol.COMMAND_MESSAGES_STOP
                }
                setFeedback("✓ $msg", ok = true)
                if (action == "start") prefs.pendingStartAt = System.currentTimeMillis()
            }.onFailure { e ->
                setFeedback("✕ ${e.message ?: "Commande refusée."}", ok = false)
            }
            delay(900L)
            refreshNow()
        }
    }

    private fun launchSelectedProgram() {
        launchProgram(selectedProgram, selTemp, selSpin, selSoil, if (selDelay > 0) selDelay else null)
    }

    private fun launchProgram(program: Program, temp: Int?, spin: Int?, soil: Int?, delayMin: Int?) {
        val s = status
        if (s == null || !s.online) {
            setFeedback("Machine hors ligne : commande refusée.", ok = false)
            return
        }
        if (s.remoteControlActive != true) {
            setFeedback("Télécommande inactive sur la machine. Activez-la sur le bandeau de la machine.", ok = false)
            return
        }
        val payload = try {
            Protocol.buildProgramStart(program, temp, spin, soil, delayMin)
        } catch (e: Exception) {
            setFeedback("✕ ${e.message ?: "Réglages invalides."}", ok = false)
            return
        }
        setFeedback("Envoi de la commande…", ok = true)
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { MachineClient(prefs.ip, prefs.port, prefs.key).write(payload) }
            }
            res.onSuccess {
                val details = ArrayList<String>()
                if (temp != null) details.add("$temp °C")
                if (spin != null) details.add(if (spin == 0) "sans essorage" else "$spin tr/min")
                if (soil != null) details.add("salissure $soil")
                if (delayMin != null && delayMin > 0) details.add("départ différé ${formatDelay(delayMin)}")
                val suffix = if (details.isEmpty()) "" else " (${details.joinToString(", ")})"
                setFeedback("✓ Lavage « ${program.name} » lancé$suffix.", ok = true)
                prefs.lastLaunch = JSONObject().apply {
                    put("program", program.key)
                    if (temp != null) put("temp", temp)
                    if (spin != null) put("spin", spin)
                    if (soil != null) put("soil", soil)
                    if (delayMin != null) put("delay", delayMin)
                }.toString()
                prefs.pendingStartAt = System.currentTimeMillis()
            }.onFailure { e ->
                setFeedback("✕ ${e.message ?: "Commande refusée."}", ok = false)
            }
            delay(900L)
            refreshNow()
        }
    }

    private fun setFeedback(message: String, ok: Boolean) {
        // Réapplique d'abord l'état des boutons, puis écrit le message une seule fois.
        if (::tvCommandFeedback.isInitialized) renderHome()
        val color = if (ok) cGreen else cRed
        if (::tvCommandFeedback.isInitialized) {
            tvCommandFeedback.visibility = View.VISIBLE
            tvCommandFeedback.text = message
            tvCommandFeedback.setTextColor(color)
        }
        if (::tvLaunchFeedback.isInitialized) {
            tvLaunchFeedback.visibility = View.VISIBLE
            tvLaunchFeedback.text = message
            tvLaunchFeedback.setTextColor(color)
        }
    }

    // -------------------------------------------------------------- rendu

    private fun renderAll() {
        renderHeader()
        renderHome()
        // L'historique n'est redessiné que s'il est visible (ou à l'ouverture de son onglet).
        if (currentTab == 2) renderHistory()
    }

    private fun renderHeader() {
        val s = status
        val online = s?.online == true
        tvSubtitle.text = when {
            s == null -> "Connexion…"
            online -> "En ligne · ${prefs.ip}"
            prefs.ip.isEmpty() -> "Adresse IP non réglée"
            else -> "Hors ligne · ${prefs.ip}"
        }
        dotStatus.backgroundTintList = ColorStateList.valueOf(if (online) cGreen else cDim)

        when {
            online && s?.remoteControlActive == true -> stylePill(tvRemotePill, "Contrôle à distance : Actif", R.drawable.bg_pill_accent, cAccent)
            online && s?.remoteControlActive == false -> stylePill(tvRemotePill, "Contrôle à distance : Inactif", R.drawable.bg_pill_amber, cAmber)
            else -> stylePill(tvRemotePill, "Contrôle à distance : —", R.drawable.bg_pill_gray, cMuted)
        }
    }

    private fun stylePill(tv: TextView, text: String, bg: Int, color: Int) {
        tv.text = text
        tv.setBackgroundResource(bg)
        tv.setTextColor(color)
    }

    private fun renderHome() {
        val s = status
        val online = s?.online == true

        // Bannière d'erreur machine
        if (s != null && online && s.errorCode != null) {
            tvErrorBanner.visibility = View.VISIBLE
            tvErrorBanner.text = "Erreur machine : ${s.errorCode}${if (s.errorLabel != null) " — ${s.errorLabel}" else ""}\nTouchez pour voir la cause probable et les gestes à faire."
        } else {
            tvErrorBanner.visibility = View.GONE
        }

        // Anneau + salutation
        val ringColor: Int
        val ringTitleColor = cText
        when {
            s == null || !online -> {
                tvGreeting.text = "Bonjour !"
                tvGreetingSub.text = "Machine injoignable"
                ringColor = cDim
                ringView.progress = null
                ringView.title = "—"
                ringView.line2 = "Hors ligne"
                ringView.line3 = "Vérifiez le Wi-Fi et l'adresse IP"
            }
            s.state == "running" || s.state == "paused" -> {
                val remaining = s.remainingSeconds
                val endText = if (remaining != null) "Fin estimée vers ${formatClock(s.polledAt + remaining * 1000L)}" else "Temps restant inconnu"
                if (s.state == "running") {
                    tvGreeting.text = "Lavage en cours"
                    tvGreetingSub.text = listOfNotNull(s.programLabel, s.phaseLabel).joinToString(" · ").ifEmpty { "Cycle en cours" }
                    ringColor = cAccent
                    ringView.line2 = s.phaseLabel?.takeIf { it != "Aucune" } ?: "Lavage en cours"
                } else {
                    tvGreeting.text = "Cycle en pause"
                    tvGreetingSub.text = s.programLabel ?: "Lavage en pause"
                    ringColor = cAmber
                    ringView.line2 = "Cycle en pause"
                }
                ringView.progress = (s.progressPercent ?: 0f) / 100f
                ringView.title = formatHmMin(remaining)
                ringView.line3 = endText
                ringView.titleColor = ringTitleColor
            }
            s.state == "delayed" || s.state == "delay_selection" -> {
                tvGreeting.text = "Départ différé"
                tvGreetingSub.text = s.programLabel ?: "Le cycle démarrera plus tard"
                ringColor = cAccent
                ringView.progress = (s.progressPercent ?: 0f) / 100f
                ringView.title = formatHmMin(s.remainingSeconds)
                ringView.line2 = "Départ différé"
                ringView.line3 = if (s.remainingSeconds != null) "Fin estimée vers ${formatClock(s.polledAt + s.remainingSeconds!! * 1000L)}" else "En attente du départ"
                ringView.titleColor = ringTitleColor
            }
            s.state == "finished" -> {
                tvGreeting.text = "Cycle terminé"
                tvGreetingSub.text = "Vous pouvez retirer le linge"
                ringColor = cGreen
                ringView.progress = 1f
                ringView.title = "TERMINÉ"
                ringView.line2 = "Cycle terminé"
                ringView.line3 = s.programLabel ?: ""
                ringView.titleColor = cText
            }
            s.state == "ready" || s.state == "off" -> {
                tvGreeting.text = "Bonjour !"
                tvGreetingSub.text = if (s.state == "ready") "Machine prête à laver" else "Machine allumée en veille"
                ringColor = cAccent
                ringView.progress = null
                ringView.title = if (s.state == "ready") "PRÊTE" else "ARRÊTÉE"
                ringView.line2 = if (s.state == "ready") "Aucun cycle en cours" else "Machine en veille"
                ringView.line3 = if (s.state == "ready") "Prête à recevoir votre linge" else "Allumez la machine pour la piloter"
                ringView.titleColor = if (s.state == "ready") cAccent else cMuted
            }
            s.state == "error" -> {
                tvGreeting.text = "Erreur machine"
                tvGreetingSub.text = s.errorLabel ?: "Consultez le code d'erreur"
                ringColor = cRed
                ringView.progress = null
                ringView.title = "ERREUR"
                ringView.line2 = s.errorCode ?: "Erreur"
                ringView.line3 = s.errorLabel ?: ""
                ringView.titleColor = cRed
            }
            else -> {
                tvGreeting.text = "Bonjour !"
                tvGreetingSub.text = s.stateLabel
                ringColor = cDim
                ringView.progress = null
                ringView.title = s.stateLabel.uppercase(Locale.FRENCH)
                ringView.line2 = ""
                ringView.line3 = ""
                ringView.titleColor = cText
            }
        }
        ringView.ringColor = ringColor
        ringView.invalidate()

        // Chips programme / température / essorage / salissure
        chipsRow.removeAllViews()
        if (online && s != null) {
            s.programLabel?.let { chipsRow.addView(makeChip(it, false, onClick = null)) }
            s.temperatureC?.let { chipsRow.addView(makeChip("$it °C", false, onClick = null)) }
            s.spinRpm?.let { chipsRow.addView(makeChip("$it tr/min", false, onClick = null)) }
            s.soilLevel?.let { chipsRow.addView(makeChip("Salissure $it", false, onClick = null)) }
        }

        // Étapes du cycle
        renderPhaseSteps(s, online)

        // Ligne d'info (relevé, ping, télécommande)
        if (online && s != null) {
            tvInfoLine.visibility = View.VISIBLE
            val parts = ArrayList<String>()
            parts.add("Dernier relevé : ${formatClock(s.polledAt)}")
            s.latencyMs?.let { parts.add("ping $it ms") }
            parts.add("Télécommande : ${if (s.remoteControlActive == true) "active" else "inactive"}")
            tvInfoLine.text = parts.joinToString(" · ")
            tvInfoLine.setTextColor(if (s.remoteControlActive == false) cAmber else cMuted)
        } else {
            tvInfoLine.visibility = View.GONE
        }

        // Boutons de commande
        val remoteOk = online && s?.remoteControlActive != false
        val state = s?.state
        setBtnEnabled(btnStart, remoteOk && state !in setOf("running", "paused", "delayed", "delay_selection", "error"))
        setBtnEnabled(btnPause, remoteOk && state == "running")
        setBtnEnabled(btnStop, remoteOk && state in setOf("running", "paused", "delayed"))

        // Lancement rapide
        renderQuickLaunch()

        // Favoris (accueil)
        favoritesRow.removeAllViews()
        val homeFavs = favoritesList()
        if (homeFavs.isEmpty()) {
            favoritesRow.addView(TextView(this).apply {
                text = "Aucun favori. Ajoutez-en dans l'onglet Programmes (bouton « Gérer »)."
                setTextColor(cMuted)
                textSize = 12f
            })
        } else {
            for (fav in homeFavs) {
                favoritesRow.addView(
                    makeFavoriteCard(fav, compact = true, onClick = { applyFavorite(fav) }, onLaunch = { launchFavorite(fav) })
                )
            }
        }

        // Diagnostic rapide
        tvLanIp.text = if (prefs.ip.isEmpty()) "IP : non réglée" else "IP : ${prefs.ip}${if (prefs.port != 80) ":${prefs.port}" else ""}"
        tvLanPing.text = if (online && s?.latencyMs != null) "Ping : ${s.latencyMs} ms" else "Hors ligne"
        val latest = history.latest()
        tvLastCycle.text = if (latest == null) "Aucun cycle" else "${latest.program}\n${latest.endStateLabel}"
    }

    private fun renderPhaseSteps(s: MachineStatus?, online: Boolean) {
        phaseRow.removeAllViews()
        if (s == null || !online || (s.state != "running" && s.state != "paused")) {
            phaseRow.visibility = View.GONE
            return
        }
        val current = when (s.phaseCode) {
            "1" -> 0
            "2" -> 1
            "3", "4" -> 2
            "6" -> 3
            "5" -> 4
            else -> -1
        }
        if (current < 0) {
            phaseRow.visibility = View.GONE
            return
        }
        phaseRow.visibility = View.VISIBLE
        val steps = listOf("Prélavage", "Lavage", "Rinçage", "Essorage", "Fin")
        for ((i, name) in steps.withIndex()) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val dot = TextView(this).apply {
                text = when {
                    i < current -> "✓"
                    i == current -> "●"
                    else -> "○"
                }
                textSize = if (i == current) 18f else 15f
                setTextColor(
                    when {
                        i < current -> cGreen
                        i == current -> cAccent
                        else -> cDim
                    }
                )
                gravity = Gravity.CENTER
            }
            val label = TextView(this).apply {
                text = name
                textSize = 10f
                setTextColor(if (i == current) cAccent else if (i < current) cMuted else cDim)
                if (i == current) setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            col.addView(dot)
            col.addView(label)
            if (i == current && s.state == "running") {
                col.addView(TextView(this).apply {
                    text = "En cours"
                    textSize = 9f
                    setTextColor(cAccent)
                    gravity = Gravity.CENTER
                })
            }
            phaseRow.addView(col)
        }
    }

    private fun renderQuickLaunch() {
        quickContainer.removeAllViews()
        val raw = prefs.lastLaunch
        var launched: JSONObject? = null
        if (!raw.isNullOrEmpty()) {
            try {
                launched = JSONObject(raw)
            } catch (_: Exception) {
                launched = null
            }
        }
        val program = launched?.optString("program")?.let { Programs.byKey(it) }
        if (launched != null && program != null) {
            val temp = if (launched.has("temp")) launched.optInt("temp") else null
            val spin = if (launched.has("spin")) launched.optInt("spin") else null
            val soil = if (launched.has("soil")) launched.optInt("soil") else null
            val delayMin = if (launched.has("delay")) launched.optInt("delay") else null

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card_inner)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(this).apply {
                text = "Lancer le dernier cycle"
                setTextColor(cText)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
            val details = ArrayList<String>()
            details.add(program.name)
            if (temp != null) details.add("$temp °C")
            if (spin != null) details.add(if (spin == 0) "sans essorage" else "$spin tr/min")
            if (soil != null) details.add("salissure $soil")
            if (delayMin != null && delayMin > 0) details.add("différé ${formatDelay(delayMin)}")
            texts.addView(TextView(this).apply {
                text = details.joinToString(" · ")
                setTextColor(cMuted)
                textSize = 12f
                setPadding(0, dp(3), 0, 0)
            })
            card.addView(texts)
            card.addView(TextView(this).apply {
                text = "Démarrer ⚡"
                setTextColor(cAccent)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_chip_selected)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener { launchProgram(program, temp, spin, soil, delayMin) }
            })
            quickContainer.addView(card)
        } else {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card_inner)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            card.addView(TextView(this).apply {
                text = "Aucun cycle lancé depuis l'application."
                setTextColor(cMuted)
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(TextView(this).apply {
                text = "Choisir"
                setTextColor(cAccent)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(12), dp(10), dp(4), dp(10))
                setOnClickListener { switchTab(1) }
            })
            quickContainer.addView(card)
        }
    }

    private fun makeChip(text: String, selected: Boolean, onClick: (() -> Unit)?): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(if (selected) cAccent else cText)
            setBackgroundResource(if (selected) R.drawable.bg_chip_selected else R.drawable.bg_chip)
            if (selected) setTypeface(null, Typeface.BOLD)
            minHeight = dp(48)
            minWidth = dp(48)
            isSelected = selected
            setPadding(dp(13), dp(10), dp(13), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
            if (onClick != null) setOnClickListener { onClick() }
        }
    }

    private fun makeFavoriteCard(
        fav: Favorite,
        compact: Boolean,
        onClick: () -> Unit,
        onLaunch: (() -> Unit)? = null,
    ): LinearLayout {
        val program = Programs.byKey(fav.programKey)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_inner)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { onClick() }
        }
        val title = TextView(this).apply {
            text = fav.label
            setTextColor(cText)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        }
        val sub = TextView(this).apply {
            val bits = ArrayList<String>()
            program?.let { bits.add(it.name) }
            fav.temperatureC?.let { bits.add("$it °C") }
            fav.spinRpm?.let { bits.add("$it tr/min") }
            text = if (compact) (fav.temperatureC?.let { "$it °C · " } ?: "") + "${fav.spinRpm ?: 0} tr/min" else bits.joinToString(" · ")
            setTextColor(cMuted)
            textSize = 10f
            setPadding(0, dp(2), 0, 0)
        }
        card.addView(title)
        card.addView(sub)
        if (onLaunch != null) {
            card.addView(TextView(this).apply {
                text = "⚡ Lancer"
                setTextColor(cAccent)
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_chip_selected)
                setPadding(dp(8), dp(6), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(7) }
                setOnClickListener { onLaunch() }
            })
        }
        card.layoutParams = LinearLayout.LayoutParams(
            if (compact) dp(136) else 0, ViewGroup.LayoutParams.WRAP_CONTENT,
            if (compact) 0f else 1f
        ).apply { if (compact) marginEnd = dp(8) else marginEnd = dp(8) }
        return card
    }

    private fun renderPrograms() {
        // Favoris (grille 2 x 2)
        favGrid.removeAllViews()
        val favList = favoritesList()
        if (favList.isEmpty()) {
            favGrid.addView(TextView(this).apply {
                text = "Aucun favori. Touchez « Gérer » pour en ajouter."
                setTextColor(cMuted)
                textSize = 12f
                setPadding(0, dp(4), 0, dp(4))
            })
        }
        val favRows = favList.chunked(2)
        for (rowFavs in favRows) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            for (fav in rowFavs) {
                val card = makeFavoriteCard(fav, compact = false, onClick = { applyFavorite(fav) }, onLaunch = { launchFavorite(fav) })
                val p = Programs.byKey(fav.programKey)
                if (p != null && selectedProgram.key == p.key && selTemp == fav.temperatureC) {
                    card.setBackgroundResource(R.drawable.bg_card_selected)
                }
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginEnd = dp(8)
                card.layoutParams = lp
                row.addView(card)
            }
            if (rowFavs.size == 1) {
                row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginEnd = dp(8) })
            }
            favGrid.addView(row)
        }

        // Liste des programmes filtrée
        val query = etSearch.text.toString().trim().lowercase(Locale.FRENCH)
        val filtered = Programs.ALL.filter { p ->
            query.isEmpty() ||
                p.name.lowercase(Locale.FRENCH).contains(query) ||
                p.appName.lowercase(Locale.FRENCH).contains(query) ||
                p.description.lowercase(Locale.FRENCH).contains(query) ||
                p.aliases.any { it.lowercase(Locale.FRENCH).contains(query) }
        }
        programsList.removeAllViews()
        if (filtered.isEmpty()) {
            programsList.addView(TextView(this).apply {
                text = "Aucun programme trouvé."
                setTextColor(cMuted)
                textSize = 13f
                setPadding(0, dp(8), 0, dp(8))
            })
        }
        for (p in filtered) {
            val selected = p.key == selectedProgram.key
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(if (selected) R.drawable.bg_card_selected else R.drawable.bg_card_inner)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener { selectProgram(p) }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = "${p.name}  ${p.appName}"
                setTextColor(cText)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
            col.addView(TextView(this).apply {
                text = p.description
                setTextColor(cMuted)
                textSize = 11f
                setPadding(0, dp(2), 0, 0)
            })
            col.addView(TextView(this).apply {
                text = "Code ${p.code} · Sélecteur ${p.selector}"
                setTextColor(cDim)
                textSize = 10f
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(col)
            row.addView(TextView(this).apply {
                text = "›"
                setTextColor(if (selected) cAccent else cMuted)
                textSize = 20f
                setPadding(dp(8), 0, 0, 0)
            })
            programsList.addView(row)
        }

        // Ajustements
        tvAdjustProgram.text = "${selectedProgram.name} — code ${selectedProgram.code} · sélecteur ${selectedProgram.selector}"

        // Température
        tempChips.removeAllViews()
        if (selectedProgram.temperatures.isEmpty()) {
            tvTempLabel.visibility = View.VISIBLE
            tempChips.addView(TextView(this).apply {
                text = "Non réglable pour ce programme."
                setTextColor(cMuted)
                textSize = 12f
                setBackgroundResource(R.drawable.bg_card_inner)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            })
        } else {
            tvTempLabel.visibility = View.VISIBLE
            tempChips.addView(makeChip("Auto", selTemp == null) { selTemp = null; renderPrograms() })
            for (t in selectedProgram.temperatures) {
                val label = if (t == 0) "Froid (0 °C)" else "$t °C"
                tempChips.addView(makeChip(label, selTemp == t) { selTemp = t; renderPrograms() })
            }
        }

        // Essorage
        spinChips.removeAllViews()
        if (selectedProgram.spins.isEmpty()) {
            tvSpinLabel.visibility = View.VISIBLE
            spinChips.addView(TextView(this).apply {
                text = "Sans essorage pour ce programme."
                setTextColor(cMuted)
                textSize = 12f
                setBackgroundResource(R.drawable.bg_card_inner)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            })
        } else {
            tvSpinLabel.visibility = View.VISIBLE
            spinChips.addView(makeChip("Auto", selSpin == null) { selSpin = null; renderPrograms() })
            spinChips.addView(makeChip("Sans", selSpin == 0) { selSpin = 0; renderPrograms() })
            for (sp in selectedProgram.spins) {
                spinChips.addView(makeChip("$sp tr/min", selSpin == sp) { selSpin = sp; renderPrograms() })
            }
        }

        // Salissure
        soilChips.removeAllViews()
        soilChips.addView(makeChip("Auto (3)", selSoil == null) { selSoil = null; renderPrograms() })
        soilChips.addView(makeChip("1 · Peu", selSoil == 1) { selSoil = 1; renderPrograms() })
        soilChips.addView(makeChip("2 · Moyen", selSoil == 2) { selSoil = 2; renderPrograms() })
        soilChips.addView(makeChip("3 · Très", selSoil == 3) { selSoil = 3; renderPrograms() })

        // Départ différé
        tvDelayValue.text = formatDelay(selDelay)
        btnDelayMinus.alpha = if (selDelay <= 0) 0.35f else 1f
        btnDelayPlus.alpha = if (selDelay >= 1410) 0.35f else 1f
    }

    private var renderedCycles: List<CycleRecord>? = null
    private var renderedMonth: YearMonth? = null

    private fun renderHistory() {
        val cycles = history.all()
        val month = YearMonth.now()
        // Ne reconstruit les statistiques et la liste que si l'historique ou le mois a changé.
        if (cycles != renderedCycles || month != renderedMonth) {
            renderedCycles = cycles
            renderedMonth = month
            val zone = ZoneId.systemDefault()
            val monthCycles = cycles.filter {
                YearMonth.from(Instant.ofEpochMilli(it.startedAt).atZone(zone)) == month
            }
            val monthName = month.month.getDisplayName(TextStyle.FULL, Locale.FRENCH)
            tvStatsTitle.text = "Statistiques (${monthName.replaceFirstChar { it.uppercase(Locale.FRENCH) }})"
            tvStatCycles.text = monthCycles.size.toString()
            val totalSeconds = monthCycles.sumOf { it.durationSeconds ?: 0L }
            tvStatTime.text = if (totalSeconds > 0) formatDurationSpoken(totalSeconds) else "—"
            tvStatDone.text = monthCycles.count { it.endState == "finished" }.toString()
            renderHistoryStats(cycles)

            historyList.removeAllViews()
            if (cycles.isEmpty()) {
                tvHistoryEmpty.visibility = View.VISIBLE
            } else {
                tvHistoryEmpty.visibility = View.GONE
                for (c in cycles.take(30)) {
                    historyList.addView(makeHistoryItem(c))
                }
            }
        }

        // Diagnostic
        val s = status
        if (s != null && s.online) {
            tvDiagLine1.text = "Dernière réponse : OK · ${s.latencyMs ?: "—"} ms · ${formatClock(s.polledAt)}"
            tvDiagLine2.text = "IP machine : ${prefs.ip}${if (prefs.port != 80) ":${prefs.port}" else ""} · Clé : ${if (prefs.key.isNotEmpty()) "configurée" else "aucune"}"
        } else {
            tvDiagLine1.text = if (s?.commError != null) "Dernière réponse : ${s.commError}" else "Dernière réponse : —"
            tvDiagLine2.text = "IP machine : ${prefs.ip}${if (prefs.port != 80) ":${prefs.port}" else ""} · Clé : ${if (prefs.key.isNotEmpty()) "configurée" else "aucune"}"
        }
    }

    private fun renderHistoryStats(cycles: List<CycleRecord>) {
        statsExtra.removeAllViews()
        if (cycles.isEmpty()) {
            statsExtra.addView(TextView(this).apply {
                text = "Les statistiques détaillées apparaîtront après le premier cycle."
                setTextColor(cMuted)
                textSize = 12f
                setPadding(0, dp(10), 0, 0)
            })
            return
        }
        val s = HistoryStats.summary(cycles)

        // Deuxième ligne de tuiles : moyenne par semaine, durée moyenne, erreurs.
        statsExtra.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            addView(makeStatTile("moy. / semaine", String.format(Locale.FRENCH, "%.1f", s.averagePerWeek), cText))
            addView(makeStatTile("durée moyenne", s.averageDurationSeconds?.let { formatDurationSpoken(it) } ?: "—", cText))
            addView(makeStatTile("erreurs", s.errorCount.toString(), if (s.errorCount > 0) cRed else cText))
        })

        // Cycles par semaine (8 dernières semaines), sous forme de barres.
        statsExtra.addView(makeStatsSectionTitle("Cycles par semaine (8 dernières semaines)"))
        val max = maxOf(1, s.weeks.maxOfOrNull { it.count } ?: 1)
        statsExtra.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            isBaselineAligned = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            for (w in s.weeks) {
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@MainActivity).apply {
                        text = w.count.toString()
                        setTextColor(if (w.count > 0) cText else cDim)
                        textSize = 11f
                        gravity = Gravity.CENTER
                    })
                    val barHeight = if (w.count == 0) 2 else 6 + 54 * w.count / max
                    addView(View(this@MainActivity).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(18), dp(barHeight)).apply { topMargin = dp(3) }
                        setBackgroundResource(R.drawable.bg_pill_accent)
                        alpha = if (w.count > 0) 1f else 0.35f
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = String.format(Locale.FRENCH, "%02d/%02d", w.start.dayOfMonth, w.start.monthValue)
                        setTextColor(cMuted)
                        textSize = 9f
                        gravity = Gravity.CENTER
                        setPadding(0, dp(3), 0, 0)
                    })
                })
            }
        })

        // Programmes les plus utilisés.
        statsExtra.addView(makeStatsSectionTitle("Programmes les plus utilisés"))
        val total = s.totalCycles.coerceAtLeast(1)
        for (p in s.topPrograms) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, 0)
            }
            row.addView(TextView(this).apply {
                text = p.program
                setTextColor(cText)
                textSize = 13f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(this).apply {
                text = "${p.count} cycle(s) · ${p.count * 100 / total} %"
                setTextColor(cMuted)
                textSize = 12f
            })
            statsExtra.addView(row)
        }
    }

    private fun makeStatTile(label: String, value: String, valueColor: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            }
            setBackgroundResource(R.drawable.bg_card_inner)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            addView(TextView(this@MainActivity).apply {
                text = value
                setTextColor(valueColor)
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(this@MainActivity).apply {
                text = label
                setTextColor(cMuted)
                textSize = 10f
            })
        }

    private fun makeStatsSectionTitle(title: String): TextView =
        TextView(this).apply {
            text = title
            setTextColor(cText)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(14), 0, 0)
        }

    private fun makeHistoryItem(c: CycleRecord): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        wrapper.addView(TextView(this).apply {
            text = formatCycleDate(c.startedAt)
            setTextColor(cDim)
            textSize = 11f
            setPadding(dp(2), dp(8), 0, dp(4))
        })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = TextView(this).apply {
            text = categoryEmoji(c.program)
            textSize = 17f
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_card_inner)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        row.addView(icon)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(10), 0, dp(8), 0)
        }
        val bits = ArrayList<String>()
        bits.add(c.program)
        c.temperatureC?.let { bits.add("$it °C") }
        c.spinRpm?.let { bits.add("$it tr/min") }
        col.addView(TextView(this).apply {
            text = bits.joinToString(" · ")
            setTextColor(cText)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        })
        val endTime = c.endedAt?.let { " · Fin à ${formatClock(it)}" } ?: " · En cours"
        col.addView(TextView(this).apply {
            text = "Durée réelle : ${if (c.durationSeconds != null) formatDurationSpoken(c.durationSeconds) else "—"}$endTime"
            setTextColor(cMuted)
            textSize = 11f
            setPadding(0, dp(2), 0, 0)
        })
        if (c.errorCode != null) {
            col.addView(TextView(this).apply {
                text = "${c.errorCode}${if (c.errorLabel != null) " — ${c.errorLabel}" else ""}"
                setTextColor(cRed)
                textSize = 11f
                setPadding(0, dp(2), 0, 0)
            })
        }
        row.addView(col)

        val (bg, color) = when (c.endState) {
            "finished" -> R.drawable.bg_pill_green to cGreen
            "error" -> R.drawable.bg_pill_red to cRed
            "interrupted" -> R.drawable.bg_pill_gray to cMuted
            else -> R.drawable.bg_pill_accent to cAccent
        }
        row.addView(TextView(this).apply {
            text = c.endStateLabel
            setTextColor(color)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setBackgroundResource(bg)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        })
        wrapper.addView(row)
        wrapper.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = dp(10)
            }
            setBackgroundColor(cBorder)
        })
        return wrapper
    }

    private fun categoryEmoji(program: String): String {
        val p = Programs.ALL.firstOrNull { program.startsWith(it.name) || program.contains(it.name) }
        return when (p?.category) {
            "coton" -> "👕"
            "synthetique" -> "⇄"
            "delicat" -> "❋"
            "laine" -> "🧶"
            "rapide" -> "⚡"
            "rincage" -> "💧"
            else -> "◎"
        }
    }

    private fun formatCycleDate(ms: Long): String {
        val zone = ZoneId.systemDefault()
        val dt = Instant.ofEpochMilli(ms).atZone(zone)
        val date = dt.toLocalDate()
        val today = LocalDate.now(zone)
        val time = dt.format(DateTimeFormatter.ofPattern("HH:mm"))
        return when (date) {
            today -> "Aujourd'hui, $time"
            today.minusDays(1) -> "Hier, $time"
            else -> String.format(
                Locale.FRENCH, "%02d %s, %s",
                date.dayOfMonth,
                date.month.getDisplayName(TextStyle.SHORT, Locale.FRENCH),
                time
            )
        }
    }

    // -------------------------------------------------------------- actions UI

    private fun setBtnEnabled(tv: TextView, enabled: Boolean) {
        tv.isEnabled = enabled
        tv.alpha = if (enabled) 1f else 0.38f
    }

    private fun selectProgram(p: Program) {
        selectedProgram = p
        selTemp = null
        selSpin = null
        selSoil = null
        selDelay = 0
        renderPrograms()
    }

    private fun applyFavorite(fav: Favorite) {
        val p = Programs.byKey(fav.programKey) ?: return
        selectedProgram = p
        selTemp = fav.temperatureC
        selSpin = fav.spinRpm
        selSoil = null
        selDelay = 0
        switchTab(1)
        renderPrograms()
    }

    // ------------------------------------------------------- favoris

    private fun favoritesList(): List<Favorite> = Favorites.load(prefs.favoritesJson)

    private fun saveFavorites(list: List<Favorite>) {
        prefs.favoritesJson = Favorites.encode(list)
        renderHome()
        renderPrograms()
        CandyWidget.refresh(this)
    }

    private fun launchFavorite(fav: Favorite) {
        val program = Programs.byKey(fav.programKey) ?: return
        launchProgram(program, fav.temperatureC, fav.spinRpm, null, null)
    }

    private fun showFavoritesManager() {
        val list = favoritesList()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        if (list.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "Aucun favori. Touchez « Ajouter » pour créer un favori (programme + température + essorage)."
                setTextColor(cMuted)
                textSize = 13f
            })
        }
        for ((index, fav) in list.withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_card_inner)
                setPadding(dp(12), dp(10), dp(8), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = fav.label
                setTextColor(cText)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
            })
            val subBits = ArrayList<String>()
            subBits.add(fav.temperatureC?.let { "$it °C" } ?: "température auto")
            subBits.add(fav.spinRpm?.let { if (it == 0) "sans essorage" else "$it tr/min" } ?: "essorage auto")
            col.addView(TextView(this).apply {
                text = subBits.joinToString(" · ")
                setTextColor(cMuted)
                textSize = 11f
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(col)
            row.addView(TextView(this).apply {
                text = "Modifier"
                setTextColor(cAccent)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                contentDescription = "Modifier le favori ${fav.label}"
                minHeight = dp(48)
                minWidth = dp(48)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener { showFavoriteEditor(index, fav) }
            })
            row.addView(TextView(this).apply {
                text = "✕"
                setTextColor(cRed)
                textSize = 16f
                contentDescription = "Supprimer le favori ${fav.label}"
                minHeight = dp(48)
                minWidth = dp(48)
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener { confirmDeleteFavorite(index, fav) }
            })
            box.addView(row)
        }
        val scroll = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle("Mes favoris (${list.size}/${Favorites.MAX})")
            .setView(scroll)
            .setPositiveButton("Ajouter") { _, _ ->
                if (list.size >= Favorites.MAX) {
                    Toast.makeText(this, "${Favorites.MAX} favoris maximum. Supprimez-en un d'abord.", Toast.LENGTH_LONG).show()
                    showFavoritesManager()
                } else {
                    showFavoriteEditor(null, null)
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun confirmDeleteFavorite(index: Int, fav: Favorite) {
        AlertDialog.Builder(this)
            .setTitle("Supprimer le favori")
            .setMessage("Supprimer « ${fav.label} » ?")
            .setPositiveButton("Supprimer") { _, _ ->
                saveFavorites(Favorites.removeAt(favoritesList(), index))
                Toast.makeText(this, "Favori supprimé.", Toast.LENGTH_SHORT).show()
                showFavoritesManager()
            }
            .setNegativeButton("Annuler") { _, _ -> showFavoritesManager() }
            .setOnCancelListener { showFavoritesManager() }
            .show()
    }

    private fun showFavoriteEditor(index: Int?, existing: Favorite?) {
        val programs = Programs.ALL
        var program = existing?.programKey?.let { Programs.byKey(it) } ?: programs.first()
        var temp: Int? = existing?.temperatureC
        var spin: Int? = existing?.spinRpm

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        box.addView(TextView(this).apply {
            text = "Programme"
            setTextColor(cMuted)
            textSize = 12f
        })
        val spinner = android.widget.Spinner(this).apply {
            contentDescription = "Programme"
            minimumHeight = dp(48)
        }
        val adapter = android.widget.ArrayAdapter(this, android.R.layout.simple_spinner_item, programs.map { it.name })
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(programs.indexOf(program).coerceAtLeast(0))
        box.addView(spinner)

        val tvTempLabel = TextView(this).apply {
            text = "Température"
            setTextColor(cMuted)
            textSize = 12f
            setPadding(0, dp(10), 0, 0)
        }
        box.addView(tvTempLabel)
        val tempRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tempScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tempRow)
        }
        box.addView(tempScroll)

        val tvSpinLabel = TextView(this).apply {
            text = "Essorage"
            setTextColor(cMuted)
            textSize = 12f
            setPadding(0, dp(10), 0, 0)
        }
        box.addView(tvSpinLabel)
        val spinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val spinScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(spinRow)
        }
        box.addView(spinScroll)

        fun renderChips() {
            tempRow.removeAllViews()
            tempRow.addView(makeChip("Auto", temp == null) { temp = null; renderChips() })
            for (t in program.temperatures) {
                tempRow.addView(makeChip("$t °C", temp == t) { temp = t; renderChips() })
            }
            spinRow.removeAllViews()
            spinRow.addView(makeChip("Auto", spin == null) { spin = null; renderChips() })
            spinRow.addView(makeChip("Sans", spin == 0) { spin = 0; renderChips() })
            for (sp in program.spins) {
                spinRow.addView(makeChip("$sp tr/min", spin == sp) { spin = sp; renderChips() })
            }
            val hasTemp = program.temperatures.isNotEmpty()
            tvTempLabel.visibility = if (hasTemp) View.VISIBLE else View.GONE
            tempScroll.visibility = if (hasTemp) View.VISIBLE else View.GONE
        }

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val p = programs[position]
                if (p.key != program.key) {
                    program = p
                    temp = temp?.takeIf { it in p.temperatures }
                    spin = spin?.takeIf { it == 0 || it in p.spins }
                    renderChips()
                }
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        renderChips()

        val scroll = ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this)
            .setTitle(if (index == null) "Nouveau favori" else "Modifier le favori")
            .setView(scroll)
            .setPositiveButton("Enregistrer") { _, _ ->
                val fav = Favorites.make(program, temp, spin)
                val current = favoritesList()
                val updated = if (index == null) Favorites.add(current, fav) else Favorites.replaceAt(current, index, fav)
                if (updated == null) {
                    Toast.makeText(this, "Ce favori existe déjà ou la liste est pleine (${Favorites.MAX} maximum).", Toast.LENGTH_LONG).show()
                } else {
                    saveFavorites(updated)
                    Toast.makeText(this, "Favori enregistré : ${fav.label}.", Toast.LENGTH_SHORT).show()
                }
                showFavoritesManager()
            }
            .setNegativeButton("Annuler") { _, _ -> showFavoritesManager() }
            .setOnCancelListener { showFavoritesManager() }
            .show()
    }

    private fun switchTab(tab: Int) {
        currentTab = tab
        scrollHome.visibility = if (tab == 0) View.VISIBLE else View.GONE
        scrollPrograms.visibility = if (tab == 1) View.VISIBLE else View.GONE
        scrollHistory.visibility = if (tab == 2) View.VISIBLE else View.GONE
        styleNav(R.id.tvNavHomeIcon, R.id.tvNavHomeLabel, tab == 0)
        styleNav(R.id.tvNavProgramsIcon, R.id.tvNavProgramsLabel, tab == 1)
        styleNav(R.id.tvNavHistoryIcon, R.id.tvNavHistoryLabel, tab == 2)
        if (tab == 2) renderHistory()
    }

    private fun styleNav(iconId: Int, labelId: Int, active: Boolean) {
        val color = if (active) cAccent else cMuted
        findViewById<TextView>(iconId).setTextColor(color)
        findViewById<TextView>(labelId).apply {
            setTextColor(color)
            setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    // -------------------------------------------------------------- dialogues

    private fun showSettingsDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_settings, null)
        val etIp = view.findViewById<EditText>(R.id.etIp)
        val etPort = view.findViewById<EditText>(R.id.etPort)
        val etKey = view.findViewById<EditText>(R.id.etKey)
        val rgUnit = view.findViewById<RadioGroup>(R.id.rgUnit)
        val btnScanLan = view.findViewById<TextView>(R.id.btnScanLan)
        val tvScanResult = view.findViewById<TextView>(R.id.tvScanResult)
        val btnPairing = view.findViewById<TextView>(R.id.btnPairing)
        val btnPairDetails = view.findViewById<TextView>(R.id.btnPairDetails)
        val btnGuide = view.findViewById<TextView>(R.id.btnGuide)
        val btnSetupGuide = view.findViewById<TextView>(R.id.btnSetupGuide)
        val btnKeyToggle = view.findViewById<TextView>(R.id.btnKeyToggle)
        val cbMonitor = view.findViewById<CheckBox>(R.id.cbMonitor)
        val cbQuiet = view.findViewById<CheckBox>(R.id.cbQuietHours)
        val tvQuietStart = view.findViewById<TextView>(R.id.tvQuietStart)
        val tvQuietEnd = view.findViewById<TextView>(R.id.tvQuietEnd)
        val cbAppLock = view.findViewById<CheckBox>(R.id.cbAppLock)
        val btnSetPin = view.findViewById<TextView>(R.id.btnSetPin)
        val btnBackupExport = view.findViewById<TextView>(R.id.btnBackupExport)
        val btnBackupImport = view.findViewById<TextView>(R.id.btnBackupImport)
        val btnQrShow = view.findViewById<TextView>(R.id.btnQrShow)
        val btnQrScan = view.findViewById<TextView>(R.id.btnQrScan)
        var keyVisible = false
        btnKeyToggle.setOnClickListener {
            keyVisible = !keyVisible
            etKey.inputType = if (keyVisible) {
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            etKey.setSelection(etKey.text.length)
            btnKeyToggle.text = if (keyVisible) "Masquer" else "Afficher"
        }
        etIp.setText(prefs.ip)
        etPort.setText(prefs.port.toString())
        etKey.setText(prefs.key)
        if (prefs.remtimeUnit == "minutes") rgUnit.check(R.id.rbMinutes) else rgUnit.check(R.id.rbSeconds)
        cbMonitor.isChecked = prefs.monitorEnabled
        cbQuiet.isChecked = prefs.quietEnabled
        cbAppLock.isChecked = prefs.appLockEnabled
        var quietStart = prefs.quietStartMinutes
        var quietEnd = prefs.quietEndMinutes
        tvQuietStart.text = QuietHours.format(quietStart)
        tvQuietEnd.text = QuietHours.format(quietEnd)
        tvQuietStart.setOnClickListener {
            android.app.TimePickerDialog(this, { _, h, m ->
                quietStart = h * 60 + m
                tvQuietStart.text = QuietHours.format(quietStart)
            }, quietStart / 60, quietStart % 60, true).show()
        }
        tvQuietEnd.setOnClickListener {
            android.app.TimePickerDialog(this, { _, h, m ->
                quietEnd = h * 60 + m
                tvQuietEnd.text = QuietHours.format(quietEnd)
            }, quietEnd / 60, quietEnd % 60, true).show()
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Réglages de la connexion")
            .setView(view)
            .setPositiveButton("Enregistrer", null)
            .setNegativeButton("Annuler", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                var ip = etIp.text.toString().trim()
                ip = ip.removePrefix("http://").removePrefix("https://").trimEnd('/')
                val slash = ip.indexOf('/')
                if (slash >= 0) ip = ip.substring(0, slash)
                if (ip.isEmpty()) {
                    Toast.makeText(this, "Adresse IP vide.", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val port = etPort.text.toString().trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: 80
                val key = etKey.text.toString().trim()
                if (key.isNotEmpty() && key.length != 16) {
                    Toast.makeText(this, "La clé CANDY_KEY doit faire 16 caractères (ou être vide).", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                prefs.ip = ip
                prefs.port = port
                prefs.key = key
                prefs.remtimeUnit = if (rgUnit.checkedRadioButtonId == R.id.rbMinutes) "minutes" else "seconds"
                prefs.monitorEnabled = cbMonitor.isChecked
                prefs.quietEnabled = cbQuiet.isChecked
                prefs.quietStartMinutes = quietStart
                prefs.quietEndMinutes = quietEnd
                val wantLock = cbAppLock.isChecked
                if (!wantLock) {
                    prefs.appLockEnabled = false
                } else if (prefs.appLockEnabled) {
                    // Déjà activé : rien à changer.
                } else if (deviceIsSecure() || prefs.appLockPinHash != null) {
                    prefs.appLockEnabled = true
                }
                // Activé sans verrou d'écran ni code : demander un code d'application.
                val needPin = wantLock && !prefs.appLockEnabled
                locked = false
                updateMonitor()
                status = null
                cycleTotalSeconds = null
                tvSubtitle.text = "Connexion…"
                dialog.dismiss()
                if (needPin) {
                    showPinSetupDialog {
                        prefs.appLockEnabled = true
                        locked = false
                    }
                }
                lifecycleScope.launch { refreshNow() }
            }
            btnBackupExport.setOnClickListener {
                dialog.dismiss()
                startBackupExport()
            }
            btnBackupImport.setOnClickListener {
                dialog.dismiss()
                startBackupImport()
            }
            btnQrShow.setOnClickListener {
                dialog.dismiss()
                showQrConfigDialog()
            }
            btnQrScan.setOnClickListener {
                dialog.dismiss()
                showQrScanChooser()
            }
            btnScanLan.setOnClickListener {
                tvScanResult.visibility = View.VISIBLE
                tvScanResult.text = "Recherche sur le réseau local (quelques secondes)…"
                val key = etKey.text.toString().trim()
                lifecycleScope.launch {
                    val res = withContext(Dispatchers.IO) {
                        val gwPrefix = try {
                            val cm = getSystemService(android.net.ConnectivityManager::class.java)
                            val lp = cm.activeNetwork?.let { cm.getLinkProperties(it) }
                            val gw = lp?.routes?.firstOrNull { it.isDefaultRoute }?.gateway as? java.net.Inet4Address
                            PairingAssistant.prefixOf(gw?.hostAddress)
                        } catch (_: Exception) {
                            null
                        }
                        runCatching {
                            LanScanner.findMachine(key, 80, 600, extraPrefixes = listOfNotNull(gwPrefix))
                        }.getOrDefault(emptyList())
                    }
                    if (res.isEmpty()) {
                        tvScanResult.text = "Aucune machine Simply-Fi trouvée. Vérifiez que le téléphone est sur le Wi-Fi maison et que la clé est correcte."
                    } else {
                        etIp.setText(res.first().ip)
                        tvScanResult.text = "Machine trouvée : ${res.first().ip}"
                    }
                }
            }
            btnPairing.setOnClickListener {
                dialog.dismiss()
                showPairingDialog()
            }
            btnPairDetails.setOnClickListener { pairingUi.showDetails() }
            btnGuide.setOnClickListener { showErrorGuideDialog() }
            btnSetupGuide.setOnClickListener {
                dialog.dismiss()
                showSetupGuideDialog()
            }
            btnSetPin.setOnClickListener { showPinSetupDialog() }
        }
        dialog.show()
    }

    // -------------------------------------- guide d'installation et d'appairage

    private var setupGuideDialog: AlertDialog? = null
    private var setupGuideRefresh: (() -> Unit)? = null

    private fun refreshSetupGuide() {
        if (setupGuideDialog?.isShowing == true) setupGuideRefresh?.invoke()
    }

    private fun setupGuideInput(): SetupGuide.Input {
        val wifi = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val wifiEnabled = try {
            wifi?.isWifiEnabled == true
        } catch (_: Exception) {
            false
        }
        val ssid = try {
            wifi?.connectionInfo?.ssid?.trim('"')?.takeIf {
                it.isNotBlank() && !it.contains("unknown", ignoreCase = true)
            }
        } catch (_: Exception) {
            null
        }
        val locationEnabled = try {
            val lm = getSystemService(android.location.LocationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm?.isLocationEnabled == true
            } else {
                android.provider.Settings.Secure.getInt(
                    contentResolver,
                    android.provider.Settings.Secure.LOCATION_MODE,
                    android.provider.Settings.Secure.LOCATION_MODE_OFF,
                ) != android.provider.Settings.Secure.LOCATION_MODE_OFF
            }
        } catch (_: Exception) {
            false
        }
        val needed = ArrayList<String>()
        needed.add(android.Manifest.permission.ACCESS_FINE_LOCATION)
        needed.add(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(android.Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        val permissionsGranted = needed.all {
            androidx.core.content.ContextCompat.checkSelfPermission(this, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        val notificationsEnabled = try {
            androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()
        } catch (_: Exception) {
            false
        }
        val batteryUnrestricted = try {
            getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
        } catch (_: Exception) {
            false
        }
        return SetupGuide.Input(
            wifiEnabled = wifiEnabled,
            connectedSsid = ssid,
            locationEnabled = locationEnabled,
            permissionsGranted = permissionsGranted,
            notificationsEnabled = notificationsEnabled,
            monitorEnabled = prefs.monitorEnabled,
            batteryUnrestricted = batteryUnrestricted,
            machineIp = prefs.ip,
            keyConfigured = prefs.key.isNotEmpty(),
            machineOnline = status?.online,
        )
    }

    private fun openSetupAction(action: SetupGuide.Action) {
        if (action == SetupGuide.Action.BATTERY_SETTINGS) {
            openBatterySettings()
            return
        }
        val intent = when (action) {
            SetupGuide.Action.WIFI_SETTINGS -> Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
            SetupGuide.Action.LOCATION_SETTINGS -> Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            SetupGuide.Action.APP_SETTINGS -> Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            )
            SetupGuide.Action.NOTIFICATION_SETTINGS -> Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
            else -> null
        }
        if (intent == null) return
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Réglage introuvable : ouvrez les paramètres Android à la main.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showSetupGuideDialog() {
        if (setupGuideDialog?.isShowing == true) return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val scroll = ScrollView(this).apply { addView(box) }

        fun render() {
            box.removeAllViews()
            val checks = SetupGuide.checks(setupGuideInput())
            box.addView(TextView(this).apply {
                text = SetupGuide.summary(checks)
                setTextColor(if (checks.none { !it.ok && !it.optional }) cGreen else cAmber)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(4), 0, dp(10))
            })
            for (c in checks) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setBackgroundResource(R.drawable.bg_card_inner)
                    setPadding(dp(12), dp(10), dp(8), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                val iconColor = when {
                    c.ok -> cGreen
                    c.optional -> cAmber
                    else -> cRed
                }
                row.addView(TextView(this).apply {
                    text = when {
                        c.ok -> "✓"
                        c.optional -> "⚠"
                        else -> "✕"
                    }
                    setTextColor(iconColor)
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(2), dp(10), 0)
                })
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(this).apply {
                    text = c.title
                    setTextColor(cText)
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                })
                col.addView(TextView(this).apply {
                    text = c.detail
                    setTextColor(cMuted)
                    textSize = 11f
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(col)
                if (c.action != SetupGuide.Action.NONE && c.actionLabel.isNotEmpty()) {
                    row.addView(TextView(this).apply {
                        text = c.actionLabel
                        setTextColor(cAccent)
                        textSize = 11f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setBackgroundResource(R.drawable.bg_chip_selected)
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(6) }
                        setOnClickListener {
                            when (c.action) {
                                SetupGuide.Action.OPEN_SETTINGS -> {
                                    setupGuideDialog?.dismiss()
                                    showSettingsDialog()
                                }
                                SetupGuide.Action.PAIRING -> {
                                    setupGuideDialog?.dismiss()
                                    showPairingDialog()
                                }
                                else -> {
                                    openSetupAction(c.action)
                                    refreshSetupGuide()
                                }
                            }
                        }
                    })
                }
                box.addView(row)
            }
            box.addView(TextView(this).apply {
                text = SetupGuide.STEPS
                setTextColor(cMuted)
                textSize = 12f
                setLineSpacing(dp(2).toFloat(), 1f)
                setPadding(0, dp(10), 0, dp(4))
            })
        }
        render()
        setupGuideRefresh = { render() }

        val dlg = AlertDialog.Builder(this)
            .setTitle("Guide d'installation et d'appairage")
            .setView(scroll)
            .setPositiveButton("Fermer", null)
            .setNeutralButton("Appairer", null)
            .setNegativeButton("Actualiser", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dlg.dismiss()
                showPairingDialog()
            }
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { render() }
        }
        dlg.setOnDismissListener {
            setupGuideDialog = null
            setupGuideRefresh = null
        }
        setupGuideDialog = dlg
        dlg.show()
    }

    // -------------------------------------------------- guide & entretien

    /** Fiche d'un code d'erreur : cause probable et gestes à faire. */
    private fun showErrorHelpDialog(code: String?) {
        val help = ErrorGuide.help(code)
        val message = if (help != null) {
            ErrorGuide.format(help)
        } else {
            "Code d'erreur ${code ?: "inconnu"} : pas de fiche détaillée.\n\n" +
                "Arrêtez la machine, vérifiez l'arrivée d'eau, la vidange et la porte, puis consultez la notice. " +
                "Touchez « Tout le guide » pour la liste complète des codes."
        }
        AlertDialog.Builder(this)
            .setTitle(if (help != null) "Erreur E${help.code} — ${help.title}" else "Guide des erreurs")
            .setMessage(message)
            .setPositiveButton("Fermer", null)
            .setNeutralButton("Tout le guide") { _, _ -> showErrorGuideDialog() }
            .show()
    }

    /** Guide complet des codes d'erreur et section entretien (filtre, auto-nettoyage). */
    private fun showErrorGuideDialog() {
        val sb = StringBuilder()
        sb.append("CODES D'ERREUR\n\n")
        for (h in ErrorGuide.ALL) sb.append(ErrorGuide.format(h)).append("\n\n")
        sb.append("ENTRETIEN\n\n")
        sb.append(Maintenance.summary(prefs.cyclesSinceMaintenance)).append("\n\n")
        sb.append(Maintenance.GUIDE)
        val tv = TextView(this).apply {
            text = sb.toString()
            textSize = 12f
            setTextColor(cText)
            setLineSpacing(dp(2).toFloat(), 1f)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("Guide des erreurs et entretien")
            .setView(scroll)
            .setPositiveButton("Fermer", null)
            .setNeutralButton("Entretien fait") { _, _ ->
                Maintenance.markDone(prefs)
                Toast.makeText(this, "Entretien marqué comme fait : compteur remis à zéro.", Toast.LENGTH_LONG).show()
            }
            .show()
    }

    // ---------------------------------------------------- appairage Wi-Fi

    private fun showPairingDialog() {
        pairingUi.show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                Toast.makeText(this, "Notifications refusées : la fin de cycle ne sera pas signalée.", Toast.LENGTH_LONG).show()
            }
            return
        }
        pairingUi.onRequestPermissionsResult(requestCode, grantResults)
    }

    /** Ouvre l'accès direct « ignorer l'optimisation de batterie » pour Candy Bianca. */
    private fun openBatterySettings() {
        val pkgUri = Uri.parse("package:$packageName")
        val direct = runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri))
        }.isSuccess
        if (!direct) {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                Toast.makeText(this, "Réglage introuvable : ouvrez les paramètres Android à la main.", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Proposition au démarrage d'autoriser la batterie en arrière-plan (au plus une fois tous les 3 jours). */
    private fun maybeShowBatteryHint() {
        if (!prefs.monitorEnabled || prefs.ip.isEmpty()) return
        val ignoring = try {
            getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
        } catch (_: Exception) {
            true
        }
        if (ignoring) return
        val now = System.currentTimeMillis()
        if (!SurveillanceCheck.shouldShowBatteryHint(prefs.batteryHintAt, now)) return
        prefs.batteryHintAt = now
        AlertDialog.Builder(this)
            .setTitle("Surveillance en arrière-plan")
            .setMessage(
                "Android peut arrêter la surveillance pour économiser la batterie, et les alertes de fin de cycle ne partiraient plus.\n\n" +
                    "Autorisez Candy Bianca à tourner en arrière-plan. Vous pouvez vérifier l'état à tout moment dans ⚙ → « Guide d'installation et d'appairage »."
            )
            .setPositiveButton("Ouvrir la batterie") { _, _ -> openBatterySettings() }
            .setNegativeButton("Plus tard", null)
            .show()
    }

    /** Démarre ou arrête la surveillance en arrière-plan selon les réglages. */
    private fun updateMonitor() {
        if (!prefs.monitorEnabled) {
            CycleMonitorService.stop(this)
            MonitorWatchdog.cancelSchedule(this)
            MonitorWatchdog.cancelStopped(this)
            CandyWidget.refresh(this)
            return
        }
        CycleMonitorService.start(this)
        MonitorWatchdog.schedule(this)
        MonitorWatchdog.cancelStopped(this)
        CandyWidget.refresh(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.notifAsked
        ) {
            prefs.notifAsked = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
    }

    companion object {
        private const val REQ_NOTIF = 4202
        private const val ACTION_OPEN_PROGRAMS = "com.candybianca.app.action.OPEN_PROGRAMS"
        private const val ACTION_OPEN_HISTORY = "com.candybianca.app.action.OPEN_HISTORY"
        private const val ACTION_SCAN_QR = "com.candybianca.app.action.SCAN_QR"
    }

    private fun showRawDialog() {
        val s = status
        val header = "Décodage : ${s?.encoding ?: "—"} · Relevé : ${if (s != null) formatClock(s.polledAt) else "—"}\n\n"
        val body = prefs.lastRawJson ?: "Aucune donnée brute disponible. La machine doit être en ligne."
        val text = header + body
        val tv = TextView(this).apply {
            this.text = text
            textSize = 11f
            setTextColor(cText)
            typeface = Typeface.MONOSPACE
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this)
            .setTitle("JSON brut & mapping")
            .setView(scroll)
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun showExportDialog() {
        val items = arrayOf("Exporter en JSON (texte à partager)", "Exporter en CSV (texte à partager)")
        AlertDialog.Builder(this)
            .setTitle("Exporter l'historique")
            .setItems(items) { _, which ->
                val text = if (which == 0) exportJson() else exportCsv()
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Historique Candy Bianca")
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                startActivity(Intent.createChooser(intent, "Exporter l'historique"))
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun exportJson(): String {
        val arr = JSONArray()
        val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.systemDefault())
        for (c in history.all()) {
            arr.put(JSONObject().apply {
                put("debut", iso.format(Instant.ofEpochMilli(c.startedAt)))
                put("programme", c.program)
                if (c.temperatureC != null) put("temperature_c", c.temperatureC)
                if (c.spinRpm != null) put("essorage_tr_min", c.spinRpm)
                if (c.durationSeconds != null) put("duree_s", c.durationSeconds)
                put("resultat", c.endStateLabel)
                if (c.errorCode != null) put("erreur", "${c.errorCode} ${c.errorLabel ?: ""}".trim())
            })
        }
        return arr.toString(2)
    }

    private fun exportCsv(): String {
        val sb = StringBuilder()
        sb.append("debut;programme;temperature_c;essorage_tr_min;duree_s;resultat;erreur\n")
        val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(ZoneId.systemDefault())
        for (c in history.all()) {
            sb.append(iso.format(Instant.ofEpochMilli(c.startedAt))).append(';')
            sb.append(c.program.replace(";", ",")).append(';')
            sb.append(c.temperatureC ?: "").append(';')
            sb.append(c.spinRpm ?: "").append(';')
            sb.append(c.durationSeconds ?: "").append(';')
            sb.append(c.endStateLabel).append(';')
            sb.append(c.errorCode?.let { "$it ${c.errorLabel ?: ""}".trim() } ?: "").append('\n')
        }
        return sb.toString()
    }

    // -------------------------------------------------- sauvegarde / restauration

    private fun currentBackupSettings(includeKey: Boolean) = Backup.Settings(
        ip = prefs.ip,
        port = prefs.port,
        key = if (includeKey) prefs.key.takeIf { it.isNotEmpty() } else null,
        remtimeUnit = prefs.remtimeUnit,
        monitorEnabled = prefs.monitorEnabled,
        quietEnabled = prefs.quietEnabled,
        quietStartMinutes = prefs.quietStartMinutes,
        quietEndMinutes = prefs.quietEndMinutes,
        cyclesSinceMaintenance = prefs.cyclesSinceMaintenance,
        lastLaunch = prefs.lastLaunch,
        lastFinishedFields = prefs.lastFinishedFields,
        favoritesJson = prefs.favoritesJson,
    )

    private fun startBackupExport() {
        val cb = CheckBox(this).apply {
            text = "Inclure la clé machine (le fichier contiendra la clé en clair)"
            textSize = 13f
            setTextColor(cText)
        }
        val note = TextView(this).apply {
            text = "La sauvegarde contient les réglages (IP, port, unité, surveillance, plage silencieuse, compteur d'entretien, favoris) et l'historique des cycles. Le verrou de l'application et son code ne sont pas sauvegardés."
            textSize = 12f
            setTextColor(cMuted)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(note)
            addView(cb)
        }
        AlertDialog.Builder(this)
            .setTitle("Sauvegarder réglages et historique")
            .setView(box)
            .setPositiveButton("Choisir le fichier") { _, _ ->
                backupIncludeKey = cb.isChecked
                val day = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
                backupSaveLauncher.launch("${Backup.FILE_PREFIX}-$day.json")
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun writeBackup(uri: Uri) {
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val cycles = history.all()
                    val json = Backup.encode(currentBackupSettings(backupIncludeKey), cycles)
                    val out = contentResolver.openOutputStream(uri, "wt") ?: error("Fichier inaccessible")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    cycles.size
                }
            }
            res.onSuccess { n ->
                Toast.makeText(this@MainActivity, "Sauvegarde enregistrée ($n cycle(s)).", Toast.LENGTH_LONG).show()
            }.onFailure { e ->
                Toast.makeText(this@MainActivity, "Sauvegarde impossible : ${e.message ?: "erreur d'écriture"}.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startBackupImport() {
        backupOpenLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
    }

    private fun readBackup(uri: Uri) {
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Fichier inaccessible")
                    Backup.decode(text)
                }
            }
            res.onSuccess { data -> confirmRestore(data) }
                .onFailure { e ->
                    val msg = (e as? BackupException)?.message
                        ?: "Fichier illisible : ce n'est pas une sauvegarde Candy Bianca."
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                }
        }
    }

    private fun confirmRestore(data: Backup.Data) {
        val s = data.settings
        val lines = ArrayList<String>()
        lines.add(if (s.ip.isEmpty()) "IP : non réglée" else "IP : ${s.ip}${if (s.port != 80) ":${s.port}" else ""}")
        lines.add("Clé machine : ${if (s.key != null) "incluse" else "non incluse (la clé actuelle est gardée)"}")
        lines.add("Surveillance : ${if (s.monitorEnabled) "activée" else "désactivée"}")
        lines.add(
            "Plage silencieuse : " +
                if (s.quietEnabled) "${QuietHours.format(s.quietStartMinutes)}–${QuietHours.format(s.quietEndMinutes)}" else "désactivée"
        )
        lines.add("Historique : ${data.cycles.size} cycle(s) (remplace les ${history.all().size} cycle(s) actuel(s))")
        val message = lines.joinToString("\n") +
            "\n\nLes réglages actuels seront remplacés. Le verrou de l'application n'est pas modifié."
        AlertDialog.Builder(this)
            .setTitle("Restaurer la sauvegarde")
            .setMessage(message)
            .setPositiveButton("Restaurer") { _, _ -> applyRestore(data) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun applyRestore(data: Backup.Data) {
        val s = data.settings
        prefs.ip = s.ip
        prefs.port = s.port
        if (s.key != null) prefs.key = s.key
        prefs.remtimeUnit = s.remtimeUnit
        prefs.monitorEnabled = s.monitorEnabled
        prefs.quietEnabled = s.quietEnabled
        prefs.quietStartMinutes = s.quietStartMinutes
        prefs.quietEndMinutes = s.quietEndMinutes
        prefs.cyclesSinceMaintenance = s.cyclesSinceMaintenance
        prefs.lastLaunch = s.lastLaunch
        prefs.lastFinishedFields = s.lastFinishedFields
        if (s.favoritesJson != null) prefs.favoritesJson = s.favoritesJson
        history.replaceAll(data.cycles)
        status = null
        cycleTotalSeconds = null
        tvSubtitle.text = "Connexion…"
        updateMonitor()
        renderAll()
        lifecycleScope.launch { refreshNow() }
        Toast.makeText(this, "Sauvegarde restaurée : ${data.cycles.size} cycle(s).", Toast.LENGTH_LONG).show()
    }

    // ------------------------------------------ partage par QR code

    private fun showQrConfigDialog() {
        val cb = CheckBox(this).apply {
            text = "Inclure la clé machine (le QR code la contiendra en clair)"
            textSize = 13f
            setTextColor(cText)
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val note = TextView(this).apply {
            text = "Scannez ce code avec l'autre téléphone via ⚙ → « Scanner un QR code ». L'historique et le verrou de l'application ne sont pas partagés."
            textSize = 13f
            setLineSpacing(dp(2).toFloat(), 1f)
            setTextColor(cMuted)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(note)
            addView(cb)
        }
        AlertDialog.Builder(this)
            .setTitle("QR code de configuration")
            .setView(box)
            .setPositiveButton("Afficher le QR code") { _, _ ->
                val settings = currentBackupSettings(cb.isChecked)
                val payload = QrConfig.encode(settings, favoritesList())
                val bmp = QrShare.bitmap(payload, dp(300))
                if (bmp == null) {
                    Toast.makeText(this, "QR code impossible : configuration trop longue.", Toast.LENGTH_LONG).show()
                } else {
                    showQrImage(bmp)
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showQrImage(bitmap: android.graphics.Bitmap) {
        val iv = android.widget.ImageView(this).apply {
            setImageBitmap(bitmap)
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = "QR code de configuration Candy Bianca. Scannez-le depuis l'autre téléphone avec Scanner un QR code."
            layoutParams = LinearLayout.LayoutParams(dp(300), dp(300))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
            addView(iv)
            addView(TextView(this@MainActivity).apply {
                text = "Sur l'autre téléphone : ⚙ → « Scanner un QR code »."
                setTextColor(cMuted)
                textSize = 12f
                setPadding(0, dp(10), 0, 0)
            })
        }
        AlertDialog.Builder(this)
            .setTitle("QR code de configuration")
            .setView(box)
            .setPositiveButton("Fermer", null)
            .show()
    }

    private fun showQrScanChooser() {
        // Pas de setMessage avec setItems : Android masque alors la liste des choix.
        val options = arrayOf(
            "Scanner en direct (aperçu caméra)",
            "Prendre une photo (puis valider avec ✓)",
            "Choisir une image (capture d'écran du QR code)",
        )
        AlertDialog.Builder(this)
            .setTitle("Scanner un QR code")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> startQrLiveScan()
                    1 -> startQrScan()
                    else -> startQrImagePick()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun startQrLiveScan() {
        try {
            qrLiveScanLauncher.launch(Intent(this, QrScanActivity::class.java))
        } catch (e: Exception) {
            Toast.makeText(this, "Scan en direct indisponible : ${e.message ?: "erreur"}.", Toast.LENGTH_LONG).show()
        }
    }

    /** Contrôle un texte de QR code, puis affiche le résumé ou un message d'erreur clair. */
    private fun handleScannedQrText(text: String) {
        runCatching { parseQrPayload(text) }
            .onSuccess { settings -> confirmQrRestore(settings) }
            .onFailure { e -> showQrError(e) }
    }

    private fun parseQrPayload(text: String): Backup.Settings {
        if (text.startsWith("http://", true) || text.startsWith("https://", true)) error("Lien web")
        return QrConfig.decode(text) ?: error("Ce QR code n'est pas une configuration Candy Bianca.")
    }

    private fun showQrError(e: Throwable) {
        val msg = when (e.message) {
            "Aucun QR code lisible" ->
                "Aucun QR code lisible sur l'image. Rapprochez-vous, évitez les reflets, puis réessayez."
            "Lien web" ->
                "Ce QR code est un lien web (par exemple pour télécharger l'application), pas une configuration Candy Bianca. Scannez-le avec l'appareil photo ou le navigateur du téléphone."
            "Ce QR code n'est pas une configuration Candy Bianca." ->
                "QR code refusé : configuration incomplète ou invalide (adresse IP manquante ou format inconnu)."
            else -> "Image ou photo illisible : réessayez."
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun startQrScan() {
        try {
            val dir = java.io.File(cacheDir, "qr").apply { mkdirs() }
            val file = java.io.File(dir, "scan.jpg")
            qrPhotoFile = file
            val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            Toast.makeText(this, "Prenez la photo du QR code, puis validez avec ✓.", Toast.LENGTH_LONG).show()
            qrScanLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(this, "Appareil photo indisponible : ${e.message ?: "erreur"}.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startQrImagePick() {
        try {
            qrImageLauncher.launch(arrayOf("image/*"))
        } catch (e: Exception) {
            Toast.makeText(this, "Sélecteur d'images indisponible : ${e.message ?: "erreur"}.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startQrImageImport(uri: Uri) {
        lifecycleScope.launch {
            val dir = java.io.File(cacheDir, "qr").apply { mkdirs() }
            val file = java.io.File(dir, "scan.jpg")
            qrPhotoFile = file
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    val input = contentResolver.openInputStream(uri) ?: error("Image illisible")
                    input.use { inp -> file.outputStream().use { out -> inp.copyTo(out) } }
                }
            }
            if (copied.isFailure) {
                cleanupQrPhoto()
                Toast.makeText(this@MainActivity, "Image illisible : réessayez.", Toast.LENGTH_LONG).show()
                return@launch
            }
            scanQrPhoto()
        }
    }

    /** Supprime la photo temporaire du scan (cache interne uniquement). */
    private fun cleanupQrPhoto() {
        runCatching { qrPhotoFile?.delete() }
        qrPhotoFile = null
    }

    private fun scanQrPhoto() {
        val file = qrPhotoFile ?: return
        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
                        var sample = 1
                        while (bounds.outWidth / sample > 2400 || bounds.outHeight / sample > 2400) sample *= 2
                        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                        val bmp = android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
                            ?: error("Photo illisible")
                        val text = try {
                            QrShare.decode(bmp) ?: error("Aucun QR code lisible")
                        } finally {
                            bmp.recycle()
                        }
                        parseQrPayload(text)
                    }
                } finally {
                    // La photo n'est plus utile une fois le QR code lu.
                    runCatching { file.delete() }
                }
            }
            if (qrPhotoFile === file) qrPhotoFile = null
            res.onSuccess { settings -> confirmQrRestore(settings) }
                .onFailure { e -> showQrError(e) }
        }
    }

    private fun confirmQrRestore(s: Backup.Settings) {
        val favCount = Favorites.load(s.favoritesJson).size
        val lines = ArrayList<String>()
        lines.add(if (s.ip.isEmpty()) "IP : non réglée" else "IP : ${s.ip}${if (s.port != 80) ":${s.port}" else ""}")
        lines.add("Clé machine : ${if (s.key != null) "incluse" else "non incluse (la clé actuelle est gardée)"}")
        lines.add("Surveillance : ${if (s.monitorEnabled) "activée" else "désactivée"}")
        lines.add(
            "Plage silencieuse : " +
                if (s.quietEnabled) "${QuietHours.format(s.quietStartMinutes)}–${QuietHours.format(s.quietEndMinutes)}" else "désactivée"
        )
        lines.add("Favoris : $favCount")
        val message = lines.joinToString("\n") +
            "\n\nLes réglages actuels seront remplacés. L'historique et le verrou de l'application ne sont pas modifiés."
        AlertDialog.Builder(this)
            .setTitle("Configuration lue par QR code")
            .setMessage(message)
            .setPositiveButton("Appliquer") { _, _ -> applyQrConfig(s) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun applyQrConfig(s: Backup.Settings) {
        prefs.ip = s.ip
        prefs.port = s.port
        if (s.key != null) prefs.key = s.key
        prefs.remtimeUnit = s.remtimeUnit
        prefs.monitorEnabled = s.monitorEnabled
        prefs.quietEnabled = s.quietEnabled
        prefs.quietStartMinutes = s.quietStartMinutes
        prefs.quietEndMinutes = s.quietEndMinutes
        prefs.cyclesSinceMaintenance = s.cyclesSinceMaintenance
        if (s.favoritesJson != null) prefs.favoritesJson = s.favoritesJson
        status = null
        cycleTotalSeconds = null
        tvSubtitle.text = "Connexion…"
        updateMonitor()
        renderAll()
        lifecycleScope.launch { refreshNow() }
        Toast.makeText(this, "Configuration appliquée par QR code.", Toast.LENGTH_LONG).show()
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setTitle("Effacer l'historique")
            .setMessage("Supprimer tous les cycles enregistrés dans l'application ?")
            .setPositiveButton("Effacer") { _, _ ->
                history.clear()
                renderHistory()
                renderHome()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
