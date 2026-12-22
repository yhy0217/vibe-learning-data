package com.faire.catalogs.bulk_products

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val CANVA_DESIGN_PAGE_PATH = Regex("/design/[^/]+(?:/[^/]+)?/(?:view|edit)/?")
private val ICLOUD_PAGE_PREFIXES = listOf("/iclouddrive/", "/photos/", "/sharedalbum/")
private val BOX_PREVIEW_PREFIXES = listOf("/s/", "/file/", "/folder/")

/**
 * Identifies sharing pages that cannot supply a single image to the bulk uploader, so it can suggest an alternative
 * without making a request. OneDrive and SharePoint classification is limited to folder links, and Canva site assets
 * are left alone because they can serve an image directly.
 */
object UnservableImageHostClassifier {
    fun classify(url: String): String? {
        val httpUrl = url.toHttpUrlOrNull() ?: return null
        val host = httpUrl.host
        val path = httpUrl.encodedPath

        return when (host) {
            "we.tl" -> "WeTransfer".takeIf { path != "/" }
            "wetransfer.com" -> "WeTransfer".takeIf { path.startsWith("/downloads/") }
            "icloud.com", "www.icloud.com" -> "iCloud".takeIf { ICLOUD_PAGE_PREFIXES.any { path.startsWith(it) } }
            "share.icloud.com" -> "iCloud".takeIf { path.startsWith("/photos/") }
            "canva.com", "www.canva.com" -> "Canva".takeIf { CANVA_DESIGN_PAGE_PATH.matches(path) }
            "canva.link" -> "Canva".takeIf { path != "/" }
            "photos.google.com" -> "Google Photos".takeIf { path.startsWith("/share/") || path.startsWith("/photo/") }
            "box.com", "www.box.com", "app.box.com" -> "Box".takeIf { BOX_PREVIEW_PREFIXES.any { path.startsWith(it) } }
            "1drv.ms" -> "OneDrive".takeIf { path.startsWith("/f/") }
            "onedrive.live.com" -> "OneDrive".takeIf { path.startsWith("/:f:/") }
            "u.pcloud.link", "e.pcloud.link", "my.pcloud.com" -> "pCloud".takeIf {
                path == "/publink/show" && !httpUrl.queryParameter("code").isNullOrBlank()
            }
            else -> classifyTenantHost(host, path)
        }
    }

    private fun classifyTenantHost(host: String, path: String): String? {
        val labelEnd = host.indexOf('.')
        if (labelEnd <= 0) return null

        // Only these services put a team, site, or tenant name in one label before the domain.
        return when (host.substring(labelEnd + 1)) {
            "wetransfer.com" -> "WeTransfer".takeIf { path.startsWith("/downloads/") }
            "my.canva.site" -> "Canva".takeIf { !path.startsWith("/_assets/") }
            "sharepoint.com" -> "SharePoint".takeIf { path.startsWith("/:f:/") }
            else -> null
        }
    }
}
