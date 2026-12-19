package com.rt.galeriebrowser

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.TextUtils
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import java.net.URLEncoder

const val HOME = "about:home"

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.toast(msg: String) {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}

object Url {
    data class Engine(val name: String, val action: String)

    val engines = listOf(
        Engine("Google", "https://www.google.com/search"),
        Engine("DuckDuckGo", "https://duckduckgo.com/"),
        Engine("Bing", "https://www.bing.com/search"),
        Engine("Qwant", "https://www.qwant.com/")
    )

    private val hostLike = Regex("^[^\\s/?#:]+\\.[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$")
    private val ipLike = Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?([/?#].*)?$")

    fun engineAt(index: Int): Engine = engines[index.coerceIn(0, engines.size - 1)]

    fun search(query: String, engine: Int): String =
        engineAt(engine).action + "?q=" + URLEncoder.encode(query, "UTF-8")

    /** Transforme ce que l'utilisateur tape en adresse ou en recherche. */
    fun fromInput(raw: String, engine: Int): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        val lower = s.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) return s
        if (!s.contains(' ')) {
            if (lower.startsWith("localhost") || ipLike.matches(s)) return "http://$s"
            if (hostLike.matches(s)) return "https://$s"
        }
        return search(s, engine)
    }
}

object HomePage {
    fun html(bookmarks: List<Entry>, engine: Url.Engine): String {
        val sb = StringBuilder()
        for (b in bookmarks.take(12)) {
            val title = b.title.ifBlank { b.url }
            val letter = title.trim().take(1).uppercase()
            sb.append("<a class='tile' href='").append(TextUtils.htmlEncode(b.url)).append("'>")
                .append("<span class='ic'>").append(TextUtils.htmlEncode(letter)).append("</span>")
                .append("<span class='tt'>").append(TextUtils.htmlEncode(title)).append("</span></a>")
        }
        val tiles = if (bookmarks.isEmpty())
            "<p class='hint'>Ajoutez des favoris depuis le menu ⋮ : ils apparaîtront ici.</p>"
        else sb.toString()
        val action = TextUtils.htmlEncode(engine.action)
        val name = TextUtils.htmlEncode(engine.name)
        return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Accueil</title>
<style>
body{font-family:sans-serif;margin:0;padding:24px 16px;background:#fff;color:#202124;text-align:center}
h1{font-size:22px;margin:24px 0 18px;color:#1a73e8}
form{max-width:520px;margin:0 auto 28px}
input{width:100%;box-sizing:border-box;padding:14px 18px;font-size:16px;border:1px solid #dadce0;border-radius:26px;background:#f1f3f4;color:#202124}
.grid{display:flex;flex-wrap:wrap;justify-content:center;gap:14px;max-width:560px;margin:0 auto}
.tile{width:76px;text-decoration:none;color:#202124}
.ic{display:block;width:52px;height:52px;line-height:52px;margin:0 auto 6px;border-radius:50%;background:#e8f0fe;color:#1a73e8;font-size:22px;font-weight:bold}
.tt{display:block;font-size:12px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.hint{color:#5f6368;font-size:14px}
@media (prefers-color-scheme:dark){body{background:#202124;color:#e8eaed}input{background:#303134;border-color:#5f6368;color:#e8eaed}.tile{color:#e8eaed}.ic{background:#303134;color:#8ab4f8}h1{color:#8ab4f8}}
</style></head><body>
<h1>Navigateur Galerie</h1>
<form action="$action" method="get"><input type="search" name="q" placeholder="Rechercher sur $name ou saisir une adresse"></form>
<div class="grid">$tiles</div>
</body></html>"""
    }
}

object Data {
    /** Efface cookies, stockage des sites et cache (partagés par tous les onglets). */
    fun clearSiteData(context: Context) {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        WebStorage.getInstance().deleteAllData()
        try {
            val w = WebView(context.applicationContext)
            w.clearCache(true)
            w.destroy()
        } catch (e: Exception) {
            // ignoré
        }
    }
}

object Files {
    fun open(ctx: Context, e: Entry) {
        try {
            val uri: Uri?
            val mime: String?
            if (e.extra.startsWith("dm:")) {
                val id = e.extra.removePrefix("dm:").toLong()
                val dm = ctx.getSystemService(DownloadManager::class.java)
                uri = dm.getUriForDownloadedFile(id)
                mime = dm.getMimeTypeForDownloadedFile(id)
            } else {
                val parsed: Uri = Uri.parse(e.extra.removePrefix("uri:"))
                uri = parsed
                mime = ctx.contentResolver.getType(parsed)
            }
            if (uri == null) {
                ctx.toast("Fichier introuvable ou téléchargement en cours")
                return
            }
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, mime ?: "*/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        } catch (ex: Exception) {
            ctx.toast("Impossible d'ouvrir le fichier")
        }
    }
}
