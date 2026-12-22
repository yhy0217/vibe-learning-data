package com.faire.brand.safety

import com.faire.common.ContentDigest
import com.faire.common.DigestVersion
import com.faire.proto.safetykit.SafetyKitDataItem

internal object SafetyKitPayloadFingerprinter {
    const val SCHEMA_VERSION = 1

    fun fingerprint(dataItem: SafetyKitDataItem): String {
        val versionedBytes = "$SCHEMA_VERSION:".toByteArray(Charsets.UTF_8) + dataItem.encode()
        return ContentDigest.hex(versionedBytes, DigestVersion.SHA_256)
    }
}
