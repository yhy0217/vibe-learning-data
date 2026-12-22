package com.faire.catalogs.bulk_products

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val IMAGE_PROXY_HOSTS = setOf("wsrv.nl", "images.weserv.nl")

object ImageProxyUrlUnwrapper {
    fun unwrap(url: String): HttpUrl? {
        val proxyUrl = url.toHttpUrlOrNull() ?: return null
        if (proxyUrl.host !in IMAGE_PROXY_HOSTS) return null

        return proxyUrl.queryParameter("url")?.toHttpUrlOrNull()
    }
}
