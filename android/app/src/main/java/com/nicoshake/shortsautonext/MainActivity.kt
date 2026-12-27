package com.nicoshake.shortsautonext

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * v1.3 — Assistente de primeira abertura + tela principal simples.
 * Única permissão obrigatória: acessibilidade.
 * Acesso a notificações virou opcional (fica em "Avançado").
 */
class MainActivity : Activity() {

    private val yt = "com.google.android.youtube"
    private val bg = Color.parseColor("#121212")
    private val card = Color.parseColor("#1E1E1E")
    private val red = Color.parseColor("#E62117")
    private val green = Color.parseColor("#4CAF50")
    private val amber = Color.parseColor("#FFB300")
    private val muted = Color.parseColor("#A0A0A0")

    private var advancedOpen = false

    private val BANK_TIP = "Atalho mais rápido: Configurações → Acessibilidade → Configurações avançadas → " +
        "atalho das teclas de volume → escolha Shorts Auto Next. Depois é só segurar volume + e volume − por 3 segundos para ligar ou desligar."

    override fun onResume() {
        super.onResume()
        render()
    }

    // ---------- estado ----------

    private fun accOn() = (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
        .contains(packageName)

    private fun notifOn() = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "")
        .contains(packageName)

    private fun batteryOk(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun flag(k: String) = Prefs.sp(this).getBoolean(k, false)
    private fun setFlag(k: String, v: Boolean = true) = Prefs.sp(this).edit().putBoolean(k, v).apply()

    private fun render() {
        when {
            !flag("welcomed") -> stepWelcome()
            !accOn() -> stepAccessibility()
            !batteryOk() && !flag("batterySkipped") -> stepBattery()
            !flag("setupDone") -> stepDone()
            else -> mainScreen()
        }
    }

    // ---------- assistente ----------

    private fun stepWelcome() = page(
        step = null,
        icon = "⏭",
        title = "Shorts Auto Next",
        body = "Passa para o próximo Short sozinho, assim que o vídeo termina. E nos vídeos do YouTube toca sozinho em \"Pular anúncio\".\n\nA configuração leva 1 minuto.",
    ) {
        addView(bigButton("Começar", red) { setFlag("welcomed"); render() })
    }

    private fun stepAccessibility() {
        val tried = flag("accTried")
        if (flag("setupDone")) { stepReactivate(); return }
        page(
            step = "Passo 1 de 2",
            icon = "♿",
            title = "Ativar o app",
            body = "O app precisa da permissão de Acessibilidade para ver o tempo do Short e passar para o próximo.\n\n" +
                "Ele não lê mensagens, senhas nem nada fora do YouTube.",
        ) {
            addView(instructions(
                "1. Toque em \"Abrir Acessibilidade\"",
                "2. Toque em \"Aplicativos instalados\"",
                "3. Toque em \"Shorts Auto Next\" e ligue a chave",
            ))
            addView(bigButton("Abrir Acessibilidade", red) {
                setFlag("accTried")
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })

            if (Build.VERSION.SDK_INT >= 33) {
                addView(box(if (tried) amber else muted) {
                    addView(text(
                        if (tried) "⚠️ Apareceu \"Acesso negado\" ou o item está cinza?" else "Se aparecer \"Acesso negado\" ou o item estiver cinza:",
                        15f, if (tried) amber else Color.WHITE, bold = true
                    ))
                    addView(text(
                        "É uma proteção do Android para apps baixados fora da Play Store. Para liberar:\n\n" +
                            "1. Toque no item cinza uma vez e depois em \"OK\" ou \"Fechar\"\n" +
                            "2. Toque em \"Liberar restrição\" aqui embaixo\n" +
                            "3. Na tela que abrir, toque nos ⋮ (canto de cima, à direita)\n" +
                            "4. Toque em \"Permitir configurações restritas\"\n" +
                            "5. Volte e toque em \"Abrir Acessibilidade\" de novo",
                        14f, Color.parseColor("#DDDDDD")
                    ))
                    addView(bigButton("Liberar restrição", Color.parseColor("#3A3A3A")) {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                    })
                })
            }
        }
    }

    /** já configurado, mas desligado (ex.: para usar o app do banco) */
    private fun stepReactivate() = page(
        step = null,
        icon = "⏸",
        title = "App desligado",
        body = "Ligue de novo quando terminar de usar o app do banco.",
    ) {
        addView(bigButton("Ligar de novo", red) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        addView(instructions("Na tela que abrir: \"Aplicativos instalados\" → Shorts Auto Next → ligar."))
        addView(text(BANK_TIP, 13f, muted))
    }

    private fun stepBattery() = page(
        step = "Passo 2 de 2",
        icon = "🔋",
        title = "Não deixar o celular desligar o app",
        body = "Alguns celulares (principalmente Samsung) desligam apps em segundo plano para economizar bateria. " +
            "Isso faz o app parar de funcionar do nada.",
    ) {
        addView(instructions("Toque em \"Permitir\" e depois confirme na janela que aparecer."))
        addView(bigButton("Permitir", red) {
            runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }.onFailure {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
        })
        addView(linkButton("Pular este passo") { setFlag("batterySkipped"); render() })
    }

    private fun stepDone() = page(
        step = null,
        icon = "✅",
        title = "Tudo pronto!",
        body = "Abra os Shorts e deixe tocar. Quando o vídeo acabar, o próximo vem sozinho.",
    ) {
        addView(bigButton("Abrir YouTube Shorts", red) { setFlag("setupDone"); openShorts() })
        addView(linkButton("Ver opções do app") { setFlag("setupDone"); render() })
    }

    // ---------- tela principal ----------

    private fun mainScreen() {
        val col = column()
        col.addView(text("⏭ Shorts Auto Next", 24f, Color.WHITE, bold = true))

        val on = Prefs.enabled(this)
        val src = Prefs.source(this)
        val working = src.contains("✅")

        // cartão de status + liga/desliga
        col.addView(box(if (on) green else muted) {
            addView(text(if (on) "Ligado" else "Desligado", 22f, if (on) green else muted, bold = true))
            addView(text(
                when {
                    !on -> "Os Shorts não vão passar sozinhos."
                    working -> "Funcionando ✅ Os Shorts passam sozinhos quando terminam."
                    src.startsWith("Nenhuma") -> "⚠️ Não está conseguindo ver o tempo do Short. Veja \"Avançado\"."
                    else -> "Abra os Shorts e deixe tocar."
                }, 14f, Color.parseColor("#DDDDDD")
            ))
            addView(bigButton(if (on) "Desligar" else "Ligar", if (on) Color.parseColor("#3A3A3A") else red) {
                Prefs.setEnabled(this@MainActivity, !on); render()
            })
        })

        col.addView(bigButton("Abrir YouTube Shorts", red) { openShorts() })

        // pular anúncio
        val ads = Prefs.skipAds(this)
        col.addView(box(if (ads) green else muted) {
            addView(text("⏩ Pular anúncio: " + (if (ads) "ligado" else "desligado"), 17f, if (ads) green else muted, bold = true))
            addView(text("Nos vídeos do YouTube, toca sozinho em \"Pular anúncio\" quando o botão aparece. Anúncio sem botão não é mexido." +
                (if (Prefs.adsSkipped(this@MainActivity) > 0) "\nAnúncios pulados: ${Prefs.adsSkipped(this@MainActivity)}" else ""), 13f, Color.parseColor("#DDDDDD")))
            addView(bigButton(if (ads) "Desligar pular anúncio" else "Ligar pular anúncio", Color.parseColor("#3A3A3A")) {
                Prefs.setSkipAds(this@MainActivity, !ads); render()
            })
        })
        // apps de banco (Nubank etc.) bloqueiam com a Acessibilidade ligada
        col.addView(box(Color.parseColor("#3A3A3A")) {
            addView(text("🏦 Vai usar o app do banco?", 17f, Color.WHITE, bold = true))
            addView(text("Apps de banco (Nubank e outros) bloqueiam o acesso quando um app baixado fora da Play Store usa a Acessibilidade. " +
                "É uma proteção contra golpes. Desligue antes e ligue de novo depois.", 13f, Color.parseColor("#DDDDDD")))
            addView(bigButton("Desligar para usar o banco", Color.parseColor("#3A3A3A")) {
                Prefs.sp(this@MainActivity).edit().putBoolean("disableNow", true).apply()
                Toast.makeText(this@MainActivity, "Desligado. Pode abrir o banco.", Toast.LENGTH_LONG).show()
                window.decorView.postDelayed({ render() }, 800)
            })
            addView(text(BANK_TIP, 12f, muted))
        })
        col.addView(text("Dica: para ligar/desligar sem abrir o app, puxe a barra de notificações → ✏️ editar → arraste o bloco \"Shorts Auto\".", 13f, muted))

        // avançado
        col.addView(linkButton(if (advancedOpen) "▲ Esconder avançado" else "▼ Avançado") {
            advancedOpen = !advancedOpen; render()
        })
        if (advancedOpen) advanced(col)

        setContentView(scroll(col))
    }

    private fun advanced(col: LinearLayout) {
        val sp = Prefs.sp(this)

        fun numField(key: String, title: String, hint: String, decimal: Boolean = false) {
            col.addView(text(title, 15f, Color.WHITE, bold = true).apply { setPadding(0, 28, 0, 0) })
            col.addView(text(hint, 12f, muted))
            col.addView(EditText(this).apply {
                setTextColor(Color.WHITE)
                inputType = InputType.TYPE_CLASS_NUMBER or (if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
                setText(if (decimal) sp.getFloat(key, 0f).toString() else sp.getInt(key, 0).toString())
                setOnFocusChangeListener { _, has ->
                    if (!has) {
                        val e = sp.edit()
                        if (decimal) e.putFloat(key, text.toString().toFloatOrNull()?.coerceAtLeast(0f) ?: 0f)
                        else e.putInt(key, text.toString().toIntOrNull()?.coerceAtLeast(0) ?: 0)
                        e.apply()
                    }
                }
            })
        }

        numField("delay", "Espera entre vídeos (segundos)", "0 = passa assim que termina", decimal = true)
        numField("maxSecs", "Pular Shorts longos depois de (segundos)", "0 = sempre assistir até o fim")
        numField("stopVideos", "Parar depois de quantos vídeos", "0 = sem limite · ao parar, volta para a tela inicial")
        numField("stopMinutes", "Parar depois de quantos minutos", "0 = sem limite")
        col.addView(bigButton("Salvar", Color.parseColor("#3A3A3A")) {
            currentFocus?.clearFocus()
            Toast.makeText(this, "Salvo", Toast.LENGTH_SHORT).show()
        })

        col.addView(text("Detecção extra (opcional)", 15f, Color.WHITE, bold = true).apply { setPadding(0, 36, 0, 0) })
        col.addView(text(
            "Só é preciso se o app não conseguir ver o tempo do Short na tela. " +
                (if (notifOn()) "✅ Já liberado." else "Libera o \"acesso a notificações\" (nenhuma notificação é lida ou guardada)."),
            13f, muted
        ))
        if (!notifOn()) col.addView(bigButton("Liberar acesso a notificações", Color.parseColor("#3A3A3A")) {
            startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        })

        col.addView(text("Diagnóstico", 15f, Color.WHITE, bold = true).apply { setPadding(0, 36, 0, 0) })
        col.addView(text("Detecção do fim do Short: ${Prefs.source(this)}", 13f, Color.parseColor("#DDDDDD")))
        col.addView(text(Prefs.diag(this).ifEmpty { "Abra um Short e volte aqui." }, 11f, muted).apply { setTextIsSelectable(true) })
        col.addView(bigButton("Copiar diagnóstico", Color.parseColor("#3A3A3A")) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
            val all = Prefs.source(this) + "\n" + Prefs.diag(this) + "\n--- itens da tela ---\n" + Prefs.dump(this)
            cm.setPrimaryClip(ClipData.newPlainText("diagnostico", all))
            Toast.makeText(this, "Diagnóstico copiado", Toast.LENGTH_SHORT).show()
        })
        col.addView(linkButton("Refazer a configuração inicial") {
            listOf("welcomed", "setupDone", "batterySkipped", "accTried").forEach { setFlag(it, false) }
            render()
        })
        col.addView(text("Versão ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""}", 11f, muted))
    }

    private fun openShorts() {
        val uri = Uri.parse("https://www.youtube.com/shorts")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(yt)) }
            .onFailure { runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
    }

    // ---------- blocos de interface ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(28), dp(22), dp(40))
        setBackgroundColor(bg)
    }

    private fun scroll(v: View) = ScrollView(this).apply {
        setBackgroundColor(bg)
        isFillViewport = true
        addView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun page(step: String?, icon: String, title: String, body: String, extra: LinearLayout.() -> Unit) {
        val col = column()
        if (step != null) col.addView(text(step, 13f, red, bold = true))
        col.addView(text(icon, 56f, Color.WHITE).apply { setPadding(0, dp(18), 0, dp(6)) })
        col.addView(text(title, 26f, Color.WHITE, bold = true))
        col.addView(text(body, 16f, Color.parseColor("#DDDDDD")).apply { setPadding(0, dp(10), 0, dp(10)) })
        col.extra()
        setContentView(scroll(col))
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(6), 0, dp(4))
        setLineSpacing(0f, 1.15f)
    }

    private fun instructions(vararg lines: String) = text(lines.joinToString("\n"), 15f, Color.WHITE).apply {
        background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(card) }
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
    }

    private fun box(border: Int, content: LinearLayout.() -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat(); setColor(card); setStroke(dp(2), border)
        }
        setPadding(dp(16), dp(12), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) }
        content()
    }

    private fun bigButton(t: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        text = t; textSize = 17f; setTextColor(Color.WHITE); isAllCaps = false
        typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(color) }
        minHeight = dp(56)
        layoutParams = LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(14) }
        setOnClickListener { onClick() }
    }

    private fun linkButton(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; textSize = 15f; setTextColor(muted); gravity = Gravity.CENTER
        setPadding(0, dp(18), 0, dp(10))
        setOnClickListener { onClick() }
    }
}
