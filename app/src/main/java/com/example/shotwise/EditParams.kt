package com.example.shotwise

import org.json.JSONObject

enum class FrameStyle(val label: String) { NONE("None"), PLAIN("Plain"), WHITE("White"), PAPER("Paper"), BLACK("Black"), NEGATIVE("Negative"), SPECS("Specs") }

/** Hue bands for the HSL mixer: red, orange, yellow, green, aqua, blue, purple, magenta */
val HSL_BANDS = listOf("Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta")
val HSL_HUES = floatArrayOf(0f, 30f, 60f, 120f, 180f, 220f, 275f, 315f)

data class EditParams(
    // Light (-1..1)
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val fade: Float = 0f,            // 0..1
    val temperature: Float = 0f,     // -1 cool .. 1 warm
    val tint: Float = 0f,            // -1 green .. 1 magenta
    // Color
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val hslHue: List<Float> = List(8) { 0f },
    val hslSat: List<Float> = List(8) { 0f },
    val hslLum: List<Float> = List(8) { 0f },
    val shadowHue: Float = 0f, val shadowSat: Float = 0f,
    val highlightHue: Float = 0f, val highlightSat: Float = 0f,
    val curveShadow: Float = 0f, val curveMid: Float = 0f, val curveHigh: Float = 0f,
    // Effects (0..1)
    val grain: Float = 0f,
    val halation: Float = 0f,
    val glow: Float = 0f,
    val lightLeak: Float = 0f,
    val scratches: Float = 0f,
    val dust: Float = 0f,
    val motion: Float = 0f,
    val vignette: Float = 0f,
    // Finish
    val frame: FrameStyle = FrameStyle.NONE,
    val dateStamp: Boolean = false,
    val lookId: String = "none",
    val cropAspect: Float = 0f,       // 0 = original, else w/h
    val rotation: Int = 0,
    val seed: Int = 7,
) {
    fun toJson(): String {
        val o = JSONObject()
        o.put("exposure", exposure); o.put("contrast", contrast); o.put("highlights", highlights)
        o.put("shadows", shadows); o.put("whites", whites); o.put("blacks", blacks); o.put("fade", fade)
        o.put("temperature", temperature); o.put("tint", tint); o.put("saturation", saturation)
        o.put("vibrance", vibrance)
        o.put("hslHue", org.json.JSONArray(hslHue.map { it.toDouble() }))
        o.put("hslSat", org.json.JSONArray(hslSat.map { it.toDouble() }))
        o.put("hslLum", org.json.JSONArray(hslLum.map { it.toDouble() }))
        o.put("shadowHue", shadowHue); o.put("shadowSat", shadowSat)
        o.put("highlightHue", highlightHue); o.put("highlightSat", highlightSat)
        o.put("curveShadow", curveShadow); o.put("curveMid", curveMid); o.put("curveHigh", curveHigh)
        o.put("grain", grain); o.put("halation", halation); o.put("glow", glow)
        o.put("lightLeak", lightLeak); o.put("scratches", scratches); o.put("dust", dust)
        o.put("motion", motion); o.put("vignette", vignette)
        o.put("frame", frame.name); o.put("dateStamp", dateStamp); o.put("lookId", lookId)
        o.put("cropAspect", cropAspect); o.put("rotation", rotation); o.put("seed", seed)
        return o.toString()
    }

    companion object {
        fun fromJson(s: String): EditParams = try {
            val o = JSONObject(s)
            fun f(k: String) = o.optDouble(k, 0.0).toFloat()
            fun l(k: String): List<Float> {
                val a = o.optJSONArray(k) ?: return List(8) { 0f }
                return List(8) { i -> a.optDouble(i, 0.0).toFloat() }
            }
            EditParams(
                f("exposure"), f("contrast"), f("highlights"), f("shadows"), f("whites"), f("blacks"),
                f("fade"), f("temperature"), f("tint"), f("saturation"), f("vibrance"),
                l("hslHue"), l("hslSat"), l("hslLum"),
                f("shadowHue"), f("shadowSat"), f("highlightHue"), f("highlightSat"),
                f("curveShadow"), f("curveMid"), f("curveHigh"),
                f("grain"), f("halation"), f("glow"), f("lightLeak"), f("scratches"), f("dust"),
                f("motion"), f("vignette"),
                runCatching { FrameStyle.valueOf(o.optString("frame", "NONE")) }.getOrDefault(FrameStyle.NONE),
                o.optBoolean("dateStamp", false), o.optString("lookId", "none"),
                f("cropAspect"), o.optInt("rotation", 0), o.optInt("seed", 7)
            )
        } catch (e: Exception) { EditParams() }
    }
}

data class FilmLook(val id: String, val name: String, val blurb: String, val params: EditParams)

val FILM_LOOKS: List<FilmLook> = listOf(
    FilmLook("none", "Original", "No look applied", EditParams()),
    FilmLook("portra", "Pastel", "Warm skin, soft pastel", EditParams(
        exposure = 0.08f, contrast = -0.08f, highlights = -0.2f, shadows = 0.15f, fade = 0.12f,
        temperature = 0.18f, tint = 0.04f, saturation = -0.05f, vibrance = 0.12f, grain = 0.25f,
        shadowHue = 200f, shadowSat = 0.08f, highlightHue = 35f, highlightSat = 0.12f, lookId = "portra")),
    FilmLook("gold", "Golden", "Sunny, golden nostalgia", EditParams(
        exposure = 0.05f, contrast = 0.1f, temperature = 0.35f, tint = 0.05f, saturation = 0.12f,
        fade = 0.1f, grain = 0.35f, vignette = 0.25f, highlightHue = 40f, highlightSat = 0.2f, lookId = "gold")),
    FilmLook("cine800", "Night", "Tungsten night, teal shadows", EditParams(
        contrast = 0.15f, temperature = -0.15f, tint = -0.05f, saturation = 0.05f, grain = 0.5f,
        halation = 0.55f, shadowHue = 190f, shadowSat = 0.3f, highlightHue = 20f, highlightSat = 0.25f,
        vignette = 0.2f, lookId = "cine800")),
    FilmLook("trix", "Grit", "Gritty black and white", EditParams(
        contrast = 0.3f, saturation = -1f, blacks = -0.1f, whites = 0.1f, grain = 0.7f, vignette = 0.3f, lookId = "trix")),
    FilmLook("fade", "Faded", "Matte, lifted blacks", EditParams(
        contrast = -0.15f, fade = 0.4f, saturation = -0.15f, temperature = 0.06f, grain = 0.2f, lookId = "fade")),
    FilmLook("slide", "Slide", "Punchy, saturated chrome", EditParams(
        contrast = 0.25f, saturation = 0.3f, vibrance = 0.2f, blacks = -0.12f, vignette = 0.15f, lookId = "slide")),
    FilmLook("dream", "Dream", "Glow and light leaks", EditParams(
        exposure = 0.1f, contrast = -0.1f, fade = 0.15f, glow = 0.6f, halation = 0.3f, lightLeak = 0.5f,
        temperature = 0.12f, saturation = 0.05f, grain = 0.2f, lookId = "dream")),
    FilmLook("expired", "Expired", "Dust, scratches, color drift", EditParams(
        contrast = 0.05f, fade = 0.3f, temperature = 0.2f, tint = 0.18f, saturation = -0.1f, grain = 0.6f,
        scratches = 0.6f, dust = 0.7f, lightLeak = 0.35f, vignette = 0.35f, lookId = "expired")),
    FilmLook("noir", "Noir", "Deep contrast mono", EditParams(
        contrast = 0.45f, saturation = -1f, blacks = -0.25f, highlights = -0.1f, grain = 0.45f, vignette = 0.5f, lookId = "noir")),
)
