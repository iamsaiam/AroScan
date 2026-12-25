package com.aroet.aroscan.core.scanning

import kotlin.math.*

/** Finds four supported page edges independently, so clutter cannot join the page contour. */
object PageBoundaryDetector {
    private data class Line(val a: Double, val b: Double, val r: Double, val votes: Double)
    private data class Point(val x: Double, val y: Double)

    fun detect(
        bytes: ByteArray,
        width: Int,
        height: Int,
        stride: Int = width,
        refineEdges: Boolean = false
    ): List<Pair<Float, Float>>? {
        if (width < 32 || height < 32 || stride < width || bytes.size.toLong() < (height - 1L) * stride + width) return null
        val scale = max(1.0, max(width, height) / 320.0)
        val w = (width / scale).toInt()
        val h = (height / scale).toInt()
        val gray = DoubleArray(w * h) { i ->
            bytes[((i / w + .5) * scale).toInt().coerceAtMost(height - 1) * stride +
                ((i % w + .5) * scale).toInt().coerceAtMost(width - 1)].toInt().and(255).toDouble()
        }
        val sorted = gray.sorted()
        val darkLevel = sorted[(sorted.size * .02).toInt()]
        val lightLevel = sorted[(sorted.size * .98).toInt()]
        val dynamicRange = lightLevel - darkLevel
        if (dynamicRange < 10) return null
        val paperThreshold = darkLevel + dynamicRange * .55
        // Blur small print and fabric texture before voting for long straight edges.
        val smooth = DoubleArray(gray.size)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0.0
            var n = 0
            for (dy in -2..2) for (dx in -2..2) {
                val xx = (x + dx).coerceIn(0, w - 1)
                val yy = (y + dy).coerceIn(0, h - 1)
                sum += gray[yy * w + xx]; n++
            }
            smooth[y * w + x] = sum / n
        }
        val radius = ceil(hypot(w.toDouble(), h.toDouble())).toInt()
        val bins = 2 * radius + 1
        fun lines(vertical: Boolean): List<Line> {
            // Camera tilt can make a page edge far from the nominal horizontal
            // or vertical axis. Search a wider range so perspective corners are
            // still formed from the actual page edges instead of nearby text.
            val angles = (-45..45 step 2).map { (it + if (vertical) 0 else 90) * PI / 180 }
            val cosines = angles.map(::cos)
            val sines = angles.map(::sin)
            val votes = Array(angles.size) { DoubleArray(bins) }
            for (y in 3 until h - 3) for (x in 3 until w - 3) {
                val gx = smooth[y * w + x + 2] - smooth[y * w + x - 2]
                val gy = smooth[(y + 2) * w + x] - smooth[(y - 2) * w + x]
                val magnitude = hypot(gx, gy)
                if (magnitude < 5) continue
                for (angle in angles.indices) {
                    val alignment = abs((gx * cosines[angle] + gy * sines[angle]) / magnitude)
                    if (alignment < .94) continue
                    val r = (x * cosines[angle] + y * sines[angle]).roundToInt() + radius
                    if (r in 0 until bins) votes[angle][r] += min(magnitude, 55.0)
                }
            }
            val peaks = mutableListOf<Line>()
            for (a in angles.indices) for (r in 2 until bins - 2) {
                val v = votes[a][r]
                if (v < min(w, h) * 2 || v < votes[a][r - 1] || v < votes[a][r + 1]) continue
                peaks += Line(cosines[a], sines[a], (r - radius).toDouble(), v)
            }
            val selected = mutableListOf<Line>()
            for (line in peaks.sortedByDescending { it.votes }) {
                val center = if (vertical) (line.r - line.b * h / 2) / line.a else (line.r - line.a * w / 2) / line.b
                if (selected.any {
                    val other = if (vertical) (it.r - it.b * h / 2) / it.a else (it.r - it.a * w / 2) / it.b
                    abs(center - other) < 7 && abs(line.a * it.b - it.a * line.b) < .12
                }) continue
                selected += line
                if (selected.size == 24) break
            }
            return selected.sortedBy { if (vertical) (it.r - it.b * h / 2) / it.a else (it.r - it.a * w / 2) / it.b }
        }
        fun intersect(one: Line, two: Line): Point? {
            val d = one.a * two.b - two.a * one.b
            if (abs(d) < .2) return null
            return Point((one.r * two.b - two.r * one.b) / d, (one.a * two.r - two.a * one.r) / d)
        }
        fun sample(p: Point): Double = smooth[p.y.roundToInt().coerceIn(0, h - 1) * w + p.x.roundToInt().coerceIn(0, w - 1)]
        val vertical = lines(true)
        val horizontal = lines(false)
        fun middlePosition(line: Line, vertical: Boolean): Double =
            if (vertical) (line.r - line.b * h / 2) / line.a else (line.r - line.a * w / 2) / line.b
        var bestScore = 0.0
        var best: List<Point>? = null
        for (l in vertical.indices) for (r in l + 1 until vertical.size) {
            // Signed Hough distances cannot be compared across different normals.
            // Compare where each edge crosses the image's middle instead.
            if (middlePosition(vertical[r], true) - middlePosition(vertical[l], true) < w * .18) continue
            for (t in horizontal.indices) for (b in t + 1 until horizontal.size) {
                if (middlePosition(horizontal[b], false) - middlePosition(horizontal[t], false) < h * .18) continue
                val points = listOfNotNull(intersect(vertical[l], horizontal[t]), intersect(vertical[r], horizontal[t]),
                    intersect(vertical[r], horizontal[b]), intersect(vertical[l], horizontal[b]))
                if (points.size != 4 || points.any { it.x < 1 || it.x > w - 2 || it.y < 1 || it.y > h - 2 }) continue
                var area = 0.0
                var valid = true
                for (i in 0..3) {
                    val p = points[i]; val q = points[(i + 1) % 4]; val z = points[(i + 2) % 4]
                    area += p.x * q.y - q.x * p.y
                    if ((q.x - p.x) * (z.y - q.y) - (q.y - p.y) * (z.x - q.x) < 20) valid = false
                }
                area /= 2 * w * h
                if (!valid || area !in .10.. .98) continue
                val center = Point(points.sumOf { it.x } / 4, points.sumOf { it.y } / 4)
                var total = 0.0; var bright = 0; var count = 0
                for (yy in 1..9) for (xx in 1..7) {
                    val u = xx / 8.0; val v = yy / 10.0
                    val p = Point((1-v)*((1-u)*points[0].x+u*points[1].x)+v*((1-u)*points[3].x+u*points[2].x),
                        (1-v)*((1-u)*points[0].y+u*points[1].y)+v*((1-u)*points[3].y+u*points[2].y))
                    val value = sample(p)
                    total += value; if (value > paperThreshold) bright++; count++
                }
                val brightness = ((total / count - darkLevel) / dynamicRange).coerceIn(0.0, 1.0)
                if (brightness < .35 || bright.toDouble() / count < .45) continue
                var contrast = 0.0
                var support = 0.0
                var weakestSupport = 1.0
                for (i in 0..3) {
                    val p = points[i]; val q = points[(i + 1) % 4]
                    val length = hypot(q.x - p.x, q.y - p.y)
                    val nx = -(q.y - p.y) / length; val ny = (q.x - p.x) / length
                    var supported = 0; var difference = 0.0
                    for (n in 1..24) {
                        val u = n / 25.0
                        val x = p.x + u * (q.x - p.x); val y = p.y + u * (q.y - p.y)
                        val inside = sample(Point(x + nx * 4, y + ny * 4))
                        val outside = sample(Point(x - nx * 4, y - ny * 4))
                        val delta = inside - outside
                        difference += delta.coerceIn(-35.0, 100.0)
                        if (abs(delta) > max(6.0, dynamicRange * .06)) supported++
                    }
                    contrast += (difference / 24).coerceAtLeast(0.0)
                    support += supported / 24.0
                    weakestSupport = min(weakestSupport, supported / 24.0)
                }
                contrast /= max(160.0, dynamicRange * 4); support /= 4
                if (support < .25) continue
                // All four sides must agree with real pixel transitions. Prefer a
                // clean page interior over a larger polygon containing the desk.
                val purity = bright.toDouble() / count
                val centered = 1 - hypot(center.x / w - .5, center.y / h - .5)
                val horizontalSpan = (hypot(points[1].x - points[0].x, points[1].y - points[0].y) +
                    hypot(points[2].x - points[3].x, points[2].y - points[3].y)) / 2
                val verticalSpan = (hypot(points[3].x - points[0].x, points[3].y - points[0].y) +
                    hypot(points[2].x - points[1].x, points[2].y - points[1].y)) / 2
                val pageAspect = horizontalSpan / verticalSpan.coerceAtLeast(1.0)
                // An open book's two-page spread is a wide, bright rectangle too.
                // Prefer a single portrait page around the spine; keep landscape
                // sheets possible, but score a spread lower than a page-sized quad.
                val singlePagePrior = exp(-1.6 * max(0.0, pageAspect - 1.08))
                // Converging opposite sides are normal in a perspective photo.
                val score = area.pow(.45) * singlePagePrior * brightness.pow(2.5) * purity.pow(3) *
                    (.25 + contrast) * (.3 + support) * (.35 + .65 * weakestSupport) * (.75 + .25 * centered)
                if (score > bestScore) { bestScore = score; best = points }
            }
        }
        val corners = best?.takeIf { bestScore > .025 }?.map { (it.x / w).toFloat() to (it.y / h).toFloat() }
            ?: return null
        return if (refineEdges) refine(bytes, width, height, stride, corners) else corners
    }

    private data class WeightedPoint(val x: Double, val y: Double, val weight: Double)

    /** Refine the coarse proposal on the captured photo, rather than returning 320px corners. */
    private fun refine(
        bytes: ByteArray, width: Int, height: Int, stride: Int, corners: List<Pair<Float, Float>>
    ): List<Pair<Float, Float>> {
        val gray = DoubleArray(width * height) { i -> bytes[i / width * stride + i % width].toInt().and(255).toDouble() }
        val smooth = DoubleArray(gray.size)
        for (y in 0 until height) for (x in 0 until width) {
            var total = 0.0
            for (dy in -1..1) for (dx in -1..1) {
                total += gray[(y + dy).coerceIn(0, height - 1) * width + (x + dx).coerceIn(0, width - 1)]
            }
            smooth[y * width + x] = total / 9
        }
        fun sample(x: Double, y: Double): Double {
            val xx = x.coerceIn(0.0, width - 1.0); val yy = y.coerceIn(0.0, height - 1.0)
            val ix = xx.toInt(); val iy = yy.toInt()
            val fx = xx - ix; val fy = yy - iy
            val right = min(ix + 1, width - 1); val bottom = min(iy + 1, height - 1)
            return (1 - fy) * ((1 - fx) * smooth[iy * width + ix] + fx * smooth[iy * width + right]) +
                fy * ((1 - fx) * smooth[bottom * width + ix] + fx * smooth[bottom * width + right])
        }
        val original = corners.map { Point(it.first * width.toDouble(), it.second * height.toDouble()) }
        val searchRadius = max(3, (max(width, height) / 320.0 * 3).roundToInt())
        val probe = max(1.5, max(width, height) / 320.0)
        val fitted = original.indices.map { index ->
            val first = original[index]; val second = original[(index + 1) % 4]
            val length = hypot(second.x - first.x, second.y - first.y)
            val nx = -(second.y - first.y) / length; val ny = (second.x - first.x) / length
            val fallback = Line(nx, ny, nx * first.x + ny * first.y, 0.0)
            val points = mutableListOf<WeightedPoint>()
            for (n in 0 until 64) {
                val u = .05 + .90 * n / 63
                val x = first.x + u * (second.x - first.x); val y = first.y + u * (second.y - first.y)
                var best = 0.0; var offset = 0
                for (d in -searchRadius..searchRadius) {
                    val inside = sample(x + nx * (d + probe), y + ny * (d + probe))
                    val outside = sample(x + nx * (d - probe), y + ny * (d - probe))
                    val delta = inside - outside
                    val strength = (max(0.0, delta) + .15 * abs(min(0.0, delta))) / (1 + .025 * d * d)
                    if (strength > best) { best = strength; offset = d }
                }
                if (best > 4) points += WeightedPoint(x + nx * offset, y + ny * offset, min(best, 80.0))
            }
            if (points.size < 16) fallback else fitLine(points, fallback)
        }
        fun intersection(one: Line, two: Line): Point? {
            val determinant = one.a * two.b - two.a * one.b
            if (abs(determinant) < .15) return null
            return Point((one.r * two.b - two.r * one.b) / determinant, (one.a * two.r - two.a * one.r) / determinant)
        }
        val refined = (0..3).map { intersection(fitted[(it + 3) % 4], fitted[it]) ?: return corners }
        for (i in 0..3) {
            val p = refined[i]; val q = refined[(i + 1) % 4]; val r = refined[(i + 2) % 4]
            if (p.x !in 0.0..width.toDouble() || p.y !in 0.0..height.toDouble() ||
                hypot(p.x - original[i].x, p.y - original[i].y) > max(width, height) * .05 ||
                (q.x - p.x) * (r.y - q.y) - (q.y - p.y) * (r.x - q.x) <= 0) return corners
        }
        return refined.map { (it.x / width).toFloat() to (it.y / height).toFloat() }
    }

    private fun fitLine(points: List<WeightedPoint>, initial: Line): Line {
        var line = initial
        repeat(3) { iteration ->
            val weights = points.map {
                val distance = abs(line.a * it.x + line.b * it.y - line.r)
                it.weight * if (iteration == 0) 1.0 else min(1.0, 1.5 / max(distance, .01))
            }
            val sum = weights.sum()
            val x = points.indices.sumOf { points[it].x * weights[it] } / sum
            val y = points.indices.sumOf { points[it].y * weights[it] } / sum
            var xx = 0.0; var xy = 0.0; var yy = 0.0
            points.indices.forEach { i ->
                val dx = points[i].x - x; val dy = points[i].y - y
                xx += weights[i] * dx * dx; xy += weights[i] * dx * dy; yy += weights[i] * dy * dy
            }
            val direction = .5 * atan2(2 * xy, xx - yy)
            var a = -sin(direction); var b = cos(direction)
            if (a * initial.a + b * initial.b < 0) { a = -a; b = -b }
            if (a * initial.a + b * initial.b < .97) return initial
            line = Line(a, b, a * x + b * y, sum)
        }
        return line
    }
}
