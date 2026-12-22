package com.faire.misk.web

import java.net.URLDecoder

/**
 * URL-decodes a path parameter to ensure consistent behavior with Jersey.
 *
 * Misk doesn't automatically URL-decode path parameters like Jersey does,
 * so this extension function provides a consistent way to decode them.
 *
 * @param pathParam The raw path parameter from @PathParam
 * @return The URL-decoded path parameter
 */
fun String.urlDecoded(): String = URLDecoder.decode(this, "UTF-8")
