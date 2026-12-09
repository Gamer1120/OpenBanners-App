package org.openbanners.app.rerouter

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The bits of JavaScript (V8) number and array behaviour the website's rerouter depends on, so the Kotlin port
 * gives bit-identical routes:
 * - Array.prototype.sort: V8's TimSort (node 24 / V8 13.6, third_party/v8/builtins/array-sort.tq). Several of
 *   the rerouter's comparators use tolerances and aren't transitive, so the exact algorithm matters.
 * - Math.hypot: V8's normalised Kahan sum (src/builtins/math.tq), not fdlibm's hypot.
 * - Math.sin/cos/atan2: V8 uses fdlibm, the same code as java.lang.StrictMath.
 * - Math.round, Number.prototype.toFixed, String.prototype.trim, ToInt32.
 */
internal object Js {
    fun sin(x: Double) = StrictMath.sin(x)
    fun cos(x: Double) = StrictMath.cos(x)
    fun atan2(y: Double, x: Double) = StrictMath.atan2(y, x)
    fun sqrt(x: Double) = Math.sqrt(x)

    /** Math.hypot(a, b) as V8 computes it. */
    fun hypot(a: Double, b: Double): Double {
        if (a.isInfinite() || b.isInfinite()) return Double.POSITIVE_INFINITY
        if (a.isNaN() || b.isNaN()) return Double.NaN
        val absA = Math.abs(a)
        val absB = Math.abs(b)
        var max = 0.0
        if (absA > max) max = absA
        if (absB > max) max = absB
        if (max == 0.0) return 0.0
        var sum = 0.0
        var compensation = 0.0
        var n = absA / max
        var summand = n * n - compensation
        var preliminary = sum + summand
        compensation = (preliminary - sum) - summand
        sum = preliminary
        n = absB / max
        summand = n * n - compensation
        preliminary = sum + summand
        sum = preliminary
        return Math.sqrt(sum) * max
    }

    /** Math.round: rounds half up (towards +Infinity). */
    fun round(x: Double): Double {
        if (x.isNaN() || x.isInfinite()) return x
        val floor = Math.floor(x)
        return if (x - floor >= 0.5) floor + 1.0 else floor
    }

    /** Number.prototype.toFixed for |x| < 1e21. */
    fun toFixed(x: Double, digits: Int): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "Infinity" else "-Infinity"
        if (x < 0) return "-" + toFixed(-x, digits)
        return BigDecimal(x).setScale(digits, RoundingMode.HALF_UP).toPlainString()
    }

    /** String(n) for an integral number, as in a template literal with Math.round(d). */
    fun intString(x: Double): String =
        if (x == 0.0) "0" else if (x == Math.rint(x) && Math.abs(x) < 1e21) x.toLong().toString() else x.toString()

    /** ToInt32 of a number (exact for |x| < 2^63, which is all the rerouter's seeds reach). */
    fun toInt32(x: Double): Int = if (x.isNaN() || x.isInfinite()) 0 else x.toLong().toInt()

    private fun isJsWhitespace(c: Char): Boolean = when (c) {
        '\u0009', '\u000A', '\u000B', '\u000C', '\u000D', '\u0020', '\u00A0', '\u1680', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000', '\uFEFF' -> true
        in '\u2000'..'\u200A' -> true
        else -> false
    }

    /** String.prototype.trim. */
    fun trim(s: String): String {
        var start = 0
        var end = s.length
        while (start < end && isJsWhitespace(s[start])) start++
        while (end > start && isJsWhitespace(s[end - 1])) end--
        return s.substring(start, end)
    }

    private val DECIMAL = Regex("^[+-]?(\\d+\\.?\\d*([eE][+-]?\\d+)?|\\.\\d+([eE][+-]?\\d+)?)$")

    /** StringToNumber, i.e. Number("..."). */
    fun stringToNumber(raw: String): Double {
        val s = trim(raw)
        if (s.isEmpty()) return 0.0
        when (s) {
            "Infinity", "+Infinity" -> return Double.POSITIVE_INFINITY
            "-Infinity" -> return Double.NEGATIVE_INFINITY
        }
        val lower = s.lowercase()
        val radix = when {
            lower.startsWith("0x") -> 16
            lower.startsWith("0o") -> 8
            lower.startsWith("0b") -> 2
            else -> 0
        }
        if (radix != 0) {
            val digits = s.substring(2)
            if (digits.isEmpty()) return Double.NaN
            return runCatching { java.math.BigInteger(digits, radix).toDouble() }.getOrDefault(Double.NaN)
        }
        if (!DECIMAL.matches(s)) return Double.NaN
        return s.toDouble()
    }

    /** Array.prototype.sort(comparefn) on [list], in place, exactly as V8 13.6's TimSort orders it. */
    fun <T> sort(list: MutableList<T>, compare: (T, T) -> Double): MutableList<T> {
        val length = list.size
        if (length < 2) return list
        val work = arrayOfNulls<Any?>(length)
        for (i in 0 until length) work[i] = list[i]
        @Suppress("UNCHECKED_CAST")
        TimSort(work) { a, b -> compare(a as T, b as T) }.sort()
        @Suppress("UNCHECKED_CAST")
        for (i in 0 until length) list[i] = work[i] as T
        return list
    }

    /** A sorted copy (for array.slice().sort(...) or sorting a fresh filter() result). */
    fun <T> sorted(items: List<T>, compare: (T, T) -> Double): MutableList<T> = sort(ArrayList(items), compare)

    private class TimSort(val work: Array<Any?>, val cmp: (Any?, Any?) -> Double) {
        var minGallop = MIN_GALLOP_WINS
        val runBase = IntArray(MAX_MERGE_PENDING)
        val runLength = IntArray(MAX_MERGE_PENDING)
        var pending = 0
        var temp: Array<Any?> = arrayOfNulls(TEMP_SIZE)

        /** SortCompareUserFn: NaN counts as +0. */
        fun compare(a: Any?, b: Any?): Double {
            val v = cmp(a, b)
            return if (v.isNaN()) 0.0 else v
        }

        fun tempArray(requested: Int): Array<Any?> {
            val minSize = Math.max(TEMP_SIZE, requested)
            if (temp.size >= minSize) return temp
            temp = arrayOfNulls(minSize)
            return temp
        }

        fun copy(source: Array<Any?>, srcPos: Int, target: Array<Any?>, dstPos: Int, length: Int) {
            if (srcPos < dstPos) {
                var srcIdx = srcPos + length - 1
                var dstIdx = dstPos + length - 1
                while (srcIdx >= srcPos) target[dstIdx--] = source[srcIdx--]
            } else {
                var srcIdx = srcPos
                var dstIdx = dstPos
                val to = srcPos + length
                while (srcIdx < to) target[dstIdx++] = source[srcIdx++]
            }
        }

        fun binaryInsertionSort(low: Int, startArg: Int, high: Int) {
            var start = if (low == startArg) startArg + 1 else startArg
            while (start < high) {
                var left = low
                var right = start
                val pivot = work[right]
                while (left < right) {
                    val mid = left + ((right - left) shr 1)
                    val order = compare(pivot, work[mid])
                    if (order < 0) right = mid else left = mid + 1
                }
                var p = start
                while (p > left) {
                    work[p] = work[p - 1]
                    p--
                }
                work[left] = pivot
                start++
            }
        }

        fun countAndMakeRun(lowArg: Int, high: Int): Int {
            val low = lowArg + 1
            if (low == high) return 1
            var runLen = 2
            val elementLow = work[low]
            val elementLowPred = work[low - 1]
            var order = compare(elementLow, elementLowPred)
            val isDescending = order < 0
            var previous = elementLow
            var idx = low + 1
            while (idx < high) {
                val current = work[idx]
                order = compare(current, previous)
                if (isDescending) {
                    if (order >= 0) break
                } else {
                    if (order < 0) break
                }
                previous = current
                ++runLen
                idx++
            }
            if (isDescending) reverseRange(lowArg, lowArg + runLen)
            return runLen
        }

        fun reverseRange(from: Int, to: Int) {
            var low = from
            var high = to - 1
            while (low < high) {
                val el = work[low]
                val eh = work[high]
                work[low++] = eh
                work[high--] = el
            }
        }

        fun gallopLeft(array: Array<Any?>, key: Any?, base: Int, length: Int, hint: Int): Int {
            var lastOfs = 0
            var offset = 1
            var order = compare(array[base + hint], key)
            if (order < 0) {
                val maxOfs = length - hint
                while (offset < maxOfs) {
                    order = compare(array[base + hint + offset], key)
                    if (order >= 0) break
                    lastOfs = offset
                    offset = (offset shl 1) + 1
                    if (offset <= 0) offset = maxOfs
                }
                if (offset > maxOfs) offset = maxOfs
                lastOfs += hint
                offset += hint
            } else {
                val maxOfs = hint + 1
                while (offset < maxOfs) {
                    order = compare(array[base + hint - offset], key)
                    if (order < 0) break
                    lastOfs = offset
                    offset = (offset shl 1) + 1
                    if (offset <= 0) offset = maxOfs
                }
                if (offset > maxOfs) offset = maxOfs
                val tmp = lastOfs
                lastOfs = hint - offset
                offset = hint - tmp
            }
            lastOfs++
            while (lastOfs < offset) {
                val m = lastOfs + ((offset - lastOfs) shr 1)
                order = compare(array[base + m], key)
                if (order < 0) lastOfs = m + 1 else offset = m
            }
            return offset
        }

        fun gallopRight(array: Array<Any?>, key: Any?, base: Int, length: Int, hint: Int): Int {
            var lastOfs = 0
            var offset = 1
            var order = compare(key, array[base + hint])
            if (order < 0) {
                val maxOfs = hint + 1
                while (offset < maxOfs) {
                    order = compare(key, array[base + hint - offset])
                    if (order >= 0) break
                    lastOfs = offset
                    offset = (offset shl 1) + 1
                    if (offset <= 0) offset = maxOfs
                }
                if (offset > maxOfs) offset = maxOfs
                val tmp = lastOfs
                lastOfs = hint - offset
                offset = hint - tmp
            } else {
                val maxOfs = length - hint
                while (offset < maxOfs) {
                    order = compare(key, array[base + hint + offset])
                    if (order < 0) break
                    lastOfs = offset
                    offset = (offset shl 1) + 1
                    if (offset <= 0) offset = maxOfs
                }
                if (offset > maxOfs) offset = maxOfs
                lastOfs += hint
                offset += hint
            }
            lastOfs++
            while (lastOfs < offset) {
                val m = lastOfs + ((offset - lastOfs) shr 1)
                order = compare(key, array[base + m])
                if (order < 0) offset = m else lastOfs = m + 1
            }
            return offset
        }

        fun mergeAt(i: Int) {
            val stackSize = pending
            var baseA = runBase[i]
            var lengthA = runLength[i]
            val baseB = runBase[i + 1]
            var lengthB = runLength[i + 1]
            runLength[i] = lengthA + lengthB
            if (i == stackSize - 3) {
                runBase[i + 1] = runBase[i + 2]
                runLength[i + 1] = runLength[i + 2]
            }
            pending = stackSize - 1
            val k = gallopRight(work, work[baseB], baseA, lengthA, 0)
            baseA += k
            lengthA -= k
            if (lengthA == 0) return
            lengthB = gallopLeft(work, work[baseA + lengthA - 1], baseB, lengthB, lengthB - 1)
            if (lengthB == 0) return
            if (lengthA <= lengthB) mergeLow(baseA, lengthA, baseB, lengthB) else mergeHigh(baseA, lengthA, baseB, lengthB)
        }

        fun mergeLow(baseA: Int, lengthAArg: Int, baseB: Int, lengthBArg: Int) {
            var lengthA = lengthAArg
            var lengthB = lengthBArg
            val tempArray = tempArray(lengthA)
            copy(work, baseA, tempArray, 0, lengthA)
            var dest = baseA
            var cursorTemp = 0
            var cursorB = baseB
            work[dest++] = work[cursorB++]
            var copyB = false
            run outer@{
                if (--lengthB == 0) return@outer
                if (lengthA == 1) { copyB = true; return@outer }
                var minGallopLocal = minGallop
                while (true) {
                    var nofWinsA = 0
                    var nofWinsB = 0
                    while (true) {
                        val order = compare(work[cursorB], tempArray[cursorTemp])
                        if (order < 0) {
                            work[dest++] = work[cursorB++]
                            ++nofWinsB
                            --lengthB
                            nofWinsA = 0
                            if (lengthB == 0) return@outer
                            if (nofWinsB >= minGallopLocal) break
                        } else {
                            work[dest++] = tempArray[cursorTemp++]
                            ++nofWinsA
                            --lengthA
                            nofWinsB = 0
                            if (lengthA == 1) { copyB = true; return@outer }
                            if (nofWinsA >= minGallopLocal) break
                        }
                    }
                    ++minGallopLocal
                    var firstIteration = true
                    while (nofWinsA >= MIN_GALLOP_WINS || nofWinsB >= MIN_GALLOP_WINS || firstIteration) {
                        firstIteration = false
                        minGallopLocal = Math.max(1, minGallopLocal - 1)
                        minGallop = minGallopLocal
                        nofWinsA = gallopRight(tempArray, work[cursorB], cursorTemp, lengthA, 0)
                        if (nofWinsA > 0) {
                            copy(tempArray, cursorTemp, work, dest, nofWinsA)
                            dest += nofWinsA
                            cursorTemp += nofWinsA
                            lengthA -= nofWinsA
                            if (lengthA == 1) { copyB = true; return@outer }
                            if (lengthA == 0) return@outer
                        }
                        work[dest++] = work[cursorB++]
                        if (--lengthB == 0) return@outer
                        nofWinsB = gallopLeft(work, tempArray[cursorTemp], cursorB, lengthB, 0)
                        if (nofWinsB > 0) {
                            copy(work, cursorB, work, dest, nofWinsB)
                            dest += nofWinsB
                            cursorB += nofWinsB
                            lengthB -= nofWinsB
                            if (lengthB == 0) return@outer
                        }
                        work[dest++] = tempArray[cursorTemp++]
                        if (--lengthA == 1) { copyB = true; return@outer }
                    }
                    ++minGallopLocal
                    minGallop = minGallopLocal
                }
            }
            if (!copyB) {
                if (lengthA > 0) copy(tempArray, cursorTemp, work, dest, lengthA)
            } else {
                copy(work, cursorB, work, dest, lengthB)
                work[dest + lengthB] = tempArray[cursorTemp]
            }
        }

        fun mergeHigh(baseA: Int, lengthAArg: Int, baseB: Int, lengthBArg: Int) {
            var lengthA = lengthAArg
            var lengthB = lengthBArg
            val tempArray = tempArray(lengthB)
            copy(work, baseB, tempArray, 0, lengthB)
            var dest = baseB + lengthB - 1
            var cursorTemp = lengthB - 1
            var cursorA = baseA + lengthA - 1
            work[dest--] = work[cursorA--]
            var copyA = false
            run outer@{
                if (--lengthA == 0) return@outer
                if (lengthB == 1) { copyA = true; return@outer }
                var minGallopLocal = minGallop
                while (true) {
                    var nofWinsA = 0
                    var nofWinsB = 0
                    while (true) {
                        val order = compare(tempArray[cursorTemp], work[cursorA])
                        if (order < 0) {
                            work[dest--] = work[cursorA--]
                            ++nofWinsA
                            --lengthA
                            nofWinsB = 0
                            if (lengthA == 0) return@outer
                            if (nofWinsA >= minGallopLocal) break
                        } else {
                            work[dest--] = tempArray[cursorTemp--]
                            ++nofWinsB
                            --lengthB
                            nofWinsA = 0
                            if (lengthB == 1) { copyA = true; return@outer }
                            if (nofWinsB >= minGallopLocal) break
                        }
                    }
                    ++minGallopLocal
                    var firstIteration = true
                    while (nofWinsA >= MIN_GALLOP_WINS || nofWinsB >= MIN_GALLOP_WINS || firstIteration) {
                        firstIteration = false
                        minGallopLocal = Math.max(1, minGallopLocal - 1)
                        minGallop = minGallopLocal
                        var k = gallopRight(work, tempArray[cursorTemp], baseA, lengthA, lengthA - 1)
                        nofWinsA = lengthA - k
                        if (nofWinsA > 0) {
                            dest -= nofWinsA
                            cursorA -= nofWinsA
                            copy(work, cursorA + 1, work, dest + 1, nofWinsA)
                            lengthA -= nofWinsA
                            if (lengthA == 0) return@outer
                        }
                        work[dest--] = tempArray[cursorTemp--]
                        if (--lengthB == 1) { copyA = true; return@outer }
                        k = gallopLeft(tempArray, work[cursorA], 0, lengthB, lengthB - 1)
                        nofWinsB = lengthB - k
                        if (nofWinsB > 0) {
                            dest -= nofWinsB
                            cursorTemp -= nofWinsB
                            copy(tempArray, cursorTemp + 1, work, dest + 1, nofWinsB)
                            lengthB -= nofWinsB
                            if (lengthB == 1) { copyA = true; return@outer }
                            if (lengthB == 0) return@outer
                        }
                        work[dest--] = work[cursorA--]
                        if (--lengthA == 0) return@outer
                    }
                    ++minGallopLocal
                    minGallop = minGallopLocal
                }
            }
            if (!copyA) {
                if (lengthB > 0) copy(tempArray, 0, work, dest - (lengthB - 1), lengthB)
            } else {
                dest -= lengthA
                cursorA -= lengthA
                copy(work, cursorA + 1, work, dest + 1, lengthA)
                work[dest] = tempArray[cursorTemp]
            }
        }

        fun runInvariantEstablished(n: Int): Boolean {
            if (n < 2) return true
            return runLength[n - 2] > runLength[n - 1] + runLength[n]
        }

        fun mergeCollapse() {
            while (pending > 1) {
                var n = pending - 2
                if (!runInvariantEstablished(n + 1) || !runInvariantEstablished(n)) {
                    if (runLength[n - 1] < runLength[n + 1]) --n
                    mergeAt(n)
                } else if (runLength[n] <= runLength[n + 1]) {
                    mergeAt(n)
                } else {
                    break
                }
            }
        }

        fun mergeForceCollapse() {
            while (pending > 1) {
                var n = pending - 2
                if (n > 0 && runLength[n - 1] < runLength[n + 1]) --n
                mergeAt(n)
            }
        }

        fun sort() {
            val length = work.size
            if (length < 2) return
            var remaining = length
            var low = 0
            var n = remaining
            var r = 0
            while (n >= 64) {
                r = r or (n and 1)
                n = n shr 1
            }
            val minRunLength = n + r
            while (remaining != 0) {
                var currentRunLength = countAndMakeRun(low, low + remaining)
                if (currentRunLength < minRunLength) {
                    val forced = Math.min(minRunLength, remaining)
                    binaryInsertionSort(low, low + currentRunLength, low + forced)
                    currentRunLength = forced
                }
                runBase[pending] = low
                runLength[pending] = currentRunLength
                pending++
                mergeCollapse()
                low += currentRunLength
                remaining -= currentRunLength
            }
            mergeForceCollapse()
        }

        companion object {
            const val MIN_GALLOP_WINS = 7
            const val MAX_MERGE_PENDING = 85
            const val TEMP_SIZE = 32
        }
    }
}

/** Array.prototype.slice(start, end) with JS index rules (negative counts from the end; slice(-0) is everything). */
internal fun <T> List<T>.jsSlice(start: Int = 0, end: Int = size): MutableList<T> {
    val len = size
    val from = if (start < 0) Math.max(len + start, 0) else Math.min(start, len)
    val to = if (end < 0) Math.max(len + end, 0) else Math.min(end, len)
    return if (from >= to) ArrayList() else ArrayList(subList(from, to))
}
