package com.assistente

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val REQ_FOLDER = 101
    private val prefs by lazy { getSharedPreferences("assistente_prefs", Context.MODE_PRIVATE) }
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (20 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }

        val title = TextView(this).apply {
            text = "Assistente Flutuante"
            textSize = 22f
        }

        statusText = TextView(this).apply {
            textSize = 14f
            setPadding(0, pad / 2, 0, pad)
        }

        val apiKeyInput = EditText(this).apply {
            hint = "Chave da API do Gemini (opcional para testar)"
            setText(prefs.getString("api_key", ""))
        }

        val btnSaveKey = Button(this).apply {
            text = "1. Salvar chave da API"
            setOnClickListener {
                prefs.edit().putString("api_key", apiKeyInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Chave salva!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnOverlayPerm = Button(this).apply {
            text = "2. Permitir exibir sobre outros apps"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } else {
                    Toast.makeText(this@MainActivity, "Permissão já ativa!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val btnFolder = Button(this).apply {
            text = "3. Escolher pasta de skins"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                }
                startActivityForResult(intent, REQ_FOLDER)
            }
        }

        val btnStart = Button(this).apply {
            text = "4. Ligar assistente na tela"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Ative primeiro a permissão de sobreposição.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                val serviceIntent = Intent(this@MainActivity, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
            }
        }

        val btnStop = Button(this).apply {
            text = "Desligar assistente"
            setOnClickListener {
                stopService(Intent(this@MainActivity, OverlayService::class.java))
            }
        }

        container.addView(title)
        container.addView(statusText)
        container.addView(apiKeyInput)
        container.addView(btnSaveKey)
        container.addView(btnOverlayPerm)
        container.addView(btnFolder)
        container.addView(btnStart)
        container.addView(btnStop)

        setContentView(ScrollView(this).apply { addView(container) })
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FOLDER && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            prefs.edit().putString("skins_tree_uri", uri.toString()).apply()
            updateStatus()
            Toast.makeText(this, "Pasta de skins conectada!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateStatus() {
        val overlayOk = if (Settings.canDrawOverlays(this)) "OK" else "Pendente"
        val folderOk = if (prefs.getString("skins_tree_uri", null) != null) "Conectada" else "Pendente"
        statusText.text = "Sobreposição: $overlayOk | Pasta de skins: $folderOk"
    }
}
