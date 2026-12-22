package com.faire.catalogs.web_bridge.api.dynamo

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.getDateTime
import com.faire.proto.rfc3339.Timestamp
import org.joda.time.DateTime

data class WebBridgeEntityResolutionData(
    val brandToken: Token<BRAND>,
    val pageToken: String,
    val pageOptionToken: String,
    val hasSameProduct: Boolean,
    val isMatch: Boolean,
    val faireProductToken: String?,
    val faireProductOptionToken: String?,
    val edgeCaseTag: List<String>?,
    val imageError: Boolean?,
    val createdAt: Timestamp,
    val similarityScore: Double?,
    val confidenceScore: Double,
    val canonicalCrawlToken: String?,
) {
    fun canBeImported(createdAfter: DateTime): Boolean =
        !isMatch && createdAt.getDateTime() >= createdAfter
}
