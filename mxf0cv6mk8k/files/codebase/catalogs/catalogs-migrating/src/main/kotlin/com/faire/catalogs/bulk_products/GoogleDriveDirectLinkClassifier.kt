package com.faire.catalogs.bulk_products

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val GOOGLE_DRIVE_DIRECT_FILE_PATH_BY_HOST = mapOf(
    "docs.google.com" to "/uc",
    "drive.usercontent.google.com" to "/download",
    "drive.google.com" to "/thumbnail",
)

/**
 * Recognizes the Google Drive links that already point at a file's bytes but that the share-link normalizer passes
 * through as ordinary URLs. They need no rewrite, so they are requested as written, yet a failure on one of them has
 * the same likely causes as on any other Drive file link: the file isn't shared publicly or isn't a supported image.
 * This lets the bulk image downloader give the brand that message instead of the generic one.
 *
 * Hosts and paths match exactly, never by suffix or prefix, the same way the normalizer matches Drive hosts, so a
 * look-alike host never gets the Drive message.
 */
object GoogleDriveDirectLinkClassifier {
    fun isDirectFileLink(url: String): Boolean {
        val httpUrl = url.toHttpUrlOrNull() ?: return false
        return GOOGLE_DRIVE_DIRECT_FILE_PATH_BY_HOST[httpUrl.host] == httpUrl.encodedPath
    }
}
