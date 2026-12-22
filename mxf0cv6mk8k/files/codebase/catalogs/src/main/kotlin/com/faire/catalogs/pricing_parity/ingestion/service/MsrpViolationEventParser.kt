package com.faire.catalogs.pricing_parity.ingestion.service

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.MISSING_FIELD
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.MISSING_IMAGE
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.UNSUPPORTED_EVENT_NAME
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent
import com.google.gson.JsonObject
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import java.time.Instant

internal enum class MsrpViolationSkipReason {
    UNSUPPORTED_EVENT_NAME,
    MISSING_IMAGE,
    MISSING_FIELD,
    BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN,
    DELIVERED_AS_BRAND_BATCH,
}

internal sealed interface MsrpViolationParseResult {
    data class Parsed(val violation: MsrpMispricingIssue) : MsrpViolationParseResult
    data class Skipped(val reason: MsrpViolationSkipReason, val field: String? = null) : MsrpViolationParseResult
}

/**
 * Parses a DynamoDB change event or an S3 batch JSON line into an [MsrpMispricingIssue], or a
 * [MsrpViolationSkipReason] if it should be dropped.
 */
internal object MsrpViolationEventParser {
    const val BRAND_TOKEN = "brand_token"
    const val PRODUCT_OPTION_TOKEN = "product_option_token"
    const val PRODUCT_TOKEN = "product_token"
    const val REFERENCE_MSRP_MINOR = "reference_msrp_minor"
    const val CURRENCY = "currency"
    const val PAGE_OPTION_TOKEN = "page_option_token"
    const val CANONICAL_CRAWL_TOKEN = "canonical_crawl_token"
    const val CAPTURED_AT = "captured_at"
    const val STATUS = "status"
    const val RANKING_SCORE = "ranking_score"
    const val IS_EGREGIOUS = "is_egregious"
    const val EXTERNAL_URL = "external_url"
    const val SELLER_RELATIONSHIP = "seller_relationship"
    const val SOURCE = "source"
    const val VIOLATION_TYPE = "violation_type"
    const val EXTERNAL_OPTION_NAME = "external_option_name"
    const val SOURCE_URL_MAX_LENGTH = 2048
    const val EXTERNAL_OPTION_NAME_MAX_LENGTH = 255

    fun parse(event: MsrpViolationDynamoDBChangeEvent): MsrpViolationParseResult {
        if (event.eventName != DynamoDBChangeEvent.EventName.INSERT.name &&
            event.eventName != DynamoDBChangeEvent.EventName.MODIFY.name
        ) {
            return MsrpViolationParseResult.Skipped(UNSUPPORTED_EVENT_NAME)
        }
        val image = event.dynamodb.newImage ?: return MsrpViolationParseResult.Skipped(MISSING_IMAGE)
        return parse(DynamoDBImageMsrpViolationFields(image))
    }

    fun parse(jsonLine: JsonObject): MsrpViolationParseResult = parse(JsonMsrpViolationFields(jsonLine))

    private fun parse(fields: MsrpViolationFields): MsrpViolationParseResult {
        fun missingField(field: String): MsrpViolationParseResult.Skipped = MsrpViolationParseResult.Skipped(MISSING_FIELD, field)

        val brandToken = fields.string(BRAND_TOKEN)?.toToken<BRAND>() ?: return missingField(BRAND_TOKEN)
        val productOptionToken = fields.string(PRODUCT_OPTION_TOKEN)?.toToken<PRODUCT_OPTION>()
            ?: return missingField(PRODUCT_OPTION_TOKEN)
        val productToken = fields.string(PRODUCT_TOKEN)?.toToken<PRODUCT>() ?: return missingField(PRODUCT_TOKEN)

        val referenceMsrpMinor = fields.int(REFERENCE_MSRP_MINOR) ?: return missingField(REFERENCE_MSRP_MINOR)
        val currency = fields.string(CURRENCY) ?: return missingField(CURRENCY)

        val capturedAtIso = fields.string(CAPTURED_AT) ?: return missingField(CAPTURED_AT)
        val capturedAt = DateTime(Instant.parse(capturedAtIso).toEpochMilli(), DateTimeZone.UTC)

        val statusRaw = fields.string(STATUS) ?: return missingField(STATUS)
        val rankingScore = fields.int(RANKING_SCORE) ?: return missingField(RANKING_SCORE)

        val isEgregious = fields.boolean(IS_EGREGIOUS)
        val sourceUrl = fields.string(EXTERNAL_URL)?.takeIf { it.length <= SOURCE_URL_MAX_LENGTH }
        val sellerRelationship = fields.string(SELLER_RELATIONSHIP)?.let(::mapSellerRelationship)
        val sourceProductOptionName = fields.string(EXTERNAL_OPTION_NAME)
            ?.takeIf { it.length <= EXTERNAL_OPTION_NAME_MAX_LENGTH }

        // TODO: MAR2-16: remove these defaults once DS starts populating these fields.
        val source = fields.string(SOURCE)?.let(ProductUniverseProductOptionPriceSource::valueOf)
            ?: ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
        val issueType = fields.string(VIOLATION_TYPE)?.let(ProductUniverseProductOptionPriceIssueType::valueOf)
            ?: ProductUniverseProductOptionPriceIssueType.OVERPRICED

        val pageOptionToken = fields.string(PAGE_OPTION_TOKEN)
        val canonicalCrawlToken = fields.string(CANONICAL_CRAWL_TOKEN)
        if (source == ProductUniverseProductOptionPriceSource.BRAND_WEBSITE && canonicalCrawlToken == null) {
            return MsrpViolationParseResult.Skipped(BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN)
        }

        return MsrpViolationParseResult.Parsed(
            MsrpMispricingIssue(
                brandToken = brandToken,
                productOptionToken = productOptionToken,
                productToken = productToken,
                referenceMsrpCents = referenceMsrpMinor.toLong(),
                currency = currency,
                pageOptionToken = pageOptionToken,
                canonicalCrawlToken = canonicalCrawlToken,
                capturedAt = capturedAt,
                status = mapViolationStatus(statusRaw),
                rankingScore = rankingScore.toDouble(),
                isEgregious = isEgregious,
                sourceUrl = sourceUrl,
                sellerRelationship = sellerRelationship,
                source = source,
                issueType = issueType,
                sourceProductOptionName = sourceProductOptionName,
            ),
        )
    }

    private fun mapViolationStatus(raw: String): ProductUniverseProductOptionPriceStatus {
        return when (raw.uppercase()) {
            "RESOLVED" -> ProductUniverseProductOptionPriceStatus.RESOLVED
            "REVIEW_REQUIRED" -> ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
            "REJECTED" -> ProductUniverseProductOptionPriceStatus.REJECTED
            "APPEALED" -> ProductUniverseProductOptionPriceStatus.APPEALED
            "INVALID" -> ProductUniverseProductOptionPriceStatus.INVALID
            else -> ProductUniverseProductOptionPriceStatus.PENDING
        }
    }

    private fun mapSellerRelationship(raw: String): ProductUniverseProductOptionPriceSellerRelationship? {
        return when (raw.uppercase()) {
            "BRAND_DIRECT" -> ProductUniverseProductOptionPriceSellerRelationship.BRAND_DIRECT
            "THIRD_PARTY_RESELLER" -> ProductUniverseProductOptionPriceSellerRelationship.THIRD_PARTY_RESELLER
            "UNCERTAIN" -> ProductUniverseProductOptionPriceSellerRelationship.UNCERTAIN
            else -> null
        }
    }
}
