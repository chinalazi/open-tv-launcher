package com.openlauncher.tv.ui.home

import kotlin.random.Random

fun main() {
    val random = Random(31819)
    var cases = 0
    for (size in listOf(0, 1, 7, 12, 13, 25, 100, 500)) {
        val rows = (0 until size).toList()
        repeat(100) {
            val user = List(size) { random.nextBoolean() }
            val expected = rows.sortedBy { !user[it] }.take(12)
            check(selectHome(rows, 12) { user[it] } == expected)
            cases++
        }
    }
    var calls = 0
    check(selectHome((1..500).toList(), 12) { calls++; true } == (1..12).toList())
    check(calls == 12)
    println("PASS $cases stable-order comparisons, all-user lookup count $calls/500")
}
