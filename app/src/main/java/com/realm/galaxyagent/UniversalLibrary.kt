package com.realm.galaxyagent

import android.graphics.Color
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Fast, offline universal reference library for Galaxy Agent:
 * - Exact mathematical geometric shapes (2D & 3D) WITH custom user dimensions!
 * - Category disambiguation (molecules/diagrams, brand logos, creators, vehicles, animals, plants, devices).
 * - Multi-item series expansion (e.g. "all Samsung S series phones" -> S1..S26 Ultra in order).
 * - Samsung One UI Settings exact path map (e.g. Double tap to turn on -> Advanced features).
 * - Natural-language one-shot / daily schedule parser ("send hi to X at 11:15 pm").
 */
object UniversalLibrary {

    // ===== 1. GEOMETRIC SHAPES WITH DIMENSIONS =====

    data class ShapeRenderSpec(
        val name: String,
        val dimensionLabel: String,
        val paths: List<List<Pair<Float, Float>>>, // normalized 0..1000 inside uniform square canvas
        val accentHex: Int = Color.parseColor("#00E5FF")
    )

    private val SHAPE_KEYWORDS = setOf(
        "circle", "disc", "oval", "ellipse", "square", "rectangle", "rect", "triangle",
        "equilateral", "isosceles", "right triangle", "pentagon", "hexagon", "heptagon",
        "octagon", "nonagon", "decagon", "star", "heart", "diamond", "rhombus",
        "trapezoid", "trapezium", "parallelogram", "crescent", "moon shape", "arrow",
        "cross", "plus", "ring", "annulus", "cube", "cuboid", "box shape", "sphere",
        "cylinder", "cone", "pyramid", "prism", "polygon", "line"
    )

    fun isShapeRequest(rawQuery: String): Boolean {
        val l = rawQuery.lowercase(Locale.US)
        if (Regex("""\b(?:logo|icon|brand|pokemon|molecule|chemical|phone|car|bike|person)\b""").containsMatchIn(l)) {
            return false
        }
        if (Regex("""\b(?:draw|sketch|show|plot)\b""").containsMatchIn(l)) {
            return SHAPE_KEYWORDS.any { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(l) }
        }
        return SHAPE_KEYWORDS.any { l.trim() == it || l.trim().startsWith("$it ") }
    }

    /** Generates crisp mathematical strokes in normalized 0..1000 space with user dimension labels. */
    fun buildShapeSpec(rawQuery: String): ShapeRenderSpec? {
        val l = rawQuery.lowercase(Locale.US).trim()
        val nums = Regex("""(\d+(?:\.\d+)?)""").findAll(l).mapNotNull { it.groupValues[1].toFloatOrNull() }.toList()
        val unit = Regex("""\b(cm|mm|m|in|inch|inches|px|dp|ft|units?)\b""").find(l)?.groupValues?.get(1).orEmpty()
        fun fmt(v: Float): String {
            val s = if (v % 1f == 0f) v.toInt().toString() else String.format(Locale.US, "%.1f", v)
            return if (unit.isNotEmpty()) "$s$unit" else s
        }

        val cx = 500f
        val cy = 490f

        return when {
            l.contains("circle") || l.contains("disc") || l.contains("ring") || l.contains("annulus") -> {
                val rVal = nums.firstOrNull()
                val label = when {
                    l.contains("diameter") && rVal != null -> "d = ${fmt(rVal)}"
                    rVal != null -> "r = ${fmt(rVal)}"
                    else -> "r = 1"
                }
                val pts = circlePoly(cx, cy, 330f, 64)
                val paths = mutableListOf(pts)
                if (l.contains("ring") || l.contains("annulus")) {
                    paths.add(circlePoly(cx, cy, 195f, 52))
                } else {
                    // Radius guideline
                    paths.add(listOf(cx to cy, (cx + 330f) to cy))
                }
                ShapeRenderSpec(if (l.contains("ring") || l.contains("annulus")) "Ring" else "Circle", label, paths, Color.parseColor("#00E5FF"))
            }

            l.contains("oval") || l.contains("ellipse") -> {
                val a = nums.getOrNull(0) ?: 2f
                val b = nums.getOrNull(1) ?: 1f
                val ratio = (a / b).coerceIn(0.42f, 2.2f)
                val rx = if (ratio >= 1f) 370f else 370f * ratio
                val ry = if (ratio >= 1f) 370f / ratio else 370f
                val pts = (0..64).map { i ->
                    val ang = i * 2.0 * PI / 64.0
                    (cx + (rx * cos(ang)).toFloat()) to (cy + (ry * sin(ang)).toFloat())
                }
                val dim = if (nums.size >= 2) "${fmt(a)} × ${fmt(b)}" else "Ellipse"
                ShapeRenderSpec("Ellipse", dim, listOf(pts), Color.parseColor("#38BDF8"))
            }

            l.contains("square") -> {
                val s = nums.firstOrNull()
                val half = 290f
                val sq = listOf(
                    (cx - half) to (cy - half),
                    (cx + half) to (cy - half),
                    (cx + half) to (cy + half),
                    (cx - half) to (cy + half),
                    (cx - half) to (cy - half)
                )
                val label = if (s != null) "${fmt(s)} × ${fmt(s)}" else "Equal sides"
                ShapeRenderSpec("Square", label, listOf(sq), Color.parseColor("#2DD4BF"))
            }

            l.contains("rectangle") || l.contains("rect") -> {
                val wVal = nums.getOrNull(0) ?: 160f
                val hVal = nums.getOrNull(1) ?: 100f
                val ratio = (wVal / max(hVal, 0.01f)).coerceIn(0.32f, 3.0f)
                val hw = if (ratio >= 1f) 360f else 360f * ratio
                val hh = if (ratio >= 1f) 360f / ratio else 360f
                val rect = listOf(
                    (cx - hw) to (cy - hh),
                    (cx + hw) to (cy - hh),
                    (cx + hw) to (cy + hh),
                    (cx - hw) to (cy + hh),
                    (cx - hw) to (cy - hh)
                )
                val label = if (nums.size >= 2) "${fmt(wVal)} × ${fmt(hVal)}" else "${fmt(wVal)} × ${fmt(hVal)} (default)"
                ShapeRenderSpec("Rectangle", label, listOf(rect), Color.parseColor("#64FFDA"))
            }

            l.contains("right triangle") || l.contains("3 4 5") || l.contains("3,4,5") -> {
                val a = nums.getOrNull(0) ?: 3f
                val b = nums.getOrNull(1) ?: 4f
                val ratio = (a / max(b, 0.01f)).coerceIn(0.35f, 2.5f)
                val w = if (ratio >= 1f) 560f else 560f * ratio
                val h = if (ratio >= 1f) 560f / ratio else 560f
                val x0 = cx - w / 2f
                val y0 = cy + h / 2f
                val tri = listOf(x0 to y0, (x0 + w) to y0, x0 to (y0 - h), x0 to y0)
                val sq = 54f
                val rightMark = listOf((x0 + sq) to y0, (x0 + sq) to (y0 - sq), x0 to (y0 - sq))
                val label = when {
                    nums.size >= 3 -> "Sides ${fmt(nums[0])}, ${fmt(nums[1])}, ${fmt(nums[2])}"
                    nums.size == 2 -> "Base ${fmt(a)} • Height ${fmt(b)}"
                    else -> "90° Right Triangle"
                }
                ShapeRenderSpec("Right Triangle", label, listOf(tri, rightMark), Color.parseColor("#FCD34D"))
            }

            l.contains("triangle") -> {
                val pts = regularPoly(cx, cy + 35f, 355f, 3, -90.0)
                val label = when {
                    nums.size >= 3 -> "Sides ${fmt(nums[0])}, ${fmt(nums[1])}, ${fmt(nums[2])}"
                    nums.size == 2 -> "Base ${fmt(nums[0])} • H ${fmt(nums[1])}"
                    nums.size == 1 -> "Side = ${fmt(nums[0])}"
                    else -> "Equilateral Triangle"
                }
                ShapeRenderSpec("Triangle", label, listOf(pts), Color.parseColor("#FCD34D"))
            }

            l.contains("pentagon") -> polySpec("Pentagon", 5, nums.firstOrNull(), ::fmt, Color.parseColor("#A78BFA"))
            l.contains("hexagon") -> polySpec("Hexagon", 6, nums.firstOrNull(), ::fmt, Color.parseColor("#8B5CF6"))
            l.contains("heptagon") -> polySpec("Heptagon", 7, nums.firstOrNull(), ::fmt, Color.parseColor("#C084FC"))
            l.contains("octagon") -> polySpec("Octagon", 8, nums.firstOrNull(), ::fmt, Color.parseColor("#F472B6"))
            l.contains("nonagon") -> polySpec("Nonagon", 9, nums.firstOrNull(), ::fmt, Color.parseColor("#FB7185"))
            l.contains("decagon") -> polySpec("Decagon", 10, nums.firstOrNull(), ::fmt, Color.parseColor("#34D399"))

            l.contains("star") -> {
                val points = nums.firstOrNull()?.toInt()?.takeIf { it in 3..16 } ?: 5
                val outer = 345f
                val inner = outer * 0.43f
                val pts = (0..(points * 2)).map { i ->
                    val ang = (-90.0 + i * (180.0 / points)) * PI / 180.0
                    val r = if (i % 2 == 0) outer else inner
                    (cx + (r * cos(ang)).toFloat()) to (cy + (r * sin(ang)).toFloat())
                }
                ShapeRenderSpec("$points-Point Star", "Geometric Star", listOf(pts), Color.parseColor("#FBBF24"))
            }

            l.contains("diamond") || l.contains("rhombus") -> {
                val dw = nums.getOrNull(0) ?: 1f
                val dh = nums.getOrNull(1) ?: 1.35f
                val ratio = (dw / max(dh, 0.01f)).coerceIn(0.45f, 2.0f)
                val hw = if (ratio >= 1f) 340f else 340f * ratio
                val hh = if (ratio >= 1f) 340f / ratio else 340f
                val pts = listOf(cx to (cy - hh), (cx + hw) to cy, cx to (cy + hh), (cx - hw) to cy, cx to (cy - hh))
                val label = if (nums.size >= 2) "d1=${fmt(dw)} • d2=${fmt(dh)}" else "Rhombus"
                ShapeRenderSpec("Diamond", label, listOf(pts), Color.parseColor("#38BDF8"))
            }

            l.contains("trapezoid") || l.contains("trapezium") -> {
                val topW = 190f
                val botW = 355f
                val hh = 210f
                val pts = listOf(
                    (cx - topW) to (cy - hh),
                    (cx + topW) to (cy - hh),
                    (cx + botW) to (cy + hh),
                    (cx - botW) to (cy + hh),
                    (cx - topW) to (cy - hh)
                )
                val label = if (nums.size >= 2) "${fmt(nums[0])} / ${fmt(nums[1])}" else "Trapezoid"
                ShapeRenderSpec("Trapezoid", label, listOf(pts), Color.parseColor("#2DD4BF"))
            }

            l.contains("parallelogram") -> {
                val skew = 95f
                val hw = 270f
                val hh = 190f
                val pts = listOf(
                    (cx - hw + skew) to (cy - hh),
                    (cx + hw + skew) to (cy - hh),
                    (cx + hw - skew) to (cy + hh),
                    (cx - hw - skew) to (cy + hh),
                    (cx - hw + skew) to (cy - hh)
                )
                val label = if (nums.size >= 2) "b=${fmt(nums[0])} • h=${fmt(nums[1])}" else "Parallelogram"
                ShapeRenderSpec("Parallelogram", label, listOf(pts), Color.parseColor("#67E8F9"))
            }

            l.contains("heart") -> {
                val pts = (0..64).map { i ->
                    val t = i * 2.0 * PI / 64.0
                    val x = 16.0 * sin(t) * sin(t) * sin(t)
                    val y = 13.0 * cos(t) - 5.0 * cos(2 * t) - 2.0 * cos(3 * t) - cos(4 * t)
                    (cx + (x * 20.0).toFloat()) to (cy - (y * 20.0).toFloat())
                }
                ShapeRenderSpec("Heart", "Parametric Curve", listOf(pts), Color.parseColor("#FB7185"))
            }

            l.contains("crescent") || l.contains("moon shape") -> {
                val outer = (0..40).map { i ->
                    val ang = (-115.0 + i * 230.0 / 40.0) * PI / 180.0
                    (cx + (310f * cos(ang)).toFloat()) to (cy + (310f * sin(ang)).toFloat())
                }
                val inner = (40 downTo 0).map { i ->
                    val ang = (-82.0 + i * 164.0 / 40.0) * PI / 180.0
                    (cx + 125f + (250f * cos(ang)).toFloat()) to (cy + (250f * sin(ang)).toFloat())
                }
                ShapeRenderSpec("Crescent", "Lunar Arc", listOf(outer + inner + outer.first()), Color.parseColor("#FDE68A"))
            }

            l.contains("arrow") -> {
                val pts = listOf(
                    160f to 420f, 560f to 420f, 560f to 275f,
                    855f to 490f, 560f to 705f, 560f to 560f,
                    160f to 560f, 160f to 420f
                )
                ShapeRenderSpec("Arrow", "Vector Shape", listOf(pts), Color.parseColor("#34D399"))
            }

            l.contains("cross") || l.contains("plus") -> {
                val a = 115f
                val b = 330f
                val pts = listOf(
                    (cx - a) to (cy - b), (cx + a) to (cy - b), (cx + a) to (cy - a),
                    (cx + b) to (cy - a), (cx + b) to (cy + a), (cx + a) to (cy + a),
                    (cx + a) to (cy + b), (cx - a) to (cy + b), (cx - a) to (cy + a),
                    (cx - b) to (cy + a), (cx - b) to (cy - a), (cx - a) to (cy - a),
                    (cx - a) to (cy - b)
                )
                ShapeRenderSpec("Cross", "Orthogonal Plus", listOf(pts), Color.parseColor("#6EE7B7"))
            }

            l.contains("cube") || l.contains("cuboid") || l.contains("box shape") -> {
                val s = nums.firstOrNull()
                val hw = 205f
                val hh = if (l.contains("cuboid") && nums.size >= 2) (205f * (nums[1] / max(nums[0], 0.1f))).coerceIn(110f, 250f) else 205f
                val ox = 130f
                val oy = -115f
                val front = listOf(
                    (cx - hw - 40f) to (cy - hh + 55f),
                    (cx + hw - 40f) to (cy - hh + 55f),
                    (cx + hw - 40f) to (cy + hh + 55f),
                    (cx - hw - 40f) to (cy + hh + 55f),
                    (cx - hw - 40f) to (cy - hh + 55f)
                )
                val back = front.map { (x, y) -> (x + ox) to (y + oy) }
                val edges = (0..3).map { i -> listOf(front[i], back[i]) }
                val label = when {
                    nums.size >= 3 -> "${fmt(nums[0])} × ${fmt(nums[1])} × ${fmt(nums[2])}"
                    s != null -> "side = ${fmt(s)}"
                    else -> "3D Isometric Cube"
                }
                ShapeRenderSpec(if (l.contains("cuboid")) "Cuboid" else "Cube", label, listOf(front, back) + edges, Color.parseColor("#00E5FF"))
            }

            l.contains("sphere") -> {
                val outer = circlePoly(cx, cy, 320f, 64)
                val eq = (0..48).map { i ->
                    val ang = i * 2.0 * PI / 48.0
                    (cx + (320f * cos(ang)).toFloat()) to (cy + (95f * sin(ang)).toFloat())
                }
                val mer = (0..48).map { i ->
                    val ang = i * 2.0 * PI / 48.0
                    (cx + (115f * cos(ang)).toFloat()) to (cy + (320f * sin(ang)).toFloat())
                }
                val label = nums.firstOrNull()?.let { "r = ${fmt(it)}" } ?: "3D Sphere"
                ShapeRenderSpec("Sphere", label, listOf(outer, eq, mer), Color.parseColor("#38BDF8"))
            }

            l.contains("cylinder") -> {
                val rx = 225f
                val ry = 76f
                val topY = 265f
                val botY = 720f
                val top = (0..48).map { i -> val a = i * 2.0 * PI / 48.0; (cx + (rx * cos(a)).toFloat()) to (topY + (ry * sin(a)).toFloat()) }
                val bot = (0..48).map { i -> val a = i * 2.0 * PI / 48.0; (cx + (rx * cos(a)).toFloat()) to (botY + (ry * sin(a)).toFloat()) }
                val left = listOf((cx - rx) to topY, (cx - rx) to botY)
                val right = listOf((cx + rx) to topY, (cx + rx) to botY)
                val label = if (nums.size >= 2) "r=${fmt(nums[0])} • h=${fmt(nums[1])}" else "3D Cylinder"
                ShapeRenderSpec("Cylinder", label, listOf(top, bot, left, right), Color.parseColor("#2DD4BF"))
            }

            l.contains("cone") -> {
                val rx = 250f
                val ry = 76f
                val botY = 735f
                val apex = cx to 205f
                val base = (0..48).map { i -> val a = i * 2.0 * PI / 48.0; (cx + (rx * cos(a)).toFloat()) to (botY + (ry * sin(a)).toFloat()) }
                val sides = listOf(listOf(apex, (cx - rx) to botY), listOf(apex, (cx + rx) to botY))
                val label = if (nums.size >= 2) "r=${fmt(nums[0])} • h=${fmt(nums[1])}" else "3D Cone"
                ShapeRenderSpec("Cone", label, listOf(base) + sides, Color.parseColor("#F59E0B"))
            }

            l.contains("pyramid") -> {
                val apex = cx to 195f
                val b1 = 225f to 675f
                val b2 = 640f to 755f
                val b3 = 795f to 615f
                val b4 = 385f to 555f
                val base = listOf(b1, b2, b3, b4, b1)
                val edges = listOf(listOf(apex, b1), listOf(apex, b2), listOf(apex, b3), listOf(apex, b4))
                val label = if (nums.size >= 2) "b=${fmt(nums[0])} • h=${fmt(nums[1])}" else "3D Square Pyramid"
                ShapeRenderSpec("Pyramid", label, listOf(base) + edges, Color.parseColor("#FBBF24"))
            }

            l.contains("prism") -> {
                val f1 = 235f to 680f
                val f2 = 575f to 680f
                val f3 = 405f to 360f
                val dx = 185f
                val dy = -125f
                val front = listOf(f1, f2, f3, f1)
                val back = front.map { (x, y) -> (x + dx) to (y + dy) }
                val edges = listOf(
                    listOf(f1, (f1.first + dx) to (f1.second + dy)),
                    listOf(f2, (f2.first + dx) to (f2.second + dy)),
                    listOf(f3, (f3.first + dx) to (f3.second + dy))
                )
                ShapeRenderSpec("Triangular Prism", "3D Prism", listOf(front, back) + edges, Color.parseColor("#A78BFA"))
            }

            else -> null
        }
    }

    /**
     * Exact textbook 2D chemical structural formulas (0ms, offline, zero wrong derivatives!).
     * Fixes "draw benzene" showing nitrobenzene/chlorobenzene/random guys!
     */
    fun buildMoleculeSpec(rawQuery: String): ShapeRenderSpec? {
        val l = rawQuery.lowercase(Locale.US)
            .replace(Regex("""\b(?:draw|show|paint|display|molecule|structure|chemical|formula|diagram|of|a|an|the|me|please|on|screen)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val cx = 500f
        val cy = 490f
        return when (l) {
            "benzene", "c6h6", "benzene ring" -> {
                // Classic textbook Benzene: regular hexagon + 3 Kekulé alternating double bonds + aromatic inner ring!
                val r = 285f
                val outer = regularPoly(cx, cy, r, 6, -90.0)
                val innerCircle = circlePoly(cx, cy, r * 0.56f, 52)
                val d1 = doubleBondSegment(outer[0], outer[1], cx, cy, 0.80f)
                val d2 = doubleBondSegment(outer[2], outer[3], cx, cy, 0.80f)
                val d3 = doubleBondSegment(outer[4], outer[5], cx, cy, 0.80f)
                ShapeRenderSpec("Benzene (C₆H₆)", "Aromatic 6-Carbon Ring", listOf(outer, innerCircle, d1, d2, d3), Color.parseColor("#00E5FF"))
            }
            "cyclohexane", "c6h12" -> {
                val outer = regularPoly(cx, cy, 290f, 6, -90.0)
                ShapeRenderSpec("Cyclohexane (C₆H₁₂)", "Saturated 6-Carbon Ring", listOf(outer), Color.parseColor("#2DD4BF"))
            }
            "toluene", "c7h8", "methylbenzene" -> {
                val r = 250f
                val outer = regularPoly(cx, cy + 40f, r, 6, -90.0)
                val innerCircle = circlePoly(cx, cy + 40f, r * 0.56f, 48)
                val methylStem = listOf(outer[0], outer[0].first to (outer[0].second - 165f))
                ShapeRenderSpec("Toluene (C₆H₅CH₃)", "Methylbenzene Ring", listOf(outer, innerCircle, methylStem), Color.parseColor("#38BDF8"))
            }
            "phenol", "c6h5oh" -> {
                val r = 245f
                val outer = regularPoly(cx, cy + 40f, r, 6, -90.0)
                val innerCircle = circlePoly(cx, cy + 40f, r * 0.56f, 48)
                val ohStem = listOf(outer[0], outer[0].first to (outer[0].second - 160f))
                val oCircle = circlePoly(outer[0].first, outer[0].second - 195f, 36f, 24)
                ShapeRenderSpec("Phenol (C₆H₅OH)", "Hydroxybenzene", listOf(outer, innerCircle, ohStem, oCircle), Color.parseColor("#F472B6"))
            }
            "naphthalene", "c10h8" -> {
                val r = 195f
                val dx = (r * cos(PI / 6.0)).toFloat()
                val leftRing = regularPoly(cx - dx, cy, r, 6, -90.0)
                val rightRing = regularPoly(cx + dx, cy, r, 6, -90.0)
                val lc = circlePoly(cx - dx, cy, r * 0.55f, 40)
                val rc = circlePoly(cx + dx, cy, r * 0.55f, 40)
                ShapeRenderSpec("Naphthalene (C₁₀H₈)", "Fused Double Aromatic Ring", listOf(leftRing, rightRing, lc, rc), Color.parseColor("#A78BFA"))
            }
            "water", "h2o" -> {
                val o = circlePoly(cx, cy - 55f, 82f, 36)
                val h1 = circlePoly(cx - 210f, cy + 125f, 52f, 28)
                val h2 = circlePoly(cx + 210f, cy + 125f, 52f, 28)
                val b1 = listOf((cx - 58f) to (cy + 3f), (cx - 172f) to (cy + 92f))
                val b2 = listOf((cx + 58f) to (cy + 3f), (cx + 172f) to (cy + 92f))
                ShapeRenderSpec("Water (H₂O)", "Bent • 104.5° Bond Angle", listOf(o, h1, h2, b1, b2), Color.parseColor("#38BDF8"))
            }
            "co2", "carbon dioxide" -> {
                val c = circlePoly(cx, cy, 72f, 32)
                val o1 = circlePoly(cx - 270f, cy, 76f, 32)
                val o2 = circlePoly(cx + 270f, cy, 76f, 32)
                val l1a = listOf((cx - 194f) to (cy - 18f), (cx - 72f) to (cy - 18f))
                val l1b = listOf((cx - 194f) to (cy + 18f), (cx - 72f) to (cy + 18f))
                val l2a = listOf((cx + 72f) to (cy - 18f), (cx + 194f) to (cy - 18f))
                val l2b = listOf((cx + 72f) to (cy + 18f), (cx + 194f) to (cy + 18f))
                ShapeRenderSpec("Carbon Dioxide (CO₂)", "Linear • 180° • O=C=O", listOf(c, o1, o2, l1a, l1b, l2a, l2b), Color.parseColor("#64FFDA"))
            }
            "methane", "ch4" -> {
                val c = circlePoly(cx, cy, 68f, 32)
                val hCoords = listOf(cx to (cy - 235f), (cx + 225f) to (cy + 95f), (cx - 225f) to (cy + 95f), cx to (cy + 250f))
                val paths = mutableListOf(c)
                hCoords.forEach { (hx, hy) ->
                    paths.add(circlePoly(hx, hy, 44f, 22))
                    paths.add(listOf(cx to cy, hx to hy))
                }
                ShapeRenderSpec("Methane (CH₄)", "Tetrahedral • 109.5°", paths, Color.parseColor("#FCD34D"))
            }
            "ethanol", "c2h5oh" -> {
                val p1 = 230f to 540f
                val p2 = 450f to 420f
                val p3 = 670f to 540f
                val oh = circlePoly(730f, 575f, 44f, 22)
                ShapeRenderSpec("Ethanol (C₂H₅OH)", "CH₃–CH₂–OH", listOf(listOf(p1, p2, p3), oh), Color.parseColor("#6EE7B7"))
            }
            else -> null
        }
    }

    private fun doubleBondSegment(a: Pair<Float, Float>, b: Pair<Float, Float>, cx: Float, cy: Float, scale: Float): List<Pair<Float, Float>> {
        val ax = cx + (a.first - cx) * scale
        val ay = cy + (a.second - cy) * scale
        val bx = cx + (b.first - cx) * scale
        val by = cy + (b.second - cy) * scale
        return listOf(ax to ay, bx to by)
    }

    private fun polySpec(name: String, sides: Int, sideVal: Float?, fmt: (Float) -> String, color: Int): ShapeRenderSpec {
        val label = if (sideVal != null) "side = ${fmt(sideVal)}" else "$sides equal sides"
        return ShapeRenderSpec(name, label, listOf(regularPoly(500f, 490f, 330f, sides, -90.0)), color)
    }

    private fun regularPoly(cx: Float, cy: Float, r: Float, sides: Int, startDeg: Double): List<Pair<Float, Float>> =
        (0..sides).map { i ->
            val ang = (startDeg + i * (360.0 / sides)) * PI / 180.0
            (cx + (r * cos(ang)).toFloat()) to (cy + (r * sin(ang)).toFloat())
        }

    private fun circlePoly(cx: Float, cy: Float, r: Float, segs: Int): List<Pair<Float, Float>> =
        (0..segs).map { i ->
            val ang = i * 2.0 * PI / segs
            (cx + (r * cos(ang)).toFloat()) to (cy + (r * sin(ang)).toFloat())
        }

    // ===== 2. DISAMBIGUATION & UNIVERSAL ENTITY LIBRARY =====

    data class SearchHint(
        val refinedQuery: String,
        val preferDiagram: Boolean = false,
        val preferLogo: Boolean = false,
        val categoryLabel: String = ""
    )

    private val MOLECULES = mapOf(
        "benzene" to "Benzene",
        "ethanol" to "Ethanol",
        "water" to "Water",
        "glucose" to "Glucose",
        "caffeine" to "Caffeine",
        "methane" to "Methane",
        "acetone" to "Acetone",
        "toluene" to "Toluene",
        "phenol" to "Phenol",
        "dopamine" to "Dopamine",
        "serotonin" to "Serotonin",
        "adrenaline" to "Adrenaline",
        "aspirin" to "Aspirin",
        "dna" to "DNA",
        "atp" to "Adenosine triphosphate",
        "cholesterol" to "Cholesterol",
        "sucrose" to "Sucrose",
        "ammonia" to "Ammonia",
        "carbon dioxide" to "Carbon dioxide"
    )

    private val CREATORS_AND_ALIASES = mapOf(
        "mkbhd" to "Marques Brownlee",
        "marques brownlee" to "Marques Brownlee",
        "mrwhosetheboss" to "Mrwhosetheboss",
        "arun maini" to "Mrwhosetheboss",
        "mrbeast" to "MrBeast",
        "pewdiepie" to "PewDiePie",
        "linus tech tips" to "Linus Tech Tips",
        "ltt" to "Linus Tech Tips",
        "dave2d" to "Dave2D",
        "joe biden" to "Joe Biden",
        "us president may 2024" to "Joe Biden",
        "president of the united states may 2024" to "Joe Biden",
        "donald trump" to "Donald Trump",
        "barack obama" to "Barack Obama",
        "albert einstein" to "Albert Einstein",
        "nikola tesla" to "Nikola Tesla",
        "isaac newton" to "Isaac Newton",
        "apj abdul kalam" to "A. P. J. Abdul Kalam",
        "sundar pichai" to "Sundar Pichai",
        "elon musk" to "Elon Musk"
    )

    private val VEHICLE_ALIASES = mapOf(
        "bugatti" to "Bugatti Chiron",
        "lamborghini" to "Lamborghini Aventador",
        "ferrari" to "Ferrari LaFerrari",
        "porsche 911" to "Porsche 911",
        "tesla" to "Tesla Model S",
        "gtr" to "Nissan GT-R",
        "supra" to "Toyota Supra",
        "hayabusa" to "Suzuki Hayabusa",
        "ninja h2" to "Kawasaki Ninja H2",
        "r1" to "Yamaha YZF-R1",
        "royal enfield" to "Royal Enfield Classic 350",
        "boeing 747" to "Boeing 747",
        "f22" to "Lockheed Martin F-22 Raptor",
        "sr71" to "Lockheed SR-71 Blackbird",
        "saturn v" to "Saturn V",
        "starship" to "SpaceX Starship"
    )

    private val DEVICE_ALIASES = mapOf(
        "s26 ultra" to "Samsung Galaxy S26 Ultra",
        "s25 ultra" to "Samsung Galaxy S25 Ultra",
        "s24 ultra" to "Samsung Galaxy S24 Ultra",
        "s23 ultra" to "Samsung Galaxy S23 Ultra",
        "s22 ultra" to "Samsung Galaxy S22 Ultra",
        "s21 ultra" to "Samsung Galaxy S21 Ultra",
        "z fold" to "Samsung Galaxy Z Fold",
        "z flip" to "Samsung Galaxy Z Flip",
        "iphone 16" to "iPhone 16 Pro",
        "iphone 15" to "iPhone 15 Pro",
        "pixel 9" to "Pixel 9 Pro",
        "galaxy tab" to "Samsung Galaxy Tab S9",
        "ipad pro" to "iPad Pro"
    )

    private val ANIMAL_PLANT_HINTS = mapOf(
        "tiger" to "Animal", "lion" to "Animal", "elephant" to "Animal", "cheetah" to "Animal",
        "wolf" to "Animal", "eagle" to "Animal", "dolphin" to "Animal", "orca" to "Animal",
        "shark" to "Animal", "penguin" to "Animal", "panda" to "Animal", "horse" to "Animal",
        "cat" to "Animal", "dog" to "Animal", "fox" to "Animal", "owl" to "Animal",
        "rose" to "Plant", "sunflower" to "Plant", "lotus" to "Plant", "oak" to "Plant",
        "sakura" to "Plant", "cherry blossom" to "Plant", "orchid" to "Plant", "bonsai" to "Plant",
        "venus flytrap" to "Plant", "cactus" to "Plant", "bamboo" to "Plant", "tulip" to "Plant"
    )

    fun refineSearch(rawQuery: String): SearchHint {
        val cleaned = rawQuery.trim()
            .replace(Regex("""(?i)\b(?:draw|show|paint|display|picture of|photo of|image of|pic of|from yt|from youtube|on youtube|me|a|an|the|on|screen|please)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val l = cleaned.lowercase(Locale.US)
        val wantsLogo = Regex("""\b(?:logo|wordmark|emblem|brand icon|symbol)\b""").containsMatchIn(l)
        val baseNoLogo = l.replace(Regex("""\b(?:logo|wordmark|emblem|brand icon|symbol)\b"""), "").replace(Regex("""\s+"""), " ").trim()

        // Logo queries ALWAYS prioritize logo/SVG wordmarks (never faces!).
        if (wantsLogo) {
            val resolvedBrand = CREATORS_AND_ALIASES[baseNoLogo] ?: VEHICLE_ALIASES[baseNoLogo] ?: cleaned.replace(Regex("""(?i)\blogo\b"""), "").trim()
            return SearchHint("$resolvedBrand logo", preferDiagram = true, preferLogo = true, categoryLabel = "Logo")
        }

        // Molecules & chemistry ALWAYS prioritize structural formula SVG thumbnails!
        MOLECULES[l]?.let { return SearchHint("$it chemical structure", preferDiagram = true, categoryLabel = "Molecule") }
        if (Regex("""\b(?:molecule|chemical|structure|formula|bond|benzene|alkane|acid)\b""").containsMatchIn(l)) {
            return SearchHint(cleaned, preferDiagram = true, categoryLabel = "Chemistry")
        }

        CREATORS_AND_ALIASES[l]?.let { return SearchHint(it, categoryLabel = "Person / Creator") }
        VEHICLE_ALIASES[l]?.let { return SearchHint(it, categoryLabel = "Vehicle") }
        DEVICE_ALIASES[l]?.let { return SearchHint(it, categoryLabel = "Device") }
        ANIMAL_PLANT_HINTS[l]?.let { cat -> return SearchHint(cleaned, categoryLabel = cat) }

        return SearchHint(cleaned)
    }

    /** Expands generation/series requests like "all Samsung S series phones" into ordered articles. */
    fun expandSeriesRequest(rawQuery: String): Pair<String, List<String>>? {
        val l = rawQuery.lowercase(Locale.US)
        val isAll = Regex("""\b(?:all|every|generation|lineup|evolution|history|series)\b""").containsMatchIn(l)
        if (!isAll) return null
        return when {
            l.contains("samsung") && (l.contains("s series") || l.contains("galaxy s")) -> {
                "Samsung Galaxy S Series" to listOf(
                    "Samsung Galaxy S",
                    "Samsung Galaxy S II",
                    "Samsung Galaxy S III",
                    "Samsung Galaxy S4",
                    "Samsung Galaxy S5",
                    "Samsung Galaxy S6",
                    "Samsung Galaxy S7",
                    "Samsung Galaxy S8",
                    "Samsung Galaxy S9",
                    "Samsung Galaxy S10",
                    "Samsung Galaxy S20",
                    "Samsung Galaxy S21",
                    "Samsung Galaxy S22",
                    "Samsung Galaxy S23",
                    "Samsung Galaxy S24",
                    "Samsung Galaxy S25",
                    "Samsung Galaxy S26"
                )
            }
            l.contains("iphone") -> {
                "iPhone Series" to listOf(
                    "IPhone (1st generation)", "IPhone 3G", "IPhone 4", "IPhone 5", "IPhone 6",
                    "IPhone X", "IPhone 11", "IPhone 12", "IPhone 13", "IPhone 14", "IPhone 15", "IPhone 16"
                )
            }
            l.contains("pixel") && (l.contains("phone") || l.contains("google") || l.contains("series")) -> {
                "Google Pixel Series" to listOf(
                    "Pixel (1st generation)", "Pixel 2", "Pixel 3", "Pixel 4", "Pixel 5",
                    "Pixel 6", "Pixel 7", "Pixel 8", "Pixel 9"
                )
            }
            l.contains("galaxy z fold") || (l.contains("fold") && l.contains("series")) -> {
                "Samsung Galaxy Z Fold Series" to listOf(
                    "Samsung Galaxy Fold", "Samsung Galaxy Z Fold 2", "Samsung Galaxy Z Fold 3",
                    "Samsung Galaxy Z Fold 4", "Samsung Galaxy Z Fold 5", "Samsung Galaxy Z Fold 6"
                )
            }
            else -> null
        }
    }

    // ===== 3. SAMSUNG ONE UI SETTINGS EXACT PATH MAP =====

    data class SamsungSettingRoute(val title: String, val path: String, val keywords: List<String>)

    val SAMSUNG_SETTINGS_MAP = listOf(
        SamsungSettingRoute("Double tap to turn on screen", "Settings → Advanced features → Motions and gestures → Double tap to turn on screen", listOf("double tap", "wake screen", "turn on screen", "tap to wake", "knock on")),
        SamsungSettingRoute("Double tap to turn off screen", "Settings → Advanced features → Motions and gestures → Double tap to turn off screen", listOf("double tap off", "lock screen tap", "turn off screen")),
        SamsungSettingRoute("Lift to wake", "Settings → Advanced features → Motions and gestures → Lift to wake", listOf("lift to wake", "raise to wake")),
        SamsungSettingRoute("Palm swipe to capture", "Settings → Advanced features → Motions and gestures → Palm swipe to capture", listOf("palm swipe", "screenshot gesture")),
        SamsungSettingRoute("One-handed mode", "Settings → Advanced features → One-handed mode", listOf("one handed", "one-handed")),
        SamsungSettingRoute("Side button", "Settings → Advanced features → Side button", listOf("side button", "power button", "double press")),
        SamsungSettingRoute("Modes and Routines", "Settings → Modes and Routines", listOf("modes", "routines", "bixby routines")),
        SamsungSettingRoute("Motion smoothness (120Hz)", "Settings → Display → Motion smoothness", listOf("refresh rate", "120hz", "60hz", "motion smoothness")),
        SamsungSettingRoute("Eye comfort shield", "Settings → Display → Eye comfort shield", listOf("blue light", "night shift", "eye comfort")),
        SamsungSettingRoute("Edge panels", "Settings → Display → Edge panels", listOf("edge panel")),
        SamsungSettingRoute("Always On Display", "Settings → Lock screen and AOD → Always On Display", listOf("aod", "always on display")),
        SamsungSettingRoute("Now Bar", "Settings → Lock screen and AOD → Now bar", listOf("now bar", "live notifications")),
        SamsungSettingRoute("Battery protection", "Settings → Battery → Battery protection", listOf("battery protection", "charge limit", "80%")),
        SamsungSettingRoute("Fast charging", "Settings → Battery → Charging settings → Fast charging", listOf("fast charging", "super fast charging")),
        SamsungSettingRoute("RAM Plus", "Settings → Device care → Memory → RAM Plus", listOf("ram plus", "virtual ram")),
        SamsungSettingRoute("Secure Folder", "Settings → Security and privacy → More security settings → Secure Folder", listOf("secure folder")),
        SamsungSettingRoute("Auto Blocker", "Settings → Security and privacy → Auto Blocker", listOf("auto blocker", "sideload")),
        SamsungSettingRoute("Link to Windows", "Settings → Connected devices → Link to Windows", listOf("link to windows", "phone link")),
        SamsungSettingRoute("Samsung DeX", "Settings → Connected devices → Samsung DeX", listOf("dex")),
        SamsungSettingRoute("Quick Share", "Settings → Connected devices → Quick Share", listOf("quick share")),
        SamsungSettingRoute("Mobile Hotspot", "Settings → Connections → Mobile Hotspot and Tethering", listOf("hotspot", "tethering")),
        SamsungSettingRoute("Wireless debugging", "Settings → Developer options → Wireless debugging", listOf("wireless debug", "adb wifi"))
    )

    fun lookupSamsungSetting(command: String): SamsungSettingRoute? {
        val l = command.lowercase(Locale.US)
        return SAMSUNG_SETTINGS_MAP.firstOrNull { route -> route.keywords.any { l.contains(it) } }
    }

    // ===== 4. NATURAL-LANGUAGE SCHEDULED COMMAND PARSER =====

    data class ParsedSchedule(
        val cleanCommand: String,
        val hour24: Int,
        val minute: Int,
        val repeatDaily: Boolean,
        val displayTime: String
    )

    /**
     * Parses commands like:
     * - "send hi to Alex on WhatsApp at 11:15 pm" -> one-shot at 23:15, cleanCommand="send hi to Alex on WhatsApp"
     * - "open YouTube at 6:30 am every day" -> daily at 06:30
     * - "turn on Wi-Fi in 10 minutes" -> one-shot 10m from now
     * Safely ignores alarms, timers, and reminders (those belong to Clock / Samsung Reminder!).
     */
    fun parseScheduledCommand(raw: String): ParsedSchedule? {
        val trimmed = raw.trim()
        val l = trimmed.lowercase(Locale.US)
        if (Regex("""\b(?:alarm|alarms|timer|stopwatch|remind|reminder|reminders)\b""").containsMatchIn(l)) {
            return null
        }
        val daily = Regex("""\b(?:every\s+day|daily|everyday)\b""").containsMatchIn(l)

        // Pattern A: "in X minutes/hours"
        val inMatch = Regex("""(?i)\bin\s+(\d{1,3})\s*(min|mins|minute|minutes|hr|hrs|hour|hours)\b""").find(trimmed)
        if (inMatch != null) {
            val amount = inMatch.groupValues[1].toIntOrNull() ?: return null
            val isHours = inMatch.groupValues[2].lowercase(Locale.US).startsWith("h")
            val cal = Calendar.getInstance().apply {
                add(if (isHours) Calendar.HOUR_OF_DAY else Calendar.MINUTE, amount)
            }
            val clean = trimmed.removeRange(inMatch.range)
                .replace(Regex("""(?i)\b(?:once|only once|one time|daily|every\s+day|everyday)\b"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', ',', '.')
            if (clean.length < 3) return null
            val h = cal.get(Calendar.HOUR_OF_DAY)
            val m = cal.get(Calendar.MINUTE)
            return ParsedSchedule(clean, h, m, daily, format12h(h, m))
        }

        // Pattern B: "at 11:15 pm" / "at 23:15" / "at 9 am"
        val atMatch = Regex("""(?i)\bat\s+(\d{1,2})(?::(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?\b""").find(trimmed)
            ?: return null
        var hour = atMatch.groupValues[1].toIntOrNull() ?: return null
        val minute = atMatch.groupValues[2].toIntOrNull() ?: 0
        val mer = atMatch.groupValues[3].lowercase(Locale.US).replace(".", "")
        if (minute !in 0..59) return null
        when (mer) {
            "am" -> {
                if (hour !in 1..12) return null
                if (hour == 12) hour = 0
            }
            "pm" -> {
                if (hour !in 1..12) return null
                if (hour < 12) hour += 12
            }
            "" -> {
                if (hour !in 0..23) return null
            }
            else -> return null
        }
        val clean = trimmed.removeRange(atMatch.range)
            .replace(Regex("""(?i)\b(?:tomorrow|tonight|today|once|only once|one time|daily|every\s+day|everyday)\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ',', '.')
        if (clean.length < 3) return null
        return ParsedSchedule(clean, hour, minute, daily, format12h(hour, minute))
    }

    private fun format12h(hour24: Int, minute: Int): String {
        val ampm = if (hour24 >= 12) "PM" else "AM"
        val h12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return String.format(Locale.US, "%d:%02d %s", h12, minute, ampm)
    }
}
