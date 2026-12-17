package com.prirai.android.nira.proxy

import java.io.IOException

/** One-off connectivity test of a single proxy: connects through it and reports exit IP and geo. */
object ProxyTester {
    sealed interface Result {
        data class Ok(val millis: Long, val geo: GeoInfo?) : Result
        data class Failed(val reason: String) : Result
    }

    /** Blocking; call off the main thread. */
    fun test(entry: ProxyEntry): Result {
        val upstream = try {
            UpstreamFactory.create(entry)
        } catch (e: IllegalArgumentException) {
            return Result.Failed(e.message ?: "invalid settings")
        } catch (e: UnsupportedOperationException) {
            return Result.Failed(e.message ?: "unsupported")
        }
        val start = System.nanoTime()
        return try {
            val found = GeoLookup.lookupDetailed { host, port -> upstream.connect(host, port) }
            val ms = (System.nanoTime() - start) / 1_000_000
            val geo = found.info
            when {
                geo != null -> Result.Ok(ms, geo)
                // the tunnel did not open: that is the proxy (or the way to it), not the test servers
                found.proxyDown -> Result.Failed("proxy unreachable: ${found.why}")
                else -> Result.Failed("proxy answers, but no test server did (${found.why})")
            }
        } catch (e: UpstreamException) {
            Result.Failed(e.message ?: e.kind.name)
        } catch (e: IOException) {
            Result.Failed(e.javaClass.simpleName)
        }
    }
}
