package com.manhwarec.app.data

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** True when [e] (or what caused it) means the phone couldn't reach the internet. */
fun isNetworkProblem(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(8).any {
    it is UnknownHostException || it is ConnectException || it is NoRouteToHostException || it is SocketTimeoutException ||
        it::class.simpleName.orEmpty().contains("Timeout") || (it is IOException && it.message.orEmpty().contains("network", ignoreCase = true))
}
