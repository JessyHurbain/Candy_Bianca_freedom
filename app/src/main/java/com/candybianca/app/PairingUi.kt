package com.candybianca.app

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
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
import android.view.Gravity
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
 * Appairage Wi-Fi de la machine : dialogue (réseaux, mot de passe, nouvelle clé), scan Wi-Fi,
 * connexion au réseau WIFIWASHMACHINE-xxxx, envoi de la configuration et recherche de la machine.
 */
class PairingUi(
    private val activity: AppCompatActivity,
    private val prefs: Prefs,
    private val onFinished: () -> Unit,
) {
    private var running = false
    private val logLines = StringBuilder()
    private val clockFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** Vrai pendant un appairage : la lecture périodique de la machine est suspendue. */
    val isRunning: Boolean get() = running

    private data class Outcome(val ok: Boolean, val message: String)
    private class AcquiredNetwork(val network: Network, val release: () -> Unit)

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
        val permission = wifiPermission()
        if (ContextCompat.checkSelfPermission(activity, permission) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(arrayOf(permission), REQ_PERMISSION)
            return
        }
        openDialog()
    }

    /** À appeler depuis [AppCompatActivity.onRequestPermissionsResult] ; renvoie vrai si la demande est la nôtre. */
    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode != REQ_PERMISSION) return false
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            openDialog()
        } else {
            toast("Sans accès Wi-Fi, impossible de chercher les réseaux ou de se connecter à celui de la machine. Autorisez l'accès dans les réglages Android.")
        }
        return true
    }

    // ------------------------------------------------------------- dialogue

    private fun openDialog() {
        val view = activity.layoutInflater.inflate(R.layout.dialog_pairing, null)
        val etAp = view.findViewById<EditText>(R.id.etApSsid)
        val etHome = view.findViewById<EditText>(R.id.etHomeSsid)
        val etPwd = view.findViewById<EditText>(R.id.etHomePassword)
        val etKey = view.findViewById<EditText>(R.id.etEncryptKey)
        val btnScan = view.findViewById<TextView>(R.id.btnScanWifi)
        val wifiList = view.findViewById<LinearLayout>(R.id.wifiList)
        val tvFeedback = view.findViewById<TextView>(R.id.tvPairFeedback)
        val btnDetails = view.findViewById<TextView>(R.id.btnPairDetails)
        etKey.setText(Pairing.generateDeviceKey())

        btnDetails.setOnClickListener { showDetails() }

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Appairer ma machine au Wi-Fi")
            .setView(view)
            .setPositiveButton("Appairer", null)
            .setNegativeButton("Fermer", null)
            .create()

        btnScan.setOnClickListener { scanNetworks(wifiList, btnScan, etAp, etHome) }

        dialog.setOnShowListener {
            val pairButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            pairButton.setOnClickListener {
                if (running) return@setOnClickListener
                val ap = etAp.text.toString().trim()
                val home = etHome.text.toString().trim()
                val password = etPwd.text.toString()
                val newKey = etKey.text.toString().trim()

                val error = validate(ap, home, newKey)
                if (error != null) {
                    showFeedback(tvFeedback, error, ok = false)
                    return@setOnClickListener
                }
                running = true
                pairButton.isEnabled = false
                showFeedback(tvFeedback, "Connexion au réseau « $ap »… Acceptez la fenêtre Android si elle s'affiche.", ok = true)

                activity.lifecycleScope.launch {
                    val outcome = try {
                        pair(ap, home, password, newKey) { msg ->
                            activity.runOnUiThread { if (dialog.isShowing) showFeedback(tvFeedback, msg, ok = true) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Outcome(false, e.message ?: "Appairage impossible.")
                    } finally {
                        running = false
                    }
                    log("Résultat : ${outcome.message}")
                    prefs.pairingLog = logLines.toString()
                    if (dialog.isShowing) {
                        pairButton.isEnabled = true
                        showFeedback(tvFeedback, outcome.message, ok = outcome.ok)
                    } else {
                        toast(outcome.message)
                    }
                    onFinished()
                }
            }
        }
        dialog.show()
    }

    private fun validate(ap: String, home: String, key: String): String? = when {
        ap.isEmpty() -> "Indiquez le réseau de la machine (WIFIWASHMACHINE-xxxx)."
        home.isEmpty() -> "Indiquez le nom de votre Wi-Fi maison (2,4 GHz)."
        key.length != 16 -> "La nouvelle clé machine doit contenir exactement 16 caractères."
        else -> null
    }

    private fun showFeedback(tv: TextView, message: String, ok: Boolean) {
        tv.visibility = View.VISIBLE
        tv.setTextColor(color(if (ok) R.color.accent else R.color.red))
        tv.text = message
    }

    // --------------------------------------------------------- scan Wi-Fi

    @Suppress("DEPRECATION")
    private fun scanNetworks(wifiList: LinearLayout, btnScan: TextView, etAp: EditText, etHome: EditText) {
        val wifi = wifiManager()
        if (!wifi.isWifiEnabled) {
            toast("Wi-Fi désactivé : activez le Wi-Fi du téléphone.")
            return
        }
        btnScan.isEnabled = false
        btnScan.alpha = 0.5f
        wifiList.removeAllViews()
        wifiList.addView(hintRow("Recherche des réseaux Wi-Fi…"))
        try {
            wifi.startScan()
        } catch (_: Exception) {
            // Le scan peut être limité par Android : on lira quand même les derniers résultats connus.
        }
        activity.lifecycleScope.launch {
            delay(2500L)
            val results: List<ScanResult> = try {
                wifi.scanResults ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            val bySsid = LinkedHashMap<String, ScanResult>()
            for (r in results) {
                val ssid = try {
                    r.SSID ?: ""
                } catch (_: Exception) {
                    ""
                }
                if (ssid.isBlank()) continue
                if (r.frequency > 0 && r.frequency !in 2400..2500) continue
                val prev = bySsid[ssid]
                if (prev == null || r.level > prev.level) bySsid[ssid] = r
            }
            val sorted = bySsid.values.sortedWith(
                compareBy({ if (Pairing.isMachineAp(it.SSID)) 0 else 1 }, { -it.level })
            )
            wifiList.removeAllViews()
            btnScan.isEnabled = true
            btnScan.alpha = 1f
            if (sorted.isEmpty()) {
                wifiList.addView(hintRow("Aucun réseau 2,4 GHz visible. Vérifiez que la localisation est activée sur le téléphone, ou saisissez les noms à la main."))
                return@launch
            }
            for (r in sorted) {
                wifiList.addView(wifiRow(r, etAp, etHome))
            }
        }
    }

    private fun hintRow(text: String): TextView = TextView(activity).apply {
        this.text = text
        setTextColor(color(R.color.text_muted))
        textSize = 12f
        setPadding(0, dp(6), 0, dp(6))
    }

    @Suppress("DEPRECATION")
    private fun wifiRow(r: ScanResult, etAp: EditText, etHome: EditText): TextView {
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
            setOnClickListener { if (isAp) etAp.setText(ssid) else etHome.setText(ssid) }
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
        log("Nouvelle clé machine : $newKey")
        log("Charge utile : ${Pairing.buildConfigPayload(homeSsid, if (homePassword.isEmpty()) "" else "***", newKey, mode)}")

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
                    "Nouvelle clé enregistrée : $newKey\n$summary\nLecture http-read.json : OK (${detail.ifEmpty { "machine en ligne" }})",
            )
        } else {
            log("Vérification par lecture http-read.json avec la nouvelle clé : impossible, machine non trouvée sur le réseau local.")
            Outcome(
                true,
                "✓ Configuration acceptée par la machine, mais appairage pas encore vérifié : machine non trouvée sur le réseau.\n" +
                    "Nouvelle clé enregistrée : $newKey\n$summary\n\n" +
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
            log("Recherche ${attempt + 1}/3 sur le réseau local après ${wait / 1000} s — sous-réseaux : ${if (prefixes.isEmpty()) "aucun" else prefixes.joinToString(", ")}")
            val started = System.currentTimeMillis()
            val res = withContext(Dispatchers.IO) {
                runCatching { LanScanner.findMachine(key, 80, 700) }.getOrDefault(emptyList())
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

    private fun wifiPermission(): String = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.NEARBY_WIFI_DEVICES
    } else {
        Manifest.permission.ACCESS_FINE_LOCATION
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
    }
}
