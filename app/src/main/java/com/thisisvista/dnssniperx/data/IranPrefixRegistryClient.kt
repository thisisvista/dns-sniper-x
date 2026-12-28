package com.thisisvista.dnssniperx.data

import com.thisisvista.dnssniperx.BuildConfig

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/** Fetches official RIPE NCC delegated stats and retains only Iranian IPv4 allocations. */
object IranPrefixRegistryClient {
    const val SOURCE_ID = "iran-ripe-delegated-prefixes"
    const val SOURCE_URL = "https://ftp.ripe.net/pub/stats/ripencc/delegated-ripencc-latest"
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val MAX_FILE_CHARS = 20_000_000
    private const val MAX_LINES = 300_000
    // RIPE data is mirrored by the other RIRs; try independent HTTPS mirrors if RIPE is unreachable.
    private val SOURCE_URLS = listOf(
        SOURCE_URL,
        "https://ftp.iana.org/pub/mirror/rirstats/ripencc/delegated-ripencc-latest",
        "https://ftp.apnic.net/pub/stats/ripencc/delegated-ripencc-latest"
    )

    suspend fun fetchIranRanges(onProgress: suspend (String) -> Unit = {}): List<IranPrefixDiscovery.Ipv4Range> =
        withContext(Dispatchers.IO) {
            var lastError: Exception? = null
            for ((sourceIndex, source) in SOURCE_URLS.withIndex()) {
                currentCoroutineContext().ensureActive()
                try {
                    onProgress(if (sourceIndex == 0) "Connecting to RIPE registry…" else "RIPE is unavailable; trying registry mirror $sourceIndex/${SOURCE_URLS.lastIndex}…")
                    val url = URL(source)
                    require(url.protocol == "https" && url.host in setOf("ftp.ripe.net", "ftp.iana.org", "ftp.apnic.net") && url.port in listOf(-1, 443)) { "Registry mirror URL is not allowed" }
                    val connection = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = CONNECT_TIMEOUT_MS
                        readTimeout = READ_TIMEOUT_MS
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", "DNS-SniperX/${BuildConfig.VERSION_NAME} Android")
                        setRequestProperty("Accept", "text/plain")
                    }
                    try {
                        val status = connection.responseCode
                        check(status == HttpURLConnection.HTTP_OK) { "Registry mirror returned HTTP $status" }
                        require(connection.contentLengthLong <= MAX_FILE_CHARS.toLong()) { "Registry source exceeded the size limit" }
                        val ranges = LinkedHashSet<IranPrefixDiscovery.Ipv4Range>()
                        var charsRead = 0
                        var lineCount = 0
                        BufferedReader(InputStreamReader(connection.inputStream, StandardCharsets.UTF_8)).use { reader ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val line = reader.readLine() ?: break
                                lineCount++
                                charsRead += line.length + 1
                                require(charsRead <= MAX_FILE_CHARS) { "Registry source exceeded the size limit" }
                                require(lineCount <= MAX_LINES) { "Registry source exceeded the line limit" }
                                IranPrefixDiscovery.parseDelegatedIpv4Line(line)?.let(ranges::add)
                            }
                        }
                        val sortedRanges = ranges.sortedBy { it.start }
                        check(sortedRanges.isNotEmpty()) { "Registry source contained no Iranian IPv4 allocations" }
                        onProgress("Registry data loaded: ${sortedRanges.size} Iranian IPv4 allocation ranges parsed.")
                        return@withContext sortedRanges
                    } finally { connection.disconnect() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (exception: Exception) {
                    lastError = exception
                    onProgress("Registry source ${sourceIndex + 1} failed: ${exception.message?.take(90) ?: "network error"}")
                }
            }
            throw IllegalStateException("All RIPE registry sources timed out or were unavailable. Check your connection and try again.", lastError)
        }
}