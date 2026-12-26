package dev.lif.app

import java.time.Duration
import java.time.Instant

fun shortAge(published: String, now: Instant = Instant.now()): String {
    // Older servers leave off the time zone; Lemmy times are always UTC.
    val time = runCatching { Instant.parse(published) }
        .recoverCatching { Instant.parse(published + "Z") }
        .getOrNull() ?: return ""
    val minutes = Duration.between(time, now).toMinutes()
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 60 * 24 -> "${minutes / 60}h"
        minutes < 60 * 24 * 30 -> "${minutes / (60 * 24)}d"
        minutes < 60 * 24 * 365 -> "${minutes / (60 * 24 * 30)}mo"
        else -> "${minutes / (60 * 24 * 365)}y"
    }
}

fun shortCount(n: Long): String = when {
    n < 0 -> "-" + shortCount(-n)
    n < 10_000 -> n.toString()
    n < 1_000_000 -> "${n / 1000}k"
    else -> "${n / 1_000_000}.${n % 1_000_000 / 100_000}M"
}

fun plural(n: Long, one: String, many: String = one + "s") = "${shortCount(n)} ${if (n == 1L) one else many}"
