package com.assistente

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.abs

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var rootLayout: LinearLayout
    private lateinit var avatarView: ImageView
    private lateinit var bubbleText: TextView
    private lateinit var chatBox: LinearLayout
    private lateinit var menuBox: LinearLayout
    private lateinit var params: WindowManager.LayoutParams

    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("assistente_prefs", Context.MODE_PRIVATE) }
    private val tagRegex = Regex("^\\[(neutro|feliz|bravo|triste|surpreso|pensando)]\\s*", RegexOption.IGNORE_CASE)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        buildOverlay()
        loadExpression("neutro")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::rootLayout.isInitialized) {
            windowManager.removeView(rootLayout)
        }
    }

    private fun startForegroundNotification() {
        val channelId = "assistente_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Assistente Flutuante",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            val notification = Notification.Builder(this, channelId)
                .setContentTitle("Assistente ativo")
                .setContentText("Toque no personagem para conversar ou segure para trocar skin.")
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .build()
            startForeground(1, notification)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(14).toFloat()
    }

    private fun buildOverlay() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        bubbleText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            background = roundedBg(Color.argb(215, 25, 25, 32))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            maxWidth = dp(240)
        }

        avatarView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(110))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageResource(android.R.drawable.sym_def_app_icon)
        }

        val input = EditText(this).apply {
            hint = "Digite algo..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sendBtn = Button(this).apply {
            text = "OK"
            setOnClickListener {
                val prompt = input.text.toString().trim()
                if (prompt.isNotEmpty()) {
                    input.setText("")
                    chatBox.visibility = View.GONE
                    setFocusableOverlay(false)
                    askAssistant(prompt)
                }
            }
        }

        chatBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(Color.argb(230, 30, 30, 40))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            visibility = View.GONE
            addView(input)
            addView(sendBtn)
        }

        menuBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.argb(235, 30, 30, 40))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            visibility = View.GONE
        }

        rootLayout.addView(bubbleText)
        rootLayout.addView(avatarView)
        rootLayout.addView(chatBox)
        rootLayout.addView(menuBox)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(24)
            y = dp(180)
        }

        setupTouch()
        windowManager.addView(rootLayout, params)
    }
    private fun setFocusableOverlay(focusable: Boolean) {
        params.flags = if (focusable) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        windowManager.updateViewLayout(rootLayout, params)
    }

    private fun setupTouch() {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longPressed = false

        val longPressRunnable = Runnable {
            longPressed = true
            openSkinMenu()
        }

        avatarView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressed = false
                    mainHandler.postDelayed(longPressRunnable, 550)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                        mainHandler.removeCallbacks(longPressRunnable)
                        params.x = initialX + dx
                        params.y = initialY + dy
                        windowManager.updateViewLayout(rootLayout, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    if (!moved && !longPressed) {
                        menuBox.visibility = View.GONE
                        val opening = chatBox.visibility != View.VISIBLE
                        chatBox.visibility = if (opening) View.VISIBLE else View.GONE
                        setFocusableOverlay(opening)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun listSkinFolders(): List<DocumentFile> {
        val uriStr = prefs.getString("skins_tree_uri", null) ?: return emptyList()
        val root = DocumentFile.fromTreeUri(this, Uri.parse(uriStr)) ?: return emptyList()
        val subDirs = root.listFiles().filter { it.isDirectory }
        return if (subDirs.isNotEmpty()) subDirs else listOf(root)
    }

    private fun openSkinMenu() {
        chatBox.visibility = View.GONE
        setFocusableOverlay(false)
        menuBox.removeAllViews()

        val folders = listSkinFolders()
        if (folders.isEmpty()) {
            menuBox.addView(TextView(this).apply {
                text = "Escolha a pasta de skins no app."
                setTextColor(Color.WHITE)
            })
        } else {
            for (folder in folders) {
                val skinName = folder.name ?: "padrao"
                menuBox.addView(Button(this).apply {
                    text = "Skin: $skinName"
                    setOnClickListener {
                        prefs.edit().putString("active_skin", skinName).apply()
                        loadExpression("neutro")
                        menuBox.visibility = View.GONE
                    }
                })
            }
        }

        menuBox.addView(Button(this).apply {
            text = "Fechar menu"
            setOnClickListener { menuBox.visibility = View.GONE }
        })
        menuBox.addView(Button(this).apply {
            text = "Desligar"
            setOnClickListener { stopSelf() }
        })

        menuBox.visibility = if (menuBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun loadExpression(tag: String) {
        val folders = listSkinFolders()
        if (folders.isEmpty()) return
        val activeName = prefs.getString("active_skin", null)
        val skinDir = folders.firstOrNull { it.name == activeName } ?: folders.first()
        val target = skinDir.findFile("${tag.lowercase()}.png") ?: skinDir.findFile("neutro.png") ?: return

        try {
            contentResolver.openInputStream(target.uri)?.use { stream ->
                val bmp = BitmapFactory.decodeStream(stream)
                if (bmp != null) {
                    avatarView.setImageBitmap(bmp)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun askAssistant(userPrompt: String) {
        loadExpression("pensando")
        showBubble("Pensando...")

        val apiKey = prefs.getString("api_key", "").orEmpty().trim()
        if (apiKey.isEmpty()) {
            applyTaggedReply("[feliz] Modo teste ativo! Configure sua chave da API no app para conversar com IA.")
            return
        }

        thread {
            val reply = callGemini(apiKey, userPrompt)
            mainHandler.post { applyTaggedReply(reply) }
        }
    }

    private fun callGemini(apiKey: String, userPrompt: String): String {
        return try {
            val endpoint = "https://" +
                "https://googleapis.com" +
                "/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            val instruction =
                "Comece TODA resposta obrigatoriamente com uma única tag entre colchetes: " +
                    "[neutro], [feliz], [bravo], [triste], [surpreso] ou [pensando]. " +
                    "Responda curto em português.\nUsuário: $userPrompt"

            val body = JSONObject().put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", instruction))
                    )
                )
            )

            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (conn.responseCode !in 200..299) {
                "[triste] Erro na API (${conn.responseCode}). Confira sua chave."
            } else {
                val json = JSONObject(raw)
                json.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
            }
        } catch (e: Exception) {
            "[surpreso] Falha de conexão: ${e.message ?: "tente novamente"}"
        }
    }

    private fun applyTaggedReply(rawReply: String) {
        val match = tagRegex.find(rawReply.trim())
        val tag = match?.groupValues?.get(1)?.lowercase() ?: "neutro"
        val cleanText = rawReply.trim().replaceFirst(tagRegex, "").trim()
        loadExpression(tag)
        showBubble(cleanText.ifEmpty { "..." })
    }

    private fun showBubble(text: String) {
        bubbleText.text = text
        bubbleText.visibility = View.VISIBLE
    }
}
