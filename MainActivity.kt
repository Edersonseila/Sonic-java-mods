package com.mineshop.sonicmods

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.*
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import java.io.InputStream
import java.net.URL
import java.util.zip.ZipInputStream

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var folderLabel: TextView
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var urlBox: EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("sj", MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 80, 40, 40) }
        fun tv(t: String, size: Float = 16f) = TextView(this).apply { text = t; textSize = size; setPadding(0, 12, 0, 12) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
        root.addView(tv("Sonic Java Mods", 26f))
        folderLabel = tv(""); root.addView(folderLabel)
        root.addView(btn("1. Escolher pasta de mods do jogo") { pickFolder() })
        root.addView(btn("2. Instalar mod de um ZIP") { pickZip() })
        urlBox = EditText(this).apply { hint = "Link do workshop (JSON)"; setText(prefs.getString("url", "")); setSingleLine() }
        root.addView(urlBox)
        root.addView(btn("Carregar workshop") { loadWorkshop() })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        root.addView(btn("Abrir Sonic 1") { openGame() })
        status = tv(""); root.addView(status)
        setContentView(ScrollView(this).apply { addView(root) })
        refreshLabel()
    }

    private fun say(m: String) = runOnUiThread { status.text = m }

    private fun refreshLabel() {
        val t = prefs.getString("tree", null)
        folderLabel.text = if (t == null) "Pasta de mods: não escolhida" else "Pasta de mods: " + Uri.parse(t).lastPathSegment
    }

    private fun pickFolder() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            ), 1
        )
    }

    private fun pickZip() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2)
    }

    override fun onActivityResult(r: Int, c: Int, d: Intent?) {
        super.onActivityResult(r, c, d)
        if (c != RESULT_OK) return
        val u = d?.data ?: return
        if (r == 1) {
            contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            prefs.edit().putString("tree", u.toString()).apply()
            refreshLabel()
        }
        if (r == 2) {
            val name = nameOf(u).removeSuffix(".zip")
            contentResolver.openInputStream(u)?.let { install(it, name) }
        }
    }

    private fun nameOf(u: Uri): String {
        contentResolver.query(u, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) return it.getString(i)
            }
        }
        return "mod"
    }

    private fun install(s: InputStream, name: String) {
        val t = prefs.getString("tree", null)?.let { DocumentFile.fromTreeUri(this, Uri.parse(it)) }
        if (t == null) { say("Escolha a pasta de mods primeiro."); return }
        Thread {
            try {
                val dir = t.findFile(name) ?: t.createDirectory(name)!!
                var n = 0
                ZipInputStream(s).use { z ->
                    var e = z.nextEntry
                    while (e != null) {
                        val p = e.name.split("/").filter { it.isNotEmpty() }
                        if (p.isNotEmpty() && !p.contains("..")) {
                            var cur = dir
                            for (i in 0 until p.size - 1) cur = cur.findFile(p[i]) ?: cur.createDirectory(p[i])!!
                            if (e.isDirectory) {
                                if (cur.findFile(p.last()) == null) cur.createDirectory(p.last())
                            } else {
                                cur.findFile(p.last())?.delete()
                                val f = cur.createFile("application/octet-stream", p.last())!!
                                contentResolver.openOutputStream(f.uri)!!.use { o -> z.copyTo(o) }
                                n++
                            }
                        }
                        e = z.nextEntry
                    }
                }
                say("Mod \"$name\" instalado ($n arquivos).")
            } catch (x: Exception) { say("Erro: ${x.message}") }
        }.start()
    }

    private fun loadWorkshop() {
        val u = urlBox.text.toString().trim()
        prefs.edit().putString("url", u).apply()
        if (u.isEmpty()) { say("Cole o link do workshop."); return }
        Thread {
            try {
                val j = JSONArray(URL(u).readText())
                runOnUiThread {
                    list.removeAllViews()
                    for (i in 0 until j.length()) {
                        val o = j.getJSONObject(i)
                        val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 16, 0, 16) }
                        row.addView(TextView(this).apply { text = o.getString("name"); textSize = 18f })
                        row.addView(TextView(this).apply { text = o.optString("desc") })
                        row.addView(Button(this).apply { text = "Instalar"; setOnClickListener { download(o.getString("url"), o.getString("name")) } })
                        list.addView(row)
                    }
                }
            } catch (x: Exception) { say("Erro no workshop: ${x.message}") }
        }.start()
    }

    private fun download(u: String, name: String) {
        say("Baixando $name…")
        Thread {
            try { install(URL(u).openStream(), name) } catch (x: Exception) { say("Erro: ${x.message}") }
        }.start()
    }

    private fun openGame() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName && it.loadLabel(pm).toString().contains("sonic", true) }
        if (apps.isEmpty()) { say("Não achei o Sonic instalado."); return }
        val names = apps.map { it.loadLabel(pm).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Abrir qual jogo?")
            .setItems(names) { _, i -> startActivity(pm.getLaunchIntentForPackage(apps[i].activityInfo.packageName)) }.show()
    }
}
