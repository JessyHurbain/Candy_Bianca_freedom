package com.candybianca.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.provider.Settings
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.Inet4Address
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Assistant d'appairage Wi-Fi en 5 étapes : préparation de la machine, réseau WIFIWASHMACHINE-xxxx,
 * Wi-Fi maison 2,4 GHz (alerte 5 GHz), scan du réseau local et de la passerelle, nouvelle clé.
 * L'appairage lui-même (connexion au réseau machine, envoi de la configuration, recherche) est inchangé.
 */
class PairingUi(
    private val activity: AppCompatActivity,
    private val prefs: Prefs,
    private val onFinished: () -> Unit,
) {
    private var running = false
    private var pendingShow = false
    private var locationDialogShowing = false
    private val logLines = StringBuilder()
    private val clockFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** Vrai pendant un appairage : la lecture périodique de la machine est suspendue. */
    val isRunning: Boolean get() = running

    private data class Outcome(val ok: Boolean, val message: String)
    private class AcquiredNetwork(val network: Network, val release: () -> Unit)
    private data class ScanData(val networks24: List<ScanResult>, val ssids24: Set<String>, val ssids5: Set<String>)

    private fun log(message: String) {
        logLines.append(clockFormat.format(Date())).append("  ").append(message).append('\n')
    }

    /** Écran « Détails » : journal du dernier appairage, avec un bouton pour le copier. */
    fun showDetails() {
        val text = prefs.pairingLog?.takeIf { it.isNotBlank() } ?: "Aucun appairage enregistré pour l'instant."
        val tv = TextView(activity).apply {
            this.text = text
            textSize = 11f
            setTextColor(color(R.color.text))
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val scroll = ScrollView(activity).apply { addView(tv) }
        AlertDialog.Builder(activity)
            .setTitle("Détails de l'appairage")
            .setView(scroll)
            .setPositiveButton("Copier") { _, _ ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Journal d'appairage Candy Bianca", tv.text.toString()))
                toast("Journal copié dans le presse-papiers.")
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    fun show() {
        if (running) {
            toast("Appairage déjà en cours…")
            return
        }
        pendingShow = true
        if (!permissionsGranted()) {
            activity.requestPermissions(requiredPermissions().toTypedArray(), REQ_PERMISSION)
            return
        }
        // Android exige aussi la localisation activée pour lister les réseaux Wi-Fi.
        if (!locationEnabled()) {
            showLocationDialog()
            return
        }
        pendingShow = false
        openDialog()
    }

    /** À appeler depuis [AppCompatActivity.onResume] : ouvre l'assistant si la localisation vient d'être activée. */
    fun onResume() {
        if (!pendingShow || running || locationDialogShowing) return
        if (!permissionsGranted()) return
        if (!locationEnabled()) return
        pendingShow = false
        openDialog()
    }

    /** À appeler depuis [AppCompatActivity.onRequestPermissionsResult] ; renvoie vrai si la demande est la nôtre. */
    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQ_PERMISSION) return false
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            show()
        } else {
            pendingShow = false
            toast("Sans accès Wi-Fi et localisation, impossible de chercher les réseaux ou de se connecter à celui de la machine. Autorisez-les dans les réglages Android.")
        }
        return true
    }

    private fun locationEnabled(): Boolean = try {
        val lm = activity.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            Settings.Secure.getInt(
                activity.contentResolver,
                Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF,
            ) != Settings.Secure.LOCATION_MODE_OFF
        }
    } catch (_: Exception) {
        true
    }

    private fun showLocationDialog() {
        if (locationDialogShowing) return
        locationDialogShowing = true
        AlertDialog.Builder(activity)
            .setTitle("Localisation désactivée")
            .setMessage(
                "Android exige la localisation pour chercher les réseaux Wi-Fi et lire le nom du Wi-Fi actuel.\n\n" +
                    "Activez « Localisation » dans les paramètres du téléphone. En revenant ici, l'assistant d'appairage s'ouvrira tout seul."
            )
            .setPositiveButton("Ouvrir la localisation") { _, _ ->
                locationDialogShowing = false
                try {
                    activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (_: Exception) {
                    toast("Ouvrez les paramètres du téléphone puis activez la localisation.")
                }
            }
            .setNegativeButton("Annuler") { _, _ ->
                pendingShow = false
                locationDialogShowing = false
            }
            .setOnCancelListener {
                pendingShow = false
                locationDialogShowing = false
            }
            .show()
    }

    // ------------------------------------------------------------- assistant

    private fun openDialog() {
        val view = activity.layoutInflater.inflate(R.layout.dialog_pairing, null)
        val tvStep = view.findViewById<TextView>(R.id.tvWizardStep)
        val tvTitle = view.findViewById<TextView>(R.id.tvWizardTitle)
        val stepPrepare = view.findViewById<View>(R.id.stepPrepare)
        val stepAp = view.findViewById<View>(R.id.stepAp)
        val stepHome = view.findViewById<View>(R.id.stepHome)
        val stepGateway = view.findViewById<View>(R.id.stepGateway)
        val stepKey = view.findViewById<View>(R.id.stepKey)
        val scanArea = view.findViewById<View>(R.id.scanArea)
        val btnScan = view.findViewById<TextView>(R.id.btnScanWifi)
        val tvScanStatus = view.findViewById<TextView>(R.id.tvScanStatus)
        val wifiList = view.findViewById<LinearLayout>(R.id.wifiList)
        val etAp = view.findViewById<EditText>(R.id.etApSsid)
        val apHelpBox = view.findViewById<View>(R.id.apHelpBox)
        val tvApHelp = view.findViewById<TextView>(R.id.tvApHelp)
        val btnApRetry = view.findViewById<TextView>(R.id.btnApRetry)
        val etHome = view.findViewById<EditText>(R.id.etHomeSsid)
        val etPwd = view.findViewById<EditText>(R.id.etHomePassword)
        val btnUseCurrent = view.findViewById<TextView>(R.id.btnUseCurrentWifi)
        val tvBand = view.findViewById<TextView>(R.id.tvBandWarning)
        val tvGatewayInfo = view.findViewById<TextView>(R.id.tvGatewayInfo)
        val btnScanGateway = view.findViewById<TextView>(R.id.btnScanGateway)
        val tvGatewayResult = view.findViewById<TextView>(R.id.tvGatewayResult)
        val etKey = view.findViewById<EditText>(R.id.etEncryptKey)
        val tvKeyInfo = view.findViewById<TextView>(R.id.tvKeyInfo)
        val btnBack = view.findViewById<TextView>(R.id.btnWizardBack)
        val tvFeedback = view.findViewById<TextView>(R.id.tvPairFeedback)
        val btnDetails = view.findViewById<TextView>(R.id.btnPairDetails)

        etKey.setText(Pairing.generateDeviceKey())
        tvApHelp.text = PairingAssistant.missingApHelp()

        var step = 1
        var pairingDone = false
        var scanning = false
        var scanDone = false
        var scan24: Set<String> = emptySet()
        var scan5: Set<String> = emptySet()

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Assistant d'appairage Wi-Fi")
            .setView(view)
            .setPositiveButton("Suivant", null)
            .setNegativeButton("Fermer", null)
            .create()

        fun feedback(message: String, ok: Boolean) {
            tvFeedback.visibility = View.VISIBLE
            tvFeedback.setTextColor(color(if (ok) R.color.accent else R.color.red))
            tvFeedback.text = message
        }

        fun clearFeedback() {
            tvFeedback.visibility = View.GONE
        }

        fun updateBandWarning() {
            val advice = PairingAssistant.bandAdvice(
                etHome.text.toString(),
                scan24,
                scan5,
                connectedWifiInfo().first,
                connectedWifiInfo().second,
            )
            if (advice == null) {
                tvBand.visibility = View.GONE
                return
            }
            tvBand.visibility = View.VISIBLE
            tvBand.text = advice.message
            tvBand.setTextColor(
                color(
                    when (advice.level) {
                        PairingAssistant.BandLevel.ONLY_5 -> R.color.red
                        PairingAssistant.BandLevel.OK_24, PairingAssistant.BandLevel.DUAL_BAND -> R.color.green
                        PairingAssistant.BandLevel.NOT_SEEN_24 -> R.color.amber
                    }
                )
            )
        }

        fun updateApHelp() {
            val found = scan24.any { Pairing.isMachineAp(it) } || Pairing.isMachineAp(etAp.text.toString())
            apHelpBox.visibility = if (step == 2 && scanDone && !found) View.VISIBLE else View.GONE
        }

        fun runWifiScan() {
            if (scanning) return
            if (!wifiManager().isWifiEnabled) {
                tvScanStatus.visibility = View.VISIBLE
                tvScanStatus.text = "Wi-Fi désactivé : activez le Wi-Fi du téléphone puis réessayez."
                wifiList.removeAllViews()
                return
            }
            if (!locationEnabled()) {
                scanDone = false
                tvScanStatus.visibility = View.VISIBLE
                tvScanStatus.text = "Localisation Android désactivée : Android cache la liste des réseaux Wi-Fi. Activez la localisation puis réessayez (ou saisissez le nom du réseau à la main)."
                wifiList.removeAllViews()
                wifiList.addView(TextView(activity).apply {
                    text = "Ouvrir les paramètres de localisation"
                    setTextColor(color(R.color.accent))
                    textSize = 13f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = android.view.Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_button_blue)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        try {
                            activity.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        } catch (_: Exception) {
                            toast("Ouvrez les paramètres du téléphone puis activez la localisation.")
                        }
                    }
                })
                return
            }
            scanning = true
            btnScan.isEnabled = false
            btnScan.alpha = 0.5f
            tvScanStatus.visibility = View.VISIBLE
            tvScanStatus.text = "Recherche des réseaux Wi-Fi…"
            wifiList.removeAllViews()
            activity.lifecycleScope.launch {
                val data = try {
                    scanWifiNetworks()
                } catch (_: Exception) {
                    ScanData(emptyList(), emptySet(), emptySet())
                }
                scanning = false
                scanDone = true
                scan24 = data.ssids24
                scan5 = data.ssids5
                btnScan.isEnabled = true
                btnScan.alpha = 1f
                wifiList.removeAllViews()
                tvScanStatus.text = if (data.networks24.isEmpty()) {
                    "Aucun réseau 2,4 GHz visible. Activez la localisation et le Wi-Fi du téléphone, puis réessayez — ou saisissez les noms à la main."
                } else {
                    "Réseaux 2,4 GHz trouvés : ${data.networks24.size}. Touchez le réseau de la machine (WIFIWASHMACHINE-xxxx), puis votre Wi-Fi maison."
                }
                for (r in data.networks24) {
                    wifiList.addView(wifiRow(r, etAp, etHome) {
                        updateBandWarning()
                        updateApHelp()
                    })
                }
                updateApHelp()
                updateBandWarning()
            }
        }

        fun refreshGatewayInfo() {
            val info = activeNetworkInfo()
            val ssid = connectedWifiInfo().first
            tvGatewayInfo.text = listOf(
                "Wi-Fi du téléphone : ${ssid?.let { "« $it »" } ?: "non connecté ou nom illisible"}",
                "IP du téléphone : ${info.first ?: "inconnue"}",
                "Passerelle (box) : ${info.second ?: "inconnue"}",
            ).joinToString("\n")
        }

        fun updateKeyInfo() {
            val ap = etAp.text.toString().trim()
            val home = etHome.text.toString().trim()
            val lines = ArrayList<String>()
            lines.add("Réseau machine : $ap")
            lines.add("Wi-Fi maison : $home")
            val advice = PairingAssistant.bandAdvice(home, scan24, scan5, connectedWifiInfo().first, connectedWifiInfo().second)
            if (advice != null && advice.isWarning) lines.add("⚠ " + advice.message)
            tvKeyInfo.text = lines.joinToString("\n")
        }

        fun renderStep() {
            tvStep.text = "Étape $step sur 5"
            tvTitle.text = when (step) {
                1 -> "Préparer la machine"
                2 -> "Réseau de la machine"
                3 -> "Votre Wi-Fi maison (2,4 GHz)"
                4 -> "Réseau local et passerelle"
                else -> "Appairer la machine"
            }
            stepPrepare.visibility = if (step == 1) View.VISIBLE else View.GONE
            stepAp.visibility = if (step == 2) View.VISIBLE else View.GONE
            stepHome.visibility = if (step == 3) View.VISIBLE else View.GONE
            stepGateway.visibility = if (step == 4) View.VISIBLE else View.GONE
            stepKey.visibility = if (step == 5) View.VISIBLE else View.GONE
            scanArea.visibility = if (step == 2 || step == 3) View.VISIBLE else View.GONE
            btnBack.visibility = if (step > 1) View.VISIBLE else View.GONE
            apHelpBox.visibility = View.GONE
            clearFeedback()
            if (!pairingDone) dialog.getButton(AlertDialog.BUTTON_POSITIVE).text = if (step == 5) "Appairer" else "Suivant"
            when (step) {
                2 -> {
                    updateApHelp()
                    if (!scanDone) runWifiScan() else updateBandWarning()
                }
                3 -> {
                    updateApHelp()
                    updateBandWarning()
                }
                4 -> refreshGatewayInfo()
                5 -> updateKeyInfo()
            }
        }

        dialog.setOnShowListener {
            val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

            btnDetails.setOnClickListener { showDetails() }
            btnScan.setOnClickListener { runWifiScan() }
            btnApRetry.setOnClickListener { runWifiScan() }

            btnBack.setOnClickListener {
                if (running) return@setOnClickListener
                if (step > 1) {
                    step--
                    renderStep()
                }
            }

            etAp.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    updateApHelp()
                }
            })
            etHome.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    updateBandWarning()
                }
            })

            btnUseCurrent.setOnClickListener {
                val ssid = connectedWifiInfo().first
                if (ssid == null) {
                    feedback("Impossible de lire le Wi-Fi actuel du téléphone. Autorisez la localisation et les appareils à proximité, puis réessayez.", false)
                } else {
                    etHome.setText(ssid)
                    updateBandWarning()
                    feedback("Wi-Fi actuel repris : « $ssid ». Saisissez son mot de passe (vide s'il est ouvert).", true)
                }
            }

            btnScanGateway.setOnClickListener {
                if (running) return@setOnClickListener
                val gateway = activeNetworkInfo().second
                val prefix = PairingAssistant.prefixOf(gateway)
                val key = prefs.key.ifEmpty { etKey.text.toString().trim() }
                tvGatewayResult.visibility = View.VISIBLE
                tvGatewayResult.setTextColor(color(R.color.text_muted))
                tvGatewayResult.text = "Recherche sur le réseau local" + (if (gateway != null) " et la passerelle $gateway" else "") + "…"
                btnScanGateway.isEnabled = false
                activity.lifecycleScope.launch {
                    val res = withContext(Dispatchers.IO) {
                        runCatching {
                            LanScanner.findMachine(key, 80, 700, extraPrefixes = listOfNotNull(prefix))
                        }.getOrDefault(emptyList())
                    }
                    btnScanGateway.isEnabled = true
                    if (res.isEmpty()) {
                        tvGatewayResult.setTextColor(color(R.color.amber))
                        tvGatewayResult.text = "Aucune machine Simply-Fi trouvée" +
                            (if (gateway != null) " (passerelle $gateway et réseau $prefix.x testés)" else "") +
                            ". C'est normal si la machine est en mode appairage : elle n'est pas encore sur votre Wi-Fi."
                    } else {
                        val f = res.first()
                        tvGatewayResult.setTextColor(color(R.color.green))
                        tvGatewayResult.text = "Machine trouvée à ${f.ip} (${f.status.programLabel ?: f.status.stateLabel}). " +
                            "Si elle est déjà appairée, vous pouvez fermer cet assistant et l'utiliser."
                    }
                    log("Scan réseau local${if (gateway != null) " et passerelle $gateway" else ""} : ${res.size} machine(s) trouvée(s).")
                }
            }

            fun startPairing() {
                val ap = etAp.text.toString().trim()
                val home = etHome.text.toString().trim()
                val password = etPwd.text.toString()
                val newKey = etKey.text.toString().trim()

                val error = validate(ap, home, newKey)
                if (error != null) {
                    feedback(error, false)
                    return
                }
                val advice = PairingAssistant.bandAdvice(home, scan24, scan5, connectedWifiInfo().first, connectedWifiInfo().second)
                if (advice != null && advice.isWarning) {
                    feedback(advice.message, false)
                }
                running = true
                pairingActive = true
                positive.isEnabled = false
                btnBack.isEnabled = false
                feedback("Connexion au réseau « $ap »… Acceptez la fenêtre Android si elle s'affiche.", true)

                activity.lifecycleScope.launch {
                    val outcome = try {
                        pair(ap, home, password, newKey) { msg ->
                            activity.runOnUiThread { if (dialog.isShowing) feedback(msg, true) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Outcome(false, e.message ?: "Appairage impossible.")
                    } finally {
                        running = false
                        PairingUi.pairingActive = false
                    }
                    log("Résultat : ${outcome.message}")
                    prefs.pairingLog = logLines.toString()
                    if (dialog.isShowing) {
                        pairingDone = true
                        positive.isEnabled = true
                        positive.text = "Fermer"
                        btnBack.isEnabled = true
                        feedback(outcome.message, outcome.ok)
                    } else {
                        toast(outcome.message)
                    }
                    onFinished()
                }
            }

            positive.setOnClickListener {
                if (running) return@setOnClickListener
                if (pairingDone) {
                    dialog.dismiss()
                    return@setOnClickListener
                }
                when (step) {
                    1 -> {
                        step = 2
                        renderStep()
                    }
                    2 -> {
                        val ap = etAp.text.toString().trim()
                        when {
                            ap.isEmpty() -> {
                                feedback("Indiquez le réseau de la machine (WIFIWASHMACHINE-xxxx). Touchez « Rechercher les réseaux Wi-Fi » si besoin.", false)
                                updateApHelp()
                            }
                            !Pairing.isMachineAp(ap) -> {
                                feedback("Le réseau de la machine commence par WIFIWASHMACHINE- (ex. WIFIWASHMACHINE-abcd).", false)
                            }
                            else -> {
                                step = 3
                                renderStep()
                            }
                        }
                    }
                    3 -> {
                        val home = etHome.text.toString().trim()
                        if (home.isEmpty()) {
                            feedback("Indiquez le nom de votre Wi-Fi maison (2,4 GHz).", false)
                        } else {
                            updateBandWarning()
                            step = 4
                            renderStep()
                        }
                    }
                    4 -> {
                        step = 5
                        renderStep()
                    }
                    else -> startPairing()
                }
            }
            renderStep()
        }
        dialog.show()
    }

    private fun validate(ap: String, home: String, key: String): String? = when {
        ap.isEmpty() -> "Indiquez le réseau de la machine (WIFIWASHMACHINE-xxxx)."
        !Pairing.isMachineAp(ap) -> "Le réseau de la machine commence par WIFIWASHMACHINE-."
        home.isEmpty() -> "Indiquez le nom de votre Wi-Fi maison (2,4 GHz)."
        key.length != 16 -> "La nouvelle clé machine doit contenir exactement 16 caractères."
        else -> null
    }

    // --------------------------------------------------------- scan Wi-Fi

    @Suppress("DEPRECATION")
    private suspend fun scanWifiNetworks(): ScanData {
        val wifi = wifiManager()
        try {
            wifi.startScan()
        } catch (_: Exception) {
            // Le scan peut être limité par Android : on lira quand même les derniers résultats connus.
        }
        delay(2500L)
        val results: List<ScanResult> = try {
            wifi.scanResults ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val by24 = LinkedHashMap<String, ScanResult>()
        val ssids5 = HashSet<String>()
        for (r in results) {
            val ssid = try {
                r.SSID ?: ""
            } catch (_: Exception) {
                ""
            }
            if (ssid.isBlank()) continue
            when {
                r.frequency in 2400..2500 -> {
                    val prev = by24[ssid]
                    if (prev == null || r.level > prev.level) by24[ssid] = r
                }
                r.frequency in 4900..5900 -> ssids5.add(ssid)
            }
        }
        val sorted = by24.values.sortedWith(
            compareBy({ if (Pairing.isMachineAp(it.SSID)) 0 else 1 }, { -it.level })
        )
        return ScanData(sorted, by24.keys.toSet(), ssids5)
    }

    @Suppress("DEPRECATION")
    private fun wifiRow(r: ScanResult, etAp: EditText, etHome: EditText, onChanged: () -> Unit): TextView {
        val ssid = r.SSID
        val isAp = Pairing.isMachineAp(ssid)
        val signal = WifiManager.calculateSignalLevel(r.level, 100)
        return TextView(activity).apply {
            text = if (isAp) "📡 $ssid  ·  réseau machine" else "$ssid  ·  $signal %"
            setTextColor(color(if (isAp) R.color.accent else R.color.text))
            textSize = 13f
            if (isAp) setTypeface(null, android.graphics.Typeface.BOLD)
            setBackgroundResource(if (isAp) R.drawable.bg_chip_selected else R.drawable.bg_card_inner)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
            setOnClickListener {
                if (isAp) etAp.setText(ssid) else etHome.setText(ssid)
                onChanged()
            }
        }
    }

    // --------------------------------------------------------- appairage

    private suspend fun pair(
        apSsid: String,
        homeSsid: String,
        homePassword: String,
        newKey: String,
        progress: (String) -> Unit,
    ): Outcome {
        logLines.setLength(0)
        val mode = if (homePassword.isEmpty()) "0" else "3"
        val bootstrap = Pairing.bootstrapKeys(apSsid)
        log("Appairage démarré — Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        log("Réseau machine : « $apSsid » (${bootstrap.size} clé(s) d'amorçage possible(s))")
        log("Wi-Fi maison : « $homeSsid », mot de passe : ${if (homePassword.isEmpty()) "vide (réseau ouvert)" else "${homePassword.length} caractère(s)"}")
        log("Nouvelle clé machine : ${"*".repeat(newKey.length)}")
        log("Charge utile : ${Pairing.buildConfigPayload(homeSsid, if (homePassword.isEmpty()) "" else "***", "***", mode)}")

        if (!wifiManager().isWifiEnabled) {
            return Outcome(false, "Wi-Fi désactivé : activez le Wi-Fi du téléphone puis réessayez.")
        }
        val acquired = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                log("Connexion au réseau machine via la demande système Android 10+ (délai max ${CONNECT_TIMEOUT_MS / 1000} s)…")
                acquireWithSpecifier(apSsid)
            } else {
                log("Connexion au réseau machine via l'ancienne API Wi-Fi (Android 8/9, délai max ${CONNECT_TIMEOUT_MS / 1000} s)…")
                acquireLegacy(apSsid)
            }
        } catch (e: Exception) {
            log("Échec de connexion au réseau machine : ${e.message ?: e.javaClass.simpleName}")
            return Outcome(false, e.message ?: "Connexion au réseau de la machine impossible.")
        }
        log("Connecté au réseau machine.")

        var config: ConfigAttemptResult? = null
        try {
            progress("Connecté au réseau « $apSsid ». Envoi de la configuration…")
            withContext(Dispatchers.IO) {
                Thread.sleep(SETTLE_MS)
                val gateways = gatewaysOf(acquired.network)
                log("Passerelle du réseau machine : ${if (gateways.isEmpty()) "aucune" else gateways.joinToString(", ")}")
                val payload = Pairing.buildConfigPayload(homeSsid, homePassword, newKey, mode)
                val hosts = (gateways + Pairing.AP_HOSTS).distinct()
                config = Pairing.sendConfig(hosts, payload, bootstrap, 4000, log = { log(it) })
            }
        } finally {
            acquired.release()
            log("Réseau machine libéré.")
        }

        val cfg = config ?: return Outcome(false, "Aucune réponse de la machine pendant l'appairage.")
        if (!cfg.ok) {
            val tail = cfg.attempts.takeLast(3).joinToString("\n")
            return Outcome(false, cfg.message + if (tail.isEmpty()) "" else "\n$tail")
        }
        log("Configuration acceptée (mode ${cfg.mode ?: "?"}, ${if (cfg.accepted) "la machine a répondu SUCCESS" else "pas de SUCCESS dans la réponse"}).")

        prefs.key = newKey
        progress("Configuration acceptée. Vérification de la machine avec la nouvelle clé…")
        val found = findMachineWithRetries(newKey)
        val summary = if (cfg.accepted) "La machine a confirmé l'appairage." else "La machine a répondu ; vérifiez la connexion."
        return if (found != null) {
            val st = found.status
            val detail = listOfNotNull(
                st.programLabel,
                st.stateLabel.takeIf { it.isNotBlank() },
                st.remainingSeconds?.let { "reste ${it} s" },
            ).joinToString(", ")
            log("Vérification par lecture http-read.json avec la nouvelle clé : OK à ${found.ip} (${detail.ifEmpty { "champs machine décodés" }}, ${found.latencyMs} ms).")
            prefs.ip = found.ip
            prefs.port = 80
            Outcome(
                true,
                "✓ Appairage vérifié : la machine ${found.ip} répond avec la nouvelle clé.\n" +
                    "Nouvelle clé enregistrée (masquée ; touchez « Afficher » dans ⚙ pour la voir).\n$summary\n" +
                    "Lecture http-read.json : OK (${detail.ifEmpty { "machine en ligne" }})",
            )
        } else {
            log("Vérification par lecture http-read.json avec la nouvelle clé : impossible, machine non trouvée sur le réseau local.")
            Outcome(
                true,
                "✓ Configuration acceptée par la machine, mais appairage pas encore vérifié : machine non trouvée sur le réseau.\n" +
                    "Nouvelle clé enregistrée (masquée ; touchez « Afficher » dans ⚙ pour la voir).\n$summary\n\n" +
                    "Attendez 20 s, vérifiez que le téléphone est sur le Wi-Fi de la maison, puis utilisez « Appairer ma machine au Wi-Fi » ou " +
                    "« Rechercher la machine sur le réseau » dans ⚙. Consultez « Détails du dernier appairage » pour le journal.",
            )
        }
    }

    /** Après l'appairage : attend que le téléphone revienne sur le Wi-Fi maison, puis cherche la machine. */
    private suspend fun findMachineWithRetries(key: String): LanScanner.Found? {
        repeat(3) { attempt ->
            val wait = if (attempt == 0) 3000L else 4000L
            delay(wait)
            val prefixes = withContext(Dispatchers.IO) {
                runCatching { LanScanner.localSubnetPrefixes() }.getOrDefault(emptyList())
            }
            val gateway = withContext(Dispatchers.IO) {
                runCatching { activeNetworkInfo().second }.getOrNull()
            }
            val gatewayPrefix = PairingAssistant.prefixOf(gateway)
            log(
                "Recherche ${attempt + 1}/3 sur le réseau local après ${wait / 1000} s — sous-réseaux : " +
                    "${if (prefixes.isEmpty()) "aucun" else prefixes.joinToString(", ")}" +
                    " ; passerelle : ${gateway ?: "inconnue"}"
            )
            val started = System.currentTimeMillis()
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    LanScanner.findMachine(key, 80, 700, extraPrefixes = listOfNotNull(gatewayPrefix))
                }.getOrDefault(emptyList())
            }
            val elapsed = System.currentTimeMillis() - started
            if (res.isEmpty()) {
                log("Recherche ${attempt + 1}/3 : aucune machine ne répond à http-read.json avec la nouvelle clé ($elapsed ms)")
            } else {
                log("Recherche ${attempt + 1}/3 : machine trouvée à ${res.first().ip} ($elapsed ms)")
                return res.first()
            }
        }
        return null
    }

    /** Android 10+ : demande de connexion au point d'accès via le dialogue système. */
    private suspend fun acquireWithSpecifier(ssid: String): AcquiredNetwork {
        val cm = connectivity()
        return suspendCancellableCoroutine { cont ->
            var finished = false
            lateinit var callback: ConnectivityManager.NetworkCallback

            fun release() {
                try {
                    cm.bindProcessToNetwork(null)
                } catch (_: Exception) {
                }
                try {
                    cm.unregisterNetworkCallback(callback)
                } catch (_: Exception) {
                }
            }

            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(WifiNetworkSpecifier.Builder().setSsid(ssid).build())
                .build()

            callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (finished) return
                    finished = true
                    if (!cont.isActive) return
                    log("Réseau système obtenu : $network")
                    // Tout le trafic de l'application passe par le réseau de la machine pendant l'envoi.
                    try {
                        cm.bindProcessToNetwork(network)
                    } catch (_: Exception) {
                    }
                    cont.resume(AcquiredNetwork(network) { release() })
                }

                override fun onUnavailable() {
                    if (finished) return
                    finished = true
                    log("Le système n'a pas pu se connecter au réseau (onUnavailable).")
                    try {
                        cm.unregisterNetworkCallback(this)
                    } catch (_: Exception) {
                    }
                    if (cont.isActive) {
                        cont.resumeWithException(
                            IOException("Connexion au réseau « $ssid » refusée ou impossible. Vérifiez que le mode appairage est actif.")
                        )
                    }
                }
            }
            cont.invokeOnCancellation {
                finished = true
                try {
                    cm.unregisterNetworkCallback(callback)
                } catch (_: Exception) {
                }
            }
            try {
                cm.requestNetwork(request, callback, CONNECT_TIMEOUT_MS)
            } catch (e: Exception) {
                log("Demande réseau refusée par le système : ${e.message ?: e.javaClass.simpleName}")
                if (!finished) {
                    finished = true
                    try {
                        cm.unregisterNetworkCallback(callback)
                    } catch (_: Exception) {
                    }
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }
    }

    /** Android 8 et 9 : ancienne API WifiManager (le réseau ajouté est retiré dans tous les cas). */
    @Suppress("DEPRECATION")
    private suspend fun acquireLegacy(ssid: String): AcquiredNetwork {
        val cm = connectivity()
        val wifi = wifiManager()
        return suspendCancellableCoroutine { cont ->
            val config = WifiConfiguration().apply {
                SSID = "\"$ssid\""
                allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
            }
            val netId = try {
                wifi.addNetwork(config)
            } catch (e: SecurityException) {
                log("Ajout du réseau refusé : ${e.message ?: "accès Wi-Fi refusé"}")
                if (cont.isActive) cont.resumeWithException(e)
                return@suspendCancellableCoroutine
            }
            if (netId == -1) {
                log("Le système a refusé d'ajouter le réseau (identifiant -1).")
                if (cont.isActive) cont.resumeWithException(IOException("Impossible d'ajouter le réseau « $ssid »."))
                return@suspendCancellableCoroutine
            }
            log("Réseau ajouté sous l'identifiant $netId.")

            var finished = false
            val handler = Handler(Looper.getMainLooper())
            val started = System.currentTimeMillis()

            fun cleanup() {
                handler.removeCallbacksAndMessages(null)
                try {
                    wifi.removeNetwork(netId)
                    wifi.reconnect()
                } catch (_: Exception) {
                }
            }

            fun fail(message: String) {
                if (finished) return
                finished = true
                log("Échec (ancienne API Wi-Fi) : $message")
                cleanup()
                if (cont.isActive) cont.resumeWithException(IOException(message))
            }

            fun poll() {
                if (finished) return
                val current = try {
                    wifi.connectionInfo?.ssid?.trim('"') ?: ""
                } catch (_: SecurityException) {
                    ""
                }
                val network = cm.activeNetwork
                if (current == ssid && network != null) {
                    finished = true
                    handler.removeCallbacksAndMessages(null)
                    log("Réseau système obtenu : $network")
                    cont.resume(AcquiredNetwork(network) { cleanup() })
                    return
                }
                if (System.currentTimeMillis() - started > CONNECT_TIMEOUT_MS || !wifi.isWifiEnabled) {
                    fail("Connexion au réseau « $ssid » impossible (délai dépassé).")
                    return
                }
                handler.postDelayed({ poll() }, 500L)
            }

            try {
                wifi.disconnect()
                wifi.enableNetwork(netId, true)
            } catch (e: SecurityException) {
                fail(e.message ?: "Accès Wi-Fi refusé.")
                return@suspendCancellableCoroutine
            }
            handler.postDelayed({ poll() }, 500L)
            cont.invokeOnCancellation {
                finished = true
                cleanup()
            }
        }
    }

    private fun gatewaysOf(network: Network): List<String> {
        val out = ArrayList<String>()
        try {
            val lp = connectivity().getLinkProperties(network) ?: return emptyList()
            for (route in lp.routes) {
                if (route.isDefaultRoute) {
                    (route.gateway as? Inet4Address)?.hostAddress?.let { out.add(it) }
                }
            }
        } catch (_: Exception) {
        }
        return out.distinct()
    }

    // ------------------------------------------------------------- outils

    /** SSID et fréquence (MHz) du Wi-Fi actuellement utilisé par le téléphone. */
    @Suppress("DEPRECATION")
    private fun connectedWifiInfo(): Pair<String?, Int> {
        return try {
            val ci = wifiManager().connectionInfo
            val ssid = ci?.ssid?.trim('"')?.takeIf { it.isNotBlank() && !it.contains("unknown", ignoreCase = true) }
            ssid to (ci?.frequency ?: 0)
        } catch (_: Exception) {
            null to 0
        }
    }

    /** Adresse IPv4 et passerelle du réseau actif du téléphone, si connus. */
    private fun activeNetworkInfo(): Pair<String?, String?> {
        return try {
            val cm = connectivity()
            val network = cm.activeNetwork ?: return null to null
            val lp = cm.getLinkProperties(network) ?: return null to null
            var ip: String? = null
            for (la in lp.linkAddresses) {
                val a = la.address
                if (a is Inet4Address && !a.isLoopbackAddress) {
                    ip = a.hostAddress
                    break
                }
            }
            var gateway: String? = null
            for (route in lp.routes) {
                if (route.isDefaultRoute) {
                    val gw = (route.gateway as? Inet4Address)?.hostAddress
                    if (gw != null) {
                        gateway = gw
                        break
                    }
                }
            }
            ip to gateway
        } catch (_: Exception) {
            null to null
        }
    }

    /**
     * Android 13+ demande « Appareils à proximité » ; la localisation reste utile car certaines ROM
     * (dont Android 14 ici) bloquent encore le scan Wi-Fi sans autorisation de localisation.
     */
    private fun requiredPermissions(): List<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    private fun permissionsGranted(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(activity, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun wifiManager(): WifiManager =
        activity.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private fun connectivity(): ConnectivityManager =
        activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun color(res: Int): Int = ContextCompat.getColor(activity, res)

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density).toInt()

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    companion object {
        private const val REQ_PERMISSION = 4201
        private const val CONNECT_TIMEOUT_MS = 45000
        private const val SETTLE_MS = 800L

        /** Vrai pendant un appairage : le service de surveillance n'interroge pas la machine. */
        @Volatile
        var pairingActive: Boolean = false
    }
}
