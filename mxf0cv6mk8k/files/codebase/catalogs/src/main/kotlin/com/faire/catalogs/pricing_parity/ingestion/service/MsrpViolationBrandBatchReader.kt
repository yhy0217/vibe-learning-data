package com.faire.catalogs.pricing_parity.ingestion.service

import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.google.gson.JsonParser
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class MsrpViolationBrandBatch(
    val rowCount: Int,
    val issues: List<MsrpMispricingIssue>,
    val parseSkippedCountByReason: Map<MsrpViolationSkipReason, Int>,
)

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationBrandBatchReader @Inject constructor(
    private val s3Client: S3Client,
) {
    fun read(bucket: String, prefix: String): MsrpViolationBrandBatch? {
        val parseResults = s3Client.listFilesPaginated(bucket, prefix).flatMap { key ->
            s3Client.readFile(bucket, key) { inputStream ->
                inputStream.bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() }
                        .map { MsrpViolationEventParser.parse(JsonParser.parseString(it).asJsonObject) }
                        .toList()
                }
            } ?: return null
        }
        return MsrpViolationBrandBatch(
            rowCount = parseResults.size,
            issues = parseResults.filterIsInstance<MsrpViolationParseResult.Parsed>().map { it.violation },
            parseSkippedCountByReason = parseResults.filterIsInstance<MsrpViolationParseResult.Skipped>()
                .groupingBy { it.reason }
                .eachCount(),
        )
    }
}
