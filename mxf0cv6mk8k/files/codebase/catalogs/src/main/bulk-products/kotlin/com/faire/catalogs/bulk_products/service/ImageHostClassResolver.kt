package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.HostClass
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val DROPBOX_DOMAINS = listOf("dropbox.com", "dropboxusercontent.com")
private val GOOGLE_DRIVE_HOSTS = setOf("drive.google.com", "docs.google.com", "drive.usercontent.google.com")
private val SHOPIFY_CDN_HOSTS = setOf("cdn.shopify.com")
private const val ETSY_CDN_DOMAIN = "etsystatic.com"
private val IMAGE_PROXY_HOSTS = setOf("wsrv.nl", "images.weserv.nl")
private const val WETRANSFER_DOMAIN = "wetransfer.com"
private val WETRANSFER_HOSTS = setOf("we.tl")
private val ONEDRIVE_HOSTS = setOf("1drv.ms", "onedrive.live.com")
private const val SHAREPOINT_DOMAIN = "sharepoint.com"
private val BOX_DOMAINS = listOf("box.com", "boxcloud.com")
private const val PCLOUD_LINK_DOMAIN = "pcloud.link"
private val PCLOUD_HOSTS = setOf("my.pcloud.com", "filedn.com", "filedn.eu")

// lh3.googleusercontent.com is left out on purpose: Google products other than Photos also serve images from it, so
// counting it here would inflate the Photos count.
private val GOOGLE_PHOTOS_HOSTS = setOf("photos.google.com", "photos.app.goo.gl")
private const val ICLOUD_DOMAIN = "icloud.com"
private const val CANVA_DOMAIN = "canva.com"
private const val CANVA_LINK_HOST = "canva.link"
private const val CANVA_SITE_DOMAIN = "my.canva.site"

/**
 * Buckets an image URL's host into a small, fixed set of classes for metric tags. Raw hosts are never returned: they
 * are unbounded and brand-supplied, which would blow up tag cardinality.
 */
internal object ImageHostClassResolver {
    fun resolve(cellUrl: String): HostClass {
        val host = cellUrl.toHttpUrlOrNull()?.host ?: return HostClass.OTHER

        return when {
            DROPBOX_DOMAINS.any { host.isWithinDomain(it) } -> HostClass.DROPBOX
            host in GOOGLE_DRIVE_HOSTS -> HostClass.GOOGLE_DRIVE
            host in SHOPIFY_CDN_HOSTS -> HostClass.SHOPIFY_CDN
            host.isWithinDomain(ETSY_CDN_DOMAIN) -> HostClass.ETSY_CDN
            host in IMAGE_PROXY_HOSTS -> HostClass.IMAGE_PROXY
            host.isWithinDomain(WETRANSFER_DOMAIN) || host in WETRANSFER_HOSTS -> HostClass.WETRANSFER
            host in ONEDRIVE_HOSTS || host.isSubdomainOf(SHAREPOINT_DOMAIN) -> HostClass.ONEDRIVE_SHAREPOINT
            BOX_DOMAINS.any { host.isWithinDomain(it) } -> HostClass.BOX
            host.isSubdomainOf(PCLOUD_LINK_DOMAIN) || host in PCLOUD_HOSTS -> HostClass.PCLOUD
            host in GOOGLE_PHOTOS_HOSTS -> HostClass.GOOGLE_PHOTOS
            host.isWithinDomain(ICLOUD_DOMAIN) -> HostClass.ICLOUD
            host.isCanva() -> HostClass.CANVA
            else -> HostClass.OTHER
        }
    }
}

private fun String.isCanva(): Boolean {
    return isWithinDomain(CANVA_DOMAIN) || this == CANVA_LINK_HOST || isSubdomainOf(CANVA_SITE_DOMAIN)
}

private fun String.isWithinDomain(domain: String): Boolean = this == domain || isSubdomainOf(domain)

private fun String.isSubdomainOf(domain: String): Boolean = endsWith(".$domain")
