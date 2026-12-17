package com.manhwarec.catalog

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** [CatalogSyncIo] for the PC and the phone. [client] must have the HttpTimeout plugin (see [defaultHttpClient]). */
class JavaCatalogSyncIo(private val client: HttpClient) : CatalogSyncIo {
    override suspend fun getText(url: String): String {
        val resp = client.get(url) { header("User-Agent", USER_AGENT) }
        if (resp.status.value != 200) error("HTTP ${resp.status.value} for $url")
        return resp.bodyAsText()
    }

    override suspend fun download(url: String, toPath: String) {
        client.prepareGet(url) {
            header("User-Agent", USER_AGENT)
            timeout { requestTimeoutMillis = 15 * 60_000L; socketTimeoutMillis = 60_000L }
        }.execute { resp ->
            if (resp.status.value != 200) error("HTTP ${resp.status.value} for $url")
            withContext(Dispatchers.IO) {
                val f = File(toPath)
                f.parentFile?.mkdirs()
                resp.bodyAsChannel().toInputStream().use { input -> f.outputStream().use { input.copyTo(it, 1 shl 16) } }
            }
        }
    }

    override fun size(path: String): Long = File(path).length()
    override fun sha256(path: String): String = sha256File(File(path))

    override fun gunzip(fromPath: String, toPath: String) {
        GZIPInputStream(File(fromPath).inputStream().buffered()).use { z -> File(toPath).outputStream().use { z.copyTo(it, 1 shl 16) } }
    }

    override fun isSqlite(path: String): Boolean =
        File(path).inputStream().use { String(it.readNBytes(15), Charsets.US_ASCII) } == "SQLite format 3"

    override fun delete(path: String) { File(path).delete() }

    override fun replace(fromPath: String, toPath: String) {
        Files.move(File(fromPath).toPath(), File(toPath).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        const val USER_AGENT = "ManhwaRecommender/0.1 (personal, non-commercial)"
    }
}

fun sha256File(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 16)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}
