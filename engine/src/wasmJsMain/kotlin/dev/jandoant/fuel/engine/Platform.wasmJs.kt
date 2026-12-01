package dev.jandoant.fuel.engine

private fun jsOffset(ms: Double): Int = js("-(new Date(ms).getTimezoneOffset())")

actual fun localOffsetMinutes(epochMs: Long): Int = jsOffset(epochMs.toDouble())
