package com.rt.galeriebrowser

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat

class SettingsActivity : ComponentActivity() {
    private lateinit var prefs: Prefs
    private lateinit var store: Store
    private lateinit var box: LinearLayout

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast("Notifications refusées par Android : activez-les dans les autorisations de l'application.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        store = Store(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)

        val header = LinearLayout(this)
        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        header.setPadding(dp(8), dp(4), dp(12), dp(4))
        val back = TextView(this)
        back.text = "←"
        back.textSize = 24f
        back.gravity = Gravity.CENTER
        back.setTextColor(0xFF3C4043.toInt())
        back.setOnClickListener { finish() }
        header.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        val title = TextView(this)
        title.text = "Paramètres"
        title.textSize = 20f
        title.setTypeface(Typeface.DEFAULT_BOLD)
        title.setTextColor(0xFF202124.toInt())
        header.addView(title)
        root.addView(header)

        val scroll = ScrollView(this)
        box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        scroll.addView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        build()
    }

    private fun build() {
        section("Caméra et galerie")
        switchRow(
            "Remplacer la caméra par la galerie",
            "Quand un site demande une photo (champ fichier image, avec ou sans « capture »), la galerie s'ouvre à la place de l'appareil photo. La caméra en direct (visioconférence) et la vidéo ne sont pas modifiées. Désactivé : comportement normal.",
            prefs.replaceCamera
        ) { prefs.replaceCamera = it }
        choiceRow(
            "Sélecteur de photos",
            arrayOf(
                "Documents Android (ACTION_OPEN_DOCUMENT)",
                "Applications de galerie (ACTION_GET_CONTENT)",
                "Sélecteur de photos Android 13+"
            ),
            { prefs.pickerMode },
            { prefs.pickerMode = it }
        )

        section("Autorisations des sites")
        switchRow("Caméra en direct", "Autoriser les sites à demander la caméra (visioconférence, scan). Une confirmation est demandée à chaque fois.", prefs.allowLiveCamera) { prefs.allowLiveCamera = it }
        switchRow("Microphone", "Autoriser les sites à demander le microphone.", prefs.allowMic) { prefs.allowMic = it }
        switchRow("Localisation", "Autoriser les sites à demander votre position.", prefs.allowLocation) { prefs.allowLocation = it }
        switchRow(
            "Notifications de téléchargement",
            "Afficher une notification à la fin d'un téléchargement. Les notifications push des sites ne sont pas prises en charge par Android WebView.",
            prefs.downloadNotifications
        ) {
            prefs.downloadNotifications = it
            if (it && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        actionRow("Autorisations Android de l'application", "Caméra, micro, localisation, notifications…") {
            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            startActivity(i)
        }

        section("Confidentialité et sécurité")
        switchRow("Accepter les cookies", "Nécessaire pour rester connecté aux sites.", prefs.acceptCookies) { prefs.acceptCookies = it }
        switchRow("Cookies tiers", "Autoriser les cookies des sites tiers (publicité, suivi).", prefs.thirdPartyCookies) { prefs.thirdPartyCookies = it }
        switchRow("Navigation sécurisée", "Avertir des sites dangereux (Google Safe Browsing).", prefs.safeBrowsing) { prefs.safeBrowsing = it }
        switchRow(
            "Nouveaux onglets en navigation privée",
            "Onglet privé : pas d'historique, pas de cache, pas de capture d'écran. Limite d'Android WebView : les cookies sont partagés avec les autres onglets pendant la session.",
            prefs.privateByDefault
        ) { prefs.privateByDefault = it }
        switchRow(
            "Effacer les données à la fermeture du dernier onglet privé",
            "Efface cookies, stockage des sites et cache de TOUS les onglets (vous serez déconnecté des sites).",
            prefs.clearPrivateOnClose
        ) { prefs.clearPrivateOnClose = it }
        actionRow("Effacer l'historique", "Supprime la liste des pages visitées.") {
            confirm("Effacer tout l'historique ?") { store.clearHistory(); toast("Historique effacé") }
        }
        actionRow("Effacer cookies et cache", "Vous serez déconnecté des sites.") {
            confirm("Effacer cookies, données de sites et cache ?") { Data.clearSiteData(this); toast("Données effacées") }
        }

        section("Téléchargements")
        actionRow("Effacer la liste des téléchargements", "Les fichiers restent dans le dossier Téléchargements.") {
            confirm("Effacer la liste ?") { store.clearDownloads(); toast("Liste effacée") }
        }

        section("Général")
        textRow("Page d'accueil", { prefs.homepage }, { prefs.homepage = it })
        choiceRow("Moteur de recherche", Url.engines.map { it.name }.toTypedArray(), { prefs.engine }, { prefs.engine = it })
        switchRow("JavaScript", "Nécessaire pour la plupart des sites.", prefs.javascript) { prefs.javascript = it }
        switchRow("Restaurer les onglets", "Rouvrir les onglets au prochain démarrage.", prefs.restoreTabs) { prefs.restoreTabs = it }
    }

    // ---------- Constructeurs de lignes ----------

    private fun section(text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 13f
        tv.setTypeface(Typeface.DEFAULT_BOLD)
        tv.setTextColor(0xFF1A73E8.toInt())
        tv.setPadding(dp(16), dp(20), dp(16), dp(4))
        box.addView(tv)
    }

    private fun newRow(): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(12), dp(16), dp(12))
        return row
    }

    private fun titleView(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 16f
        tv.setTextColor(0xFF202124.toInt())
        return tv
    }

    private fun summaryView(text: String): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 13f
        tv.setTextColor(0xFF5F6368.toInt())
        return tv
    }

    private fun textColumn(title: String, summary: TextView): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(titleView(title))
        col.addView(summary)
        return col
    }

    private fun switchRow(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val row = newRow()
        row.addView(textColumn(title, summaryView(summary)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this)
        sw.isChecked = checked
        sw.setOnCheckedChangeListener { _, c -> onChange(c) }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        box.addView(row)
    }

    private fun actionRow(title: String, summary: String, onClick: () -> Unit) {
        val row = newRow()
        row.addView(textColumn(title, summaryView(summary)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnClickListener { onClick() }
        box.addView(row)
    }

    private fun choiceRow(title: String, options: Array<String>, get: () -> Int, set: (Int) -> Unit) {
        val row = newRow()
        val summary = summaryView(options[get().coerceIn(0, options.size - 1)])
        row.addView(textColumn(title, summary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(options, get().coerceIn(0, options.size - 1)) { d, which ->
                    set(which)
                    summary.text = options[which]
                    d.dismiss()
                }
                .show()
        }
        box.addView(row)
    }

    private fun textRow(title: String, get: () -> String, set: (String) -> Unit) {
        val row = newRow()
        val summary = summaryView("")
        fun refresh() {
            summary.text = if (get().isBlank()) "Page intégrée avec vos favoris" else get()
        }
        refresh()
        row.addView(textColumn(title, summary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnClickListener {
            val input = EditText(this)
            input.setText(get())
            input.hint = "https://exemple.com (vide = page intégrée)"
            input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            val wrap = LinearLayout(this)
            wrap.setPadding(dp(20), dp(8), dp(20), 0)
            wrap.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("Enregistrer") { _, _ ->
                    set(input.text.toString().trim())
                    refresh()
                }
                .setNegativeButton("Annuler", null)
                .show()
        }
        box.addView(row)
    }

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(message)
            .setPositiveButton("Effacer") { _, _ -> action() }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
