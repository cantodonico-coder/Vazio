package com.nicoshake.shortsautonext

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.SharedPreferences
import android.graphics.Path
import android.graphics.Rect
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * v1.2 — Passa para o próximo Short quando o atual TERMINA.
 *
 * Fontes (na ordem):
 *  1. MediaSession do YouTube: posição real do vídeo. Mesmo sem duração,
 *     detecta quando o tempo volta para o começo (= o Short repetiu).
 *  2. Barra de progresso / texto de tempo na tela (árvore de acessibilidade,
 *     todas as janelas, sem limite curto de nós).
 * Sem tempo fixo. Grava um diagnóstico detalhado para a tela do app.
 */
class AutoNextService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val yt = "com.google.android.youtube"
    private val h = Handler(Looper.getMainLooper())

    private var onShorts = false
    private var shortStart = 0L
    private var sessionStart = 0L
    private var count = 0
    private var pendingSwipe = false
    private val ytBounds = Rect()
    private var pendingSince = 0L
    private var ignoreScrollUntil = 0L
    private var settleUntil = 0L

    // MediaSession
    private var lastPosMs = -1L
    private var maxPosMs = 0L
    private var lastTitle: String? = null
    private var mediaReads = 0

    // tela
    private var lastFrac = -1f
    private var expectEndAt = 0L      // quando o Short deve acabar, pela duração lida
    private var expectTotal = 0
    private val log = ArrayDeque<String>()
    private var maxFrac = 0f

    private var lastDiagAt = 0L

    override fun onServiceConnected() {
        Prefs.sp(this).registerOnSharedPreferenceChangeListener(this)
        resetSession()
        h.post(loop)
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        Prefs.sp(this).unregisterOnSharedPreferenceChangeListener(this)
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        if (key == "enabled" && Prefs.enabled(this)) resetSession()
        // "Desligar para usar o banco": o próprio serviço se desliga (apps de banco bloqueiam com ele ligado)
        if (key == "disableNow" && Prefs.sp(this).getBoolean("disableNow", false)) {
            Prefs.sp(this).edit().putBoolean("disableNow", false).apply()
            disableSelf()
        }
    }

    private fun resetSession() {
        count = 0
        sessionStart = System.currentTimeMillis()
        newShort()
    }

    private fun newShort() {
        shortStart = System.currentTimeMillis()
        lastPosMs = -1L; maxPosMs = 0L; lastTitle = null; mediaReads = 0
        lastFrac = -1f; maxFrac = 0f; expectEndAt = 0L; expectTotal = 0
        pendingSwipe = false
        settleUntil = SystemClock.elapsedRealtime() + 2000
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        // usuário arrastou manualmente → novo Short
        if (e?.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            e.packageName == yt && System.currentTimeMillis() > ignoreScrollUntil
        ) newShort()
    }

    private val loop = object : Runnable {
        override fun run() {
            runCatching { tick() }.onFailure { Prefs.setSource(this@AutoNextService, "Erro: ${it.javaClass.simpleName}") }
            h.postDelayed(this, 250)
        }
    }

    private fun tick() {
        if (Prefs.skipAds(this)) runCatching { trySkipAd() }
        onShorts = findShortsWindow()
        if (!onShorts) return

        val media = readMedia()
        val screen = readScreen()
        maybeWriteDiag(media, screen)

        // segurança: se o gesto ficou "pendurado", libera de novo
        if (pendingSwipe && SystemClock.elapsedRealtime() - pendingSince > 4000 + (Prefs.delay(this) * 1000).toLong()) {
            pendingSwipe = false; lastFrac = -1f; maxFrac = 0f
        }
        if (!Prefs.enabled(this) || pendingSwipe) return

        val now = System.currentTimeMillis()
        val stopMin = Prefs.stopMinutes(this)
        if (stopMin > 0 && now - sessionStart >= stopMin * 60_000L) {
            stop("Parado: $stopMin min de Shorts"); return
        }

        val max = Prefs.maxSecs(this)
        if (max > 0 && (now - shortStart) / 1000 >= max) { scheduleNext(); return }

        if (SystemClock.elapsedRealtime() < settleUntil) return

        // ---- Fonte 1: MediaSession (posição) ----
        if (media != null && media.playing && media.pos >= 0) {
            if (media.title != null && lastTitle != null && media.title != lastTitle) {
                // trocou de vídeo sem ser por nós: recomeça a contagem
                lastPosMs = -1L; maxPosMs = 0L; mediaReads = 0
            }
            lastTitle = media.title ?: lastTitle
            mediaReads++
            val pos = media.pos
            val dur = media.dur
            Prefs.setSource(this, if (dur > 0) "MediaSession ✅" else "MediaSession (repetição) ✅")

            val nearEnd = dur > 0 && pos >= dur - 350
            // repetiu: o tempo voltou para o começo depois de ter avançado
            val looped = mediaReads > 3 && maxPosMs >= 2500 && pos < 1500 && lastPosMs - pos > 1500
            lastPosMs = pos
            if (pos > maxPosMs) maxPosMs = pos
            if (nearEnd || looped) scheduleNext()
            return
        }

        // ---- Fonte 2: barra / texto de tempo na tela ----
        if (screen.frac != null) {
            val f = screen.frac
            Prefs.setSource(this, "Tela: ${screen.how} ✅")
            val nowE = SystemClock.elapsedRealtime()
            val tot = screen.total
            // tempo voltou para trás: ou o Short repetiu (estava no finalzinho)
            // ou você passou para outro Short com o dedo (estava no meio) → recomeça a contagem
            val dropped = lastFrac >= 0f && f < lastFrac - 0.001f   // o tempo só anda para frente, a não ser que repita ou troque de vídeo
            val tempoAntes = if (expectTotal > 0) expectTotal else tot
            val faltavaSeg = if (lastFrac >= 0f && tempoAntes > 0) (1f - lastFrac) * tempoAntes else 99f
            val looped = dropped && f < 0.2f && faltavaSeg <= 2.5f && (tot == 0 || tot == expectTotal)
            if (tot > 0 && tot != expectTotal && expectTotal > 0 && !looped) {
                // outro vídeo (duração diferente): passou com o dedo
                note("você passou (novo Short de ${tot}s)"); maxFrac = 0f; lastFrac = -1f; expectEndAt = 0L
            } else if (dropped && !looped) {
                note("você passou ou voltou o vídeo"); maxFrac = 0f; lastFrac = -1f; expectEndAt = 0L
            }
            if (tot > 0 && (tot != expectTotal || expectEndAt == 0L)) {
                expectTotal = tot
                expectEndAt = nowE + ((1f - f) * tot * 1000).toLong()
            }
            val atEnd = f >= 0.985f
            // reserva: o texto parou de atualizar, mas a duração do vídeo já passou
            val overdue = expectEndAt > 0 && nowE > expectEndAt + 2500
            lastFrac = f
            if (f > maxFrac) maxFrac = f
            if (atEnd || looped || overdue) {
                note(when { atEnd -> "fim (${(f * 100).toInt()}%)"; looped -> "repetiu"; else -> "fim pela duração (${tot}s)" })
                scheduleNext()
            }
            return
        }

        Prefs.setSource(this, "Nenhuma ❌ — veja Avançado → Diagnóstico")
    }

    private fun scheduleNext() {
        pendingSwipe = true
        pendingSince = SystemClock.elapsedRealtime()
        val delayMs = (Prefs.delay(this) * 1000).toLong()
        h.postDelayed({
            if (!Prefs.enabled(this) || !onShorts) { pendingSwipe = false; return@postDelayed }
            count++
            val stopV = Prefs.stopVideos(this)
            if (stopV > 0 && count >= stopV) {
                stop("Parado: $count Shorts assistidos"); return@postDelayed
            }
            swipeUp()
        }, delayMs)
    }

    private fun stop(msg: String) {
        Prefs.setEnabled(this, false)
        pendingSwipe = false
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun swipeUp() {
        // desliza dentro da janela do YouTube (tela cheia, pop-up ou tela dividida)
        val dm = resources.displayMetrics
        val b = if (ytBounds.width() > 0 && ytBounds.height() > 0) Rect(ytBounds)
                else Rect(0, 0, dm.widthPixels, dm.heightPixels)
        val x = b.exactCenterX()
        val path = Path().apply {
            moveTo(x, b.top + b.height() * 0.72f)
            lineTo(x, b.top + b.height() * 0.28f)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 220))
            .build()
        ignoreScrollUntil = System.currentTimeMillis() + 1500
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { note("deslizou ✅"); newShort() }
            override fun onCancelled(d: GestureDescription?) { note("gesto cancelado ❌"); pendingSwipe = false }
        }, null)
        if (!ok) { note("gesto recusado ❌"); pendingSwipe = false }
    }

    // ---------- MediaSession ----------

    private data class Media(val pos: Long, val dur: Long, val title: String?, val playing: Boolean, val info: String)

    private var lastMediaError = ""

    private fun readMedia(): Media? {
        val msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        val sessions: List<MediaController> = try {
            msm.getActiveSessions(ComponentName(this, MediaListener::class.java))
        } catch (e: SecurityException) {
            lastMediaError = "sem permissão de notificações"; return null
        }
        lastMediaError = "sessões ativas: ${sessions.size} [${sessions.joinToString { it.packageName.substringAfterLast('.') }}]"
        val c = sessions.firstOrNull { it.packageName == yt } ?: return null
        val st = c.playbackState
        if (st == null) { lastMediaError += " · YouTube sem estado"; return null }
        val meta = c.metadata
        val dur = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val playing = st.state == PlaybackState.STATE_PLAYING
        var pos = st.position
        if (playing && st.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        if (dur > 0) pos = pos.coerceIn(0, dur)
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val info = "estado=${st.state} pos=${pos / 1000}s dur=${dur / 1000}s título=${if (title != null) "sim" else "não"}"
        return Media(pos, dur, title, playing, info)
    }

    // ---------- tela (acessibilidade) ----------

    private data class Screen(val frac: Float?, val how: String, val nodes: Int, val dump: String, val extra: String, val total: Int = 0)

    private val timeRx = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val unitRx = Regex("""(\d+)\s*(horas?|hours?|minutos?|minutes?|min|segundos?|seconds?|seg|sec)\b""", RegexOption.IGNORE_CASE)
    private val splitRx = Regex("""\s(?:de|of)\s|/""", RegexOption.IGNORE_CASE)

    /** segundos de um trecho como "1 minuto 2 segundos", "1 minuto", "1:02" */
    private fun seconds(part: String): Int? {
        timeRx.find(part)?.let { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt(); val c = m.groupValues[3].toIntOrNull()
            return if (c != null) a * 3600 + b * 60 + c else a * 60 + b
        }
        var total = 0; var found = false
        for (m in unitRx.findAll(part)) {
            found = true
            val v = m.groupValues[1].toInt()
            val u = m.groupValues[2].lowercase()
            total += when {
                u.startsWith("h") -> v * 3600
                u.startsWith("min") -> v * 60
                else -> v
            }
        }
        return if (found) total else null
    }

    /** "atual de total" → fração. Ex.: "0 minutos 32 segundos de 1 minuto", "0:12 / 0:30" */
    private fun parseFrac(s: String): Float? {
        val parts = s.split(splitRx)
        if (parts.size < 2) return null
        val cur = seconds(parts[0]) ?: return null
        val tot = seconds(parts[1]) ?: return null
        if (tot <= 0 || cur > tot) return null
        parsedTotal = tot
        return cur.toFloat() / tot
    }
    private var parsedTotal = 0

    private fun readScreen(): Screen {
        val roots = runCatching { windows.mapNotNull { it.root }.filter { it.packageName == yt } }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: listOfNotNull(rootInActiveWindow)
        var best: Float? = null
        var how = ""
        var anyRange: Float? = null
        var sample = ""
        var total = 0
        var anyRangeHow = ""
        var n = 0
        val dump = StringBuilder()
        for (root in roots) {
            walk(root, 2500) { node ->
                n++
                val id = node.viewIdResourceName?.substringAfter(":id/") ?: ""
                val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
                val progressy = id.contains("progress") || id.contains("seek") || id.contains("time_bar") ||
                    id.contains("scrub") || cls.contains("SeekBar") || cls.contains("ProgressBar")
                // o Android guarda cópias da tela; força ler o valor atual do tempo
                if (progressy || node.contentDescription != null) runCatching { node.refresh() }
                val desc = (node.contentDescription ?: node.text)?.toString() ?: ""
                val r = node.rangeInfo

                if (r != null && r.max > r.min) {
                    val f = ((r.current - r.min) / (r.max - r.min)).coerceIn(0f, 1f)
                    if (progressy && best == null) { best = f; how = "barra ($id$cls)" }
                    else if (anyRange == null) { anyRange = f; anyRangeHow = "faixa ($id$cls)" }
                }
                if (best == null && desc.isNotEmpty() && (progressy || desc.contains(" de ") || desc.contains(" of ") || desc.contains("/"))) {
                    parseFrac(desc)?.let { best = it; how = "texto de tempo"; total = parsedTotal; sample = desc.take(50).replace('\n', ' ') }
                }
                if ((id.isNotEmpty() || r != null) && dump.length < 3500) {
                    dump.append(id.ifEmpty { "-" }).append(' ').append(cls)
                    if (r != null) dump.append(" range=").append(r.current).append('/').append(r.max)
                    if (desc.isNotEmpty()) dump.append(" \"").append(desc.take(40).replace('\n', ' ')).append('"')
                    dump.append('\n')
                }
                false
            }
        }
        // faixa genérica (sem nome de barra) só aparece no diagnóstico, não decide nada
        val extra = if (best == null && anyRange != null) " · ${anyRangeHow} ${(anyRange!! * 100).toInt()}%" else ""
        return Screen(best, how, n, dump.toString(), extra + (if (sample.isNotEmpty()) " · lido: \"$sample\"" else ""), total)
    }

    private fun note(t: String) {
        val hm = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        log.addLast("$hm $t"); while (log.size > 8) log.removeFirst()
    }

    private fun maybeWriteDiag(media: Media?, screen: Screen) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDiagAt < 2000) return
        lastDiagAt = now
        val txt = buildString {
            append("v1.9 · Shorts na tela: sim · janela ${ytBounds.width()}x${ytBounds.height()}\n")
            append("MediaSession: ").append(media?.info ?: "não encontrada").append('\n')
            append("  ").append(lastMediaError).append('\n')
            append("Tela: ").append(screen.frac?.let { "${(it * 100).toInt()}% via ${screen.how}" } ?: "sem barra/tempo")
            append(screen.extra).append(" · ${screen.nodes} itens lidos")
            if (expectEndAt > 0) append("\nFim previsto em ${((expectEndAt - SystemClock.elapsedRealtime()) / 1000)}s")
            val hm = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            append("\nDiagnóstico de $hm · últimos eventos:\n").append(if (log.isEmpty()) "(nenhum)" else log.joinToString("\n"))
        }
        Prefs.setDiag(this, txt, screen.dump)
    }

    // ---------- Pular anúncio (vídeos normais do YouTube) ----------

    private var lastAdScan = 0L
    private var lastAdClick = 0L
    private val skipIds = listOf("skip_ad_button", "skip_ad", "ad_skip", "modern_skip_ad", "skip_button")
    private val skipWords = listOf("pular anúncio", "pular anúncios", "pular anuncio", "skip ad", "skip ads",
        "saltar anuncio", "saltar anuncios", "omitir anuncio", "omitir anuncios", "omitir anúncio")

    /** Toca no botão "Pular anúncio" que o próprio YouTube mostra. Anúncio sem botão não é mexido. */
    private fun trySkipAd() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAdScan < 500 || now - lastAdClick < 2500) return
        lastAdScan = now
        val roots = runCatching { windows.mapNotNull { it.root }.filter { it.packageName == yt } }.getOrNull().orEmpty()
        for (root in roots) {
            var target: AccessibilityNodeInfo? = null
            walk(root, 1500) { n ->
                val id = n.viewIdResourceName?.substringAfter(":id/") ?: ""
                val txt = ((n.text ?: n.contentDescription)?.toString() ?: "").trim().lowercase()
                val byId = skipIds.any { id.contains(it) }
                val byText = txt.isNotEmpty() && txt.length < 40 && skipWords.any { txt.startsWith(it) }
                if ((byId || byText) && n.isVisibleToUser) target = n
                target != null
            }
            val t = target ?: continue
            // sobe até achar algo clicável
            var c: AccessibilityNodeInfo? = t
            while (c != null && !c.isClickable) c = c.parent
            val ok = c?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true || tapOn(t)
            if (ok) {
                lastAdClick = now
                Prefs.addAdSkipped(this)
                note("pulou anúncio ⏩")
            }
            return
        }
    }

    private fun tapOn(n: AccessibilityNodeInfo): Boolean {
        val r = Rect(); n.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        val p = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build()
        return dispatchGesture(g, null, null)
    }

    /** acha a janela do YouTube com Shorts, mesmo que não esteja em foco (pop-up / tela dividida) */
    private fun findShortsWindow(): Boolean {
        val ws = runCatching { windows }.getOrNull().orEmpty()
        for (w in ws) {
            val r = w.root ?: continue
            if (r.packageName == yt && isShortsScreen(r)) {
                w.getBoundsInScreen(ytBounds)
                return true
            }
        }
        val r = rootInActiveWindow ?: return false
        if (r.packageName == yt && isShortsScreen(r)) {
            r.getBoundsInScreen(ytBounds)
            return true
        }
        return false
    }

    private fun isShortsScreen(root: AccessibilityNodeInfo): Boolean {
        var found = false
        walk(root, 1500) { n ->
            val id = n.viewIdResourceName ?: ""
            if (id.contains("reel_") || id.contains("shorts_")) found = true
            found
        }
        return found
    }

    private fun walk(root: AccessibilityNodeInfo, limit: Int, visit: (AccessibilityNodeInfo) -> Boolean) {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < limit) {
            val n = stack.removeLast()
            seen++
            if (visit(n)) return
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.add(it) }
        }
    }
}
