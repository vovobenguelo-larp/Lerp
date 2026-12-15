package com.bolinha.bot

import java.util.PriorityQueue
import kotlin.math.min

object Solver {
    private class Node(
        val s: Array<IntArray>, val g: Double, val h: Int, val f: Double,
        val parent: Node?, val a: Int, val b: Int
    )

    fun apply(s: Array<IntArray>, caps: IntArray, a: Int, b: Int, multi: Boolean): Array<IntArray> {
        val src = s[a]
        val c = src[src.size - 1]
        var n = 1
        if (multi) {
            var run = 0
            for (i in src.indices.reversed()) { if (src[i] == c) run++ else break }
            n = min(run, caps[b] - s[b].size)
        }
        val out = s.copyOf()
        out[a] = src.copyOf(src.size - n)
        val old = s[b]
        val dst = old.copyOf(old.size + n)
        for (i in 0 until n) dst[old.size + i] = c
        out[b] = dst
        return out
    }

    private fun uniform(t: IntArray): Boolean {
        for (x in t) if (x != t[0]) return false
        return true
    }

    private fun legal(s: Array<IntArray>, caps: IntArray, a: Int, b: Int): Boolean {
        if (a == b || s[a].isEmpty()) return false
        if (s[b].size >= caps[b]) return false
        val c = s[a][s[a].size - 1]
        if (c < 0) return false
        if (s[b].isNotEmpty()) {
            if (s[b][s[b].size - 1] != c) return false
        } else {
            if (uniform(s[a])) return false
        }
        return true
    }

    private fun heurKnown(s: Array<IntArray>): Int {
        var h = 0
        for (t in s) {
            if (t.isEmpty()) continue
            var p = 1
            while (p < t.size && t[p] == t[0]) p++
            h += t.size - p
        }
        return h
    }

    private fun exposed(s: Array<IntArray>): Int {
        var n = 0
        for (t in s) if (t.isNotEmpty() && t[t.size - 1] >= 100) n++
        return n
    }

    private fun heurReveal(s: Array<IntArray>): Int {
        var best = 99
        for (t in s) {
            var idx = -1
            for (i in t.indices.reversed()) if (t[i] >= 100) { idx = i; break }
            if (idx >= 0) best = min(best, t.size - 1 - idx)
        }
        return best
    }

    private fun isGoalKnown(s: Array<IntArray>): Boolean {
        val seen = HashSet<Int>()
        for (t in s) {
            if (t.isEmpty()) continue
            if (!uniform(t)) return false
            if (!seen.add(t[0])) return false
        }
        return true
    }

    private fun key(s: Array<IntArray>): String =
        s.map { it.joinToString(",") }.sorted().joinToString("|")

    private fun path(n: Node): List<IntArray> {
        val mv = ArrayList<IntArray>()
        var c: Node? = n
        while (c != null && c.parent != null) { mv.add(intArrayOf(c.a, c.b)); c = c.parent }
        mv.reverse()
        return mv
    }

    /** Retorna lista de jogadas [de, para]. Com bolinhas escondidas, planeja só até revelar a próxima. */
    fun plan(state: Array<IntArray>, caps: IntArray, multi: Boolean, timeLimitMs: Long = 2500): List<IntArray> {
        var k = 100
        val st = Array(state.size) { i ->
            IntArray(state[i].size) { j -> if (state[i][j] < 0) k++ else state[i][j] }
        }
        val hasUnk = k > 100
        val n = st.size
        val wt = if (hasUnk) 1.0 else 2.0
        fun hf(s: Array<IntArray>) = if (hasUnk) heurReveal(s) else heurKnown(s)
        fun goal(s: Array<IntArray>) = if (hasUnk) exposed(s) > 0 else isGoalKnown(s)

        val t0 = System.currentTimeMillis()
        val h0 = hf(st)
        val start = Node(st, 0.0, h0, wt * h0, null, -1, -1)
        val heap = PriorityQueue<Node>(compareBy<Node>({ it.f }, { it.h }))
        heap.add(start)
        val bestG = HashMap<String, Double>()
        bestG[key(st)] = 0.0
        val cands = ArrayList<Node>()
        var nodes = 0
        var bestSeen = start
        while (heap.isNotEmpty()) {
            val cur = heap.poll()!!
            nodes++
            if (cur !== start && goal(cur.s)) {
                if (!hasUnk) return path(cur)
                cands.add(cur)
                if (cands.size >= 60) break
                continue
            }
            if (nodes > 300000 || System.currentTimeMillis() - t0 > timeLimitMs) break
            for (a in 0 until n) {
                if (cur.s[a].isEmpty()) continue
                for (b in 0 until n) {
                    if (!legal(cur.s, caps, a, b)) continue
                    val ns = apply(cur.s, caps, a, b, multi)
                    val ng = cur.g + 1.0 + (if (cur.s[b].isEmpty()) 0.3 else 0.0)
                    val kk = key(ns)
                    val old = bestG[kk]
                    if (old != null && old <= ng) continue
                    bestG[kk] = ng
                    val h = hf(ns)
                    val nd = Node(ns, ng, h, ng + wt * h, cur, a, b)
                    heap.add(nd)
                    if (h < bestSeen.h) bestSeen = nd
                }
            }
        }
        if (cands.isNotEmpty()) {
            fun ev(c: Node): Double {
                var empt = 0
                var pref = 0
                for (t in c.s) {
                    if (t.isEmpty()) { empt++; continue }
                    if (t[0] < 100) {
                        var p = 1
                        while (p < t.size && t[p] == t[0]) p++
                        if (p >= 2) pref += p
                    }
                }
                return c.g - 3.0 * empt - 0.35 * pref
            }
            return path(cands.minByOrNull { ev(it) }!!)
        }
        if (bestSeen !== start) return path(bestSeen)
        return emptyList()
    }
}
