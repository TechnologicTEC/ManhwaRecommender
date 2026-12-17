package com.manhwarec

import java.text.Normalizer

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

private val combiningMarks = Regex("\\p{M}+")

actual fun stripDiacritics(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFKD).replace(combiningMarks, "")
