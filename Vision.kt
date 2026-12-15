package com.bolinha.bot

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class Board(
    val state: Array<IntArray>,   // por tubo, de baixo para cima; -1 = bolinha escondida (?)
    val caps: IntArray,
    val xs: FloatArray,
    val ys: FloatArray
)

object Vision {
    private const val BG_R = 26
    private const val BG_G = 19
    private const val BG_B = 60

    private fun rc(p: Int) = (p shr 16) and 255
    private fun gc(p: Int) = (p shr 8) and 255
    private fun bc(p: Int) = p and 255

    // componentes conexos; retorna [minx, miny, maxx, maxy, contagem]
    private fun components(mask: BooleanArray, w: Int, h: Int): List<IntArray> {
        val seen = BooleanArray(w * h)
        val queue = IntArray(w * h)
        val out = ArrayList<IntArray>()
        for (i in 0 until w * h) {
            if (!mask[i] || seen[i]) continue
            var head = 0
            var tail = 0
            queue[tail++] = i
            seen[i] = true
            var minx = w; var maxx = 0; var miny = h; var maxy = 0; var cnt = 0
            while (head < tail) {
                val c = queue[head++]
                val x = c % w
                val y = c / w
                cnt++
                if (x < minx) minx = x
                if (x > maxx) maxx = x
                if (y < miny) miny = y
                if (y > maxy) maxy = y
                if (x > 0 && mask[c - 1] && !seen[c - 1]) { seen[c - 1] = true; queue[tail++] = c - 1 }
                if (x < w - 1 && mask[c + 1] && !seen[c + 1]) { seen[c + 1] = true; queue[tail++] = c + 1 }
                if (y > 0 && mask[c - w] && !seen[c - w]) { seen[c - w] = true; queue[tail++] = c - w }
                if (y < h - 1 && mask[c + w] && !seen[c + w]) { seen[c + w] = true; queue[tail++] = c + w }
            }
            out.add(intArrayOf(minx, miny, maxx, maxy, cnt))
        }
        return out
    }

    /** Botão grande verde (Próximo / Jogar / Nível N) ou, com gold=true, o dourado (Pular). Retorna [x, y] ou null. */
    fun findButton(px: IntArray, W: Int, H: Int, gold: Boolean = false): FloatArray? {
        val s = max(1, (W / 360f).roundToInt())
        val w = W / s
        val h = H / s
        val mask = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[(y * s) * W + x * s]
            val r = rc(p); val g = gc(p); val b = bc(p)
            mask[y * w + x] = if (gold) {
                r >= 215 && g in 135..220 && b <= 110 && r - b >= 120
            } else {
                g >= 165 && g - r >= 55 && g - b >= 55
            }
        }
        var best: FloatArray? = null
        var bestArea = 0
        for (c in components(mask, w, h)) {
            val bw = (c[2] - c[0] + 1) * s
            val bh = (c[3] - c[1] + 1) * s
            if (bw >= 0.35 * W && bh >= 0.045 * H && bh <= 0.15 * H && bw * bh > bestArea) {
                bestArea = bw * bh
                best = floatArrayOf((c[0] + c[2]) / 2f * s, (c[1] + c[3]) / 2f * s)
            }
        }
        return best
    }

    private fun findTubes(px: IntArray, W: Int, H: Int): List<IntArray> {
        val s = max(1, (W / 360f).roundToInt())
        val w = W / s
        val h = H / s
        val mask = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[(y * s) * W + x * s]
            val r = rc(p); val g = gc(p); val b = bc(p)
            mask[y * w + x] = r in 125..170 && abs(r - g) <= 12 && abs(g - b) <= 18 && abs(r - b) <= 20
        }
        val out = ArrayList<IntArray>()
        for (c in components(mask, w, h)) {
            val bw = (c[2] - c[0] + 1) * s
            val bh = (c[3] - c[1] + 1) * s
            if (bh >= 0.15 * H && bw >= 0.08 * W && bw <= 0.2 * W && bh >= 2.2 * bw && c[4] > 20) {
                out.add(intArrayOf(c[0] * s, c[1] * s, bw, bh))
            }
        }
        return out
    }

    private fun clusterRows(tubes: List<IntArray>): List<IntArray> {
        val sorted = tubes.sortedBy { it[1] }
        val rows = ArrayList<ArrayList<IntArray>>()
        for (t in sorted) {
            val bottom = t[1] + t[3]
            var placed = false
            for (row in rows) {
                val rb = row[0][1] + row[0][3]
                if (abs(rb - bottom) < t[3] * 0.25) { row.add(t); placed = true; break }
            }
            if (!placed) rows.add(arrayListOf(t))
        }
        rows.sortBy { it[0][1] }
        val out = ArrayList<IntArray>()
        for (row in rows) out.addAll(row.sortedBy { it[0] })
        return out
    }

    private fun patch(px: IntArray, W: Int, H: Int, cx: Double, cy: Double, rad: Double): IntArray {
        val x0 = max(0, (cx - rad).toInt()); val x1 = min(W - 1, (cx + rad).toInt())
        val y0 = max(0, (cy - rad).toInt()); val y1 = min(H - 1, (cy + rad).toInt())
        val n = (x1 - x0 + 1) * (y1 - y0 + 1)
        val rs = IntArray(n); val gs = IntArray(n); val bs = IntArray(n)
        var k = 0
        for (y in y0..y1) for (x in x0..x1) {
            val p = px[y * W + x]
            rs[k] = rc(p); gs[k] = gc(p); bs[k] = bc(p); k++
        }
        rs.sort(); gs.sort(); bs.sort()
        return intArrayOf(rs[n / 2], gs[n / 2], bs[n / 2])
    }

    private fun bgDiff(r: Int, g: Int, b: Int) = abs(r - BG_R) + abs(g - BG_G) + abs(b - BG_B)

    // 'B' = bolinha colorida, 'Q' = bolinha escondida (?), 'E' = vazio
    private fun classify(px: IntArray, W: Int, H: Int, cx: Double, cy: Double, w: Double, color: IntArray): Char {
        val c = patch(px, W, H, cx + 0.06 * w, cy + 0.06 * w, 0.10 * w)
        color[0] = c[0]; color[1] = c[1]; color[2] = c[2]
        if (bgDiff(c[0], c[1], c[2]) >= 40) return 'B'
        var cnt = 0
        for (k in 0 until 8) {
            val a = k * Math.PI / 4
            val x = (cx + 0.33 * w * cos(a)).toInt().coerceIn(0, W - 1)
            val y = (cy + 0.33 * w * sin(a)).toInt().coerceIn(0, H - 1)
            val p = px[y * W + x]
            if (bgDiff(rc(p), gc(p), bc(p)) > 45) cnt++
        }
        return if (cnt >= 6) 'Q' else 'E'
    }

    fun readBoard(px: IntArray, W: Int, H: Int): Board? {
        val tubes = clusterRows(findTubes(px, W, H))
        if (tubes.size < 3) return null
        val reps = ArrayList<DoubleArray>()
        val counts = ArrayList<Int>()
        fun cid(c: IntArray): Int {
            for (i in reps.indices) {
                val d = abs(reps[i][0] - c[0]) + abs(reps[i][1] - c[1]) + abs(reps[i][2] - c[2])
                if (d < 50) {
                    val n = counts[i]
                    for (k in 0 until 3) reps[i][k] = (reps[i][k] * n + c[k]) / (n + 1)
                    counts[i] = n + 1
                    return i
                }
            }
            reps.add(doubleArrayOf(c[0].toDouble(), c[1].toDouble(), c[2].toDouble()))
            counts.add(1)
            return reps.size - 1
        }
        val state = ArrayList<IntArray>()
        val caps = IntArray(tubes.size)
        val xs = FloatArray(tubes.size)
        val ys = FloatArray(tubes.size)
        var total = 0
        for ((i, t) in tubes.withIndex()) {
            val w = t[2].toDouble()
            val pitch = 0.85 * w
            val cap = ((t[3] - 0.43 * w) / pitch).roundToInt()
            val cx = t[0] + w / 2.0
            val col = ArrayList<Int>()
            val color = IntArray(3)
            for (k in 0 until cap) {
                val cy = t[1] + t[3] - 0.5 * w - k * pitch
                val kind = classify(px, W, H, cx, cy, w, color)
                if (kind == 'E') break
                col.add(if (kind == 'Q') -1 else cid(color))
            }
            total += col.size
            state.add(col.toIntArray())
            caps[i] = cap
            xs[i] = cx.toFloat()
            ys[i] = (t[1] + t[3] / 2.0).toFloat()
        }
        if (total == 0) return null
        return Board(state.toTypedArray(), caps, xs, ys)
    }
}
