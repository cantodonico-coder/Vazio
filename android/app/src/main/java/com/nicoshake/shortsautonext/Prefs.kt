package com.nicoshake.shortsautonext

import android.content.Context

object Prefs {
    private const val FILE = "cfg"

    fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun enabled(c: Context) = sp(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("enabled", v).apply()

    /** atraso entre vídeos (s) */
    fun delay(c: Context) = sp(c).getFloat("delay", 0f)
    /** opcional: pular Short após X s (0 = assistir inteiro) */
    fun maxSecs(c: Context) = sp(c).getInt("maxSecs", 0)
    /** parar após N vídeos (0 = sem limite) */
    fun stopVideos(c: Context) = sp(c).getInt("stopVideos", 0)
    /** parar após N minutos (0 = sem limite) */
    fun stopMinutes(c: Context) = sp(c).getInt("stopMinutes", 0)

    /** tocar sozinho em "Pular anúncio" nos vídeos do YouTube */
    fun skipAds(c: Context) = sp(c).getBoolean("skipAds", true)
    fun setSkipAds(c: Context, v: Boolean) = sp(c).edit().putBoolean("skipAds", v).apply()
    fun adsSkipped(c: Context) = sp(c).getInt("adsSkipped", 0)
    fun addAdSkipped(c: Context) = sp(c).edit().putInt("adsSkipped", adsSkipped(c) + 1).apply()

    /** diagnóstico: de onde o serviço está lendo o tempo do Short */
    fun source(c: Context) = sp(c).getString("source", "—") ?: "—"
    fun setSource(c: Context, v: String) {
        if (source(c) != v) sp(c).edit().putString("source", v).apply()
    }

    /** diagnóstico detalhado (gravado pelo serviço a cada ~2 s nos Shorts) */
    fun diag(c: Context) = sp(c).getString("diag", "") ?: ""
    fun dump(c: Context) = sp(c).getString("dump", "") ?: ""
    fun setDiag(c: Context, d: String, dump: String) =
        sp(c).edit().putString("diag", d).putString("dump", dump).apply()
}
