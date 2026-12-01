package dev.jandoant.fuel.engine

/** Tests run in UTC so they give the same days on every machine. */
actual fun localOffsetMinutes(epochMs: Long): Int = 0
