package com.faire.catalogs.bulk_products.service

import com.faire.common.ContentDigest
import com.faire.common.DigestVersion

internal object ImageNameNormalizer {
    fun normalize(fileName: String): String {
        return if (fileName.startsWith("http://") || fileName.startsWith("https://")) {
            ContentDigest.hex(fileName, DigestVersion.MD5)
        } else {
            fileName.lowercase().replace(' ', '_')
        }
    }
}
