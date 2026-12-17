package com.manhwarec.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.subcommands

class Mr : CliktCommand(name = "mr") {
    override fun help(context: Context) = """
        Manhwa Recommender (command line).

        Typical first run:  mr import  ->  mr review  ->  mr fetch  ->  mr recommend
    """.trimIndent()

    override fun run() = Unit
}

fun main(args: Array<String>) = Mr()
    .subcommands(ImportCmd(), ReviewCmd(), FetchCmd(), RecommendCmd(), GenresCmd(), EvalCmd(), LibraryCmd())
    .main(args)
