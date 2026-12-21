package com.nicoshake.shortsautonext

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.SharedPreferences
import android.graphics.Path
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
    private var ignoreScrollUntil = 0L
    private var settleUntil = 0L

    // MediaSession
    private var lastPosMs = -1L
    private var maxPosMs = 0L
    private var lastTitle: String? = null
    private var mediaReads = 0

    // tela
    private var lastFrac = -1f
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
    }

    private fun resetSession() {
        count = 0
        sessionStart = System.currentTimeMillis()
        newShort()
    }

    private fun newShort() {
        shortStart = System.currentTimeMillis()
        lastPosMs = -1L; maxPosMs = 0L; lastTitle = null; mediaReads = 0
        lastFrac = -1f; maxFrac = 0f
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
        val root = rootInActiveWindow
        onShorts = root != null && root.packageName == yt && isShortsScreen(root)
        if (!onShorts) return

        val media = readMedia()
        val screen = readScreen()
        maybeWriteDiag(media, screen)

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
            val ended = f >= 0.985f || (maxFrac >= 0.5f && lastFrac >= 0.5f && f < 0.2f && lastFrac - f > 0.3f)
            lastFrac = f
            if (f > maxFrac) maxFrac = f
            if (ended) scheduleNext()
            return
        }

        Prefs.setSource(this, "Nenhuma ❌ — veja Avançado → Diagnóstico")
    }

    private fun scheduleNext() {
        pendingSwipe = true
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
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f
        val path = Path().apply {
            moveTo(x, dm.heightPixels * 0.72f)
            lineTo(x, dm.heightPixels * 0.28f)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 220))
            .build()
        ignoreScrollUntil = System.currentTimeMillis() + 1500
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { newShort() }
            override fun onCancelled(d: GestureDescription?) { pendingSwipe = false }
        }, null)
        if (!ok) pendingSwipe = false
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

    private data class Screen(val frac: Float?, val how: String, val nodes: Int, val dump: String, val extra: String)

    private val timeRx = Regex("""(\d{1,2}):(\d{2})""")
    private val secRx = Regex("""(?:(\d+)\s*(?:minutos?|minutes?|min)\s*(?:e|and|,)?\s*)?(\d+)\s*(?:segundos?|seconds?)""", RegexOption.IGNORE_CASE)

    /** extrai "atual de total" de um texto como "0:12 de 0:30" ou "12 segundos de 30 segundos" */
    private fun parseFrac(s: String): Float? {
        val a = timeRx.findAll(s).map { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }.toList()
        val b = if (a.size >= 2) a else secRx.findAll(s).map {
            (it.groupValues[1].toIntOrNull() ?: 0) * 60 + it.groupValues[2].toInt()
        }.toList()
        if (b.size < 2) return null
        val cur = b[0]; val tot = b[1]
        if (tot <= 0 || cur > tot) return null
        return cur.toFloat() / tot
    }

    private fun readScreen(): Screen {
        val roots = runCatching { windows.mapNotNull { it.root }.filter { it.packageName == yt } }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: listOfNotNull(rootInActiveWindow)
        var best: Float? = null
        var how = ""
        var anyRange: Float? = null
        var sample = ""
        var anyRangeHow = ""
        var n = 0
        val dump = StringBuilder()
        for (root in roots) {
            walk(root, 2500) { node ->
                n++
                val id = node.viewIdResourceName?.substringAfter(":id/") ?: ""
                val cls = node.className?.toString()?.substringAfterLast('.') ?: ""
                val desc = (node.contentDescription ?: node.text)?.toString() ?: ""
                val r = node.rangeInfo
                val progressy = id.contains("progress") || id.contains("seek") || id.contains("time_bar") ||
                    id.contains("scrub") || cls.contains("SeekBar") || cls.contains("ProgressBar")

                if (r != null && r.max > r.min) {
                    val f = ((r.current - r.min) / (r.max - r.min)).coerceIn(0f, 1f)
                    if (progressy && best == null) { best = f; how = "barra ($id$cls)" }
                    else if (anyRange == null) { anyRange = f; anyRangeHow = "faixa ($id$cls)" }
                }
                if (best == null && desc.isNotEmpty() && (progressy || desc.contains(" de ") || desc.contains(" of ") || desc.contains("/"))) {
                    parseFrac(desc)?.let { best = it; how = "texto de tempo"; sample = desc.take(50).replace('\n', ' ') }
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
        return Screen(best, how, n, dump.toString(), extra + (if (sample.isNotEmpty()) " · lido: \"$sample\"" else ""))
    }

    private fun maybeWriteDiag(media: Media?, screen: Screen) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDiagAt < 2000) return
        lastDiagAt = now
        val txt = buildString {
            append("v1.3 · Shorts na tela: sim\n")
            append("MediaSession: ").append(media?.info ?: "não encontrada").append('\n')
            append("  ").append(lastMediaError).append('\n')
            append("Tela: ").append(screen.frac?.let { "${(it * 100).toInt()}% via ${screen.how}" } ?: "sem barra/tempo")
            append(screen.extra).append(" · ${screen.nodes} itens lidos")
        }
        Prefs.setDiag(this, txt, screen.dump)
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
