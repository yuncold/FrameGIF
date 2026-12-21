// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal const val ProjectUrl = "https://github.com/yuncold/FrameGIF"
internal const val LatestUrl = "$ProjectUrl/releases/latest"

private val versionPattern = Regex("""v?(\d+)\.(\d+)\.(\d+)""")

private fun versionParts(version: String): List<Int>? =
    versionPattern.matchEntire(version)?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: return null }

internal fun newerVersion(installed: String, remote: String): Boolean {
    val local = versionParts(installed.substringBefore("-dev.")) ?: return false
    val latest = versionParts(remote) ?: return false
    for (index in local.indices) {
        if (latest[index] != local[index]) return latest[index] > local[index]
    }
    return false
}

internal fun releaseTag(location: String): String? {
    val tag = when {
        location.startsWith("$ProjectUrl/releases/tag/") -> location.removePrefix("$ProjectUrl/releases/tag/")
        location.startsWith("/yuncold/FrameGIF/releases/tag/") -> location.removePrefix("/yuncold/FrameGIF/releases/tag/")
        else -> return null
    }
    return tag.takeIf { versionParts(it) != null }
}

/** Read the public latest-release redirect. Never follow an arbitrary Location or download an APK. */
internal fun fetchLatestTag(): String {
    val connection = URL(LatestUrl).openConnection() as HttpsURLConnection
    try {
        connection.requestMethod = "HEAD"
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.setRequestProperty("User-Agent", "FrameGIF-Android")
        if (connection.responseCode in listOf(301, 302, 303, 307, 308)) {
            releaseTag(connection.getHeaderField("Location").orEmpty())?.let { return it }
        }
        throw IOException("No release tag")
    } finally {
        connection.disconnect()
    }
}
