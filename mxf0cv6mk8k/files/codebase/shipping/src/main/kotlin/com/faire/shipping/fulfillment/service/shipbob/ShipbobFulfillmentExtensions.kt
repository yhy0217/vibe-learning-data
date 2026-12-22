package com.faire.shipping.fulfillment.service.shipbob

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Extracts the `cursor` query parameter from a URL string.
 * ShipBob returns relative paths (e.g. `/inventory-level?cursor=...`), so a fake base URL is
 * prepended to make it absolute before parsing with [okhttp3.HttpUrl].
 */
internal fun String.extractCursorParam(): String? {
    return "https://fake.com$this".toHttpUrlOrNull()?.queryParameter("cursor")
}
