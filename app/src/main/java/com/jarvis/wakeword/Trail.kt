package com.jarvis.wakeword

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances, trips and what was asked about places. Plain Kotlin, so it can be tested. */
object Trail {

    data class Point(val lat: Double, val lon: Double, val at: Long)

    fun metres(a: Point, b: Point): Double {
        val r = Math.PI / 180
        val x = sin((b.lat - a.lat) * r / 2)
        val y = sin((b.lon - a.lon) * r / 2)
        return 2 * 6_371_000 * asin(sqrt(x * x + cos(a.lat * r) * cos(b.lat * r) * y * y))
    }

    /** Small jumps are GPS noise while standing still, so they are not counted. */
    fun length(points: List<Point>): Double {
        var last = points.firstOrNull() ?: return 0.0
        var total = 0.0
        for (point in points) {
            val step = metres(last, point)
            if (step >= 20) {
                total += step
                last = point
            }
        }
        return total
    }

    fun write(p: Point) = "${p.lat},${p.lon},${p.at}"

    fun read(line: String): Point? {
        val part = line.split(",")
        return Point(
            part.getOrNull(0)?.toDoubleOrNull() ?: return null,
            part.getOrNull(1)?.toDoubleOrNull() ?: return null,
            part.getOrNull(2)?.toLongOrNull() ?: return null
        )
    }

    sealed class Ask {
        object Start : Ask()
        object Stop : Ask()
        object Summary : Ask()
        object Erase : Ask()
        object Places : Ask()
        data class Save(val name: String) : Ask()
        data class Forget(val name: String) : Ask()
        data class Remind(val what: String, val place: String) : Ask()
    }

    fun parse(message: String): Ask? {
        val text = message.trim().trimEnd('.', '!', '?').replace(Regex("^(?:please )", RegexOption.IGNORE_CASE), "")
        fun match(pattern: String) = Regex("^(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)
        match("(?:start|begin) (?:location |gps |live )?(?:tracking(?: me| my location)?)|track (?:me|my location|my trip)")
            ?.let { return Ask.Start }
        match("(?:stop|end) (?:location |gps |live )?tracking(?: me| my location)?")?.let { return Ask.Stop }
        match("(?:show )?(?:my )?(?:trip|trips|trip summary|travel summary|location history)|how far (?:have i|did i) (?:gone|go|travel|travelled)")
            ?.let { return Ask.Summary }
        match("(?:delete|clear|erase) (?:my )?(?:location|trip) history")?.let { return Ask.Erase }
        match("(?:show )?my (?:saved )?places")?.let { return Ask.Places }
        match("save (?:this|my current) (?:place|location|spot) as (.+)")?.let { return Ask.Save(it.groupValues[1].lowercase()) }
        match("(?:forget|delete|remove) (?:the )?place (.+)")?.let { return Ask.Forget(it.groupValues[1].lowercase()) }
        match("remind me to (.+?) when i (?:reach|get to|arrive at|am at) (?:my |the )?(.+)")
            ?.let { return Ask.Remind(it.groupValues[1], it.groupValues[2].lowercase()) }
        return null
    }
}
