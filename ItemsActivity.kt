package com.rt.galeriebrowser

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.ComponentActivity
import java.text.DateFormat
import java.util.Date

/** Écran générique : favoris, historique ou téléchargements. */
class ItemsActivity : ComponentActivity() {
    private lateinit var store: Store
    private var mode = "bookmarks"
    private val items = mutableListOf<Entry>()
    private lateinit var adapter: BaseAdapter
    private lateinit var emptyView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        mode = intent.getStringExtra("mode") ?: "bookmarks"
        val title = when (mode) {
            "history" -> "Historique"
            "downloads" -> "Téléchargements"
            else -> "Favoris"
        }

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

        val titleView = TextView(this)
        titleView.text = title
        titleView.textSize = 20f
        titleView.setTypeface(Typeface.DEFAULT_BOLD)
        titleView.setTextColor(0xFF202124.toInt())
        header.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val clear = TextView(this)
        clear.text = "Tout effacer"
        clear.textSize = 14f
        clear.setTextColor(0xFF1A73E8.toInt())
        clear.setPadding(dp(8), dp(12), dp(8), dp(12))
        clear.setOnClickListener { confirmClear() }
        header.addView(clear)
        root.addView(header)

        val list = ListView(this)
        adapter = object : BaseAdapter() {
            override fun getCount(): Int = items.size
            override fun getItem(position: Int): Any = items[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val e = items[position]
                val row = LinearLayout(this@ItemsActivity)
                row.orientation = LinearLayout.VERTICAL
                row.setPadding(dp(16), dp(10), dp(16), dp(10))
                val t = TextView(this@ItemsActivity)
                t.text = e.title.ifBlank { e.url }
                t.textSize = 16f
                t.setTextColor(0xFF202124.toInt())
                t.maxLines = 1
                t.ellipsize = TextUtils.TruncateAt.END
                val u = TextView(this@ItemsActivity)
                u.text = subtitle(e)
                u.textSize = 12f
                u.setTextColor(0xFF5F6368.toInt())
                u.maxLines = 1
                u.ellipsize = TextUtils.TruncateAt.END
                row.addView(t)
                row.addView(u)
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ -> openEntry(items[position]) }
        list.setOnItemLongClickListener { _, _, position, _ ->
            showActions(items[position])
            true
        }

        emptyView = TextView(this)
        emptyView.text = "Rien à afficher pour le moment."
        emptyView.textSize = 15f
        emptyView.setTextColor(0xFF5F6368.toInt())
        emptyView.gravity = Gravity.CENTER

        val body = FrameLayout(this)
        body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        body.addView(emptyView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        reload()
    }

    private fun reload() {
        items.clear()
        items.addAll(
            when (mode) {
                "history" -> store.history()
                "downloads" -> store.downloads()
                else -> store.bookmarks()
            }
        )
        adapter.notifyDataSetChanged()
        emptyView.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun subtitle(e: Entry): String {
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(e.time))
        return when (mode) {
            "history" -> date + "  ·  " + e.url
            "downloads" -> date + (if (e.url.isNotEmpty()) "  ·  " + e.url else "")
            else -> e.url
        }
    }

    private fun openEntry(e: Entry) {
        if (mode == "downloads") {
            Files.open(this, e)
        } else {
            val data = Intent()
            data.putExtra("url", e.url)
            setResult(RESULT_OK, data)
            finish()
        }
    }

    private fun showActions(e: Entry) {
        val labels = if (mode == "downloads")
            arrayOf("Ouvrir", "Retirer de la liste")
        else
            arrayOf("Ouvrir", "Copier le lien", "Supprimer")
        AlertDialog.Builder(this)
            .setTitle(e.title.ifBlank { e.url })
            .setItems(labels) { _, which ->
                when (labels[which]) {
                    "Ouvrir" -> openEntry(e)
                    "Copier le lien" -> {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("lien", e.url))
                        toast("Lien copié")
                    }
                    else -> {
                        when (mode) {
                            "history" -> store.removeHistory(e.url)
                            "downloads" -> store.removeDownload(e.extra)
                            else -> store.removeBookmark(e.url)
                        }
                        reload()
                    }
                }
            }
            .show()
    }

    private fun confirmClear() {
        if (items.isEmpty()) return
        AlertDialog.Builder(this)
            .setMessage("Tout effacer dans cette liste ? (Les fichiers téléchargés ne sont pas supprimés.)")
            .setPositiveButton("Effacer") { _, _ ->
                when (mode) {
                    "history" -> store.clearHistory()
                    "downloads" -> store.clearDownloads()
                    else -> store.clearBookmarks()
                }
                reload()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }
}
