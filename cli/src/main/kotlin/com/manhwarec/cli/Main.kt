package com.manhwarec.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands

class Mr : CliktCommand(name = "mr") {
    override fun help(context: Context) = """
        Manhwa Recommender (command line).

        Typical first run:  mr import  ->  mr review  ->  mr sync  ->  mr recommend
        (mr sync downloads the nightly catalogue; mr fetch builds one locally instead.)
    """.trimIndent()

    override fun run() = Unit
}

fun main(args: Array<String>) = Mr()
    .subcommands(ImportCmd(), ReviewCmd(), SyncCmd(), FetchCmd(), RecommendCmd(), GenresCmd(), EvalCmd(), RetryCmd(), LibraryCmd(), RefreshCmd())
    .main(args)
