package com.manhwarec

/** Wall-clock time in epoch milliseconds. */
expect fun currentTimeMillis(): Long

/** Unicode NFKD decomposition with combining marks removed ("é" -> "e"). */
expect fun stripDiacritics(s: String): String
