package dev.jandoant.fuel.engine

/** Offset of the device's local time from UTC at [epochMs], in minutes (the browser knows the time zone rules). */
expect fun localOffsetMinutes(epochMs: Long): Int
