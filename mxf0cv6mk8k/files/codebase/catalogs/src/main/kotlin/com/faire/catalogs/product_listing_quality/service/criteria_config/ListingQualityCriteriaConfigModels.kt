package com.faire.catalogs.product_listing_quality.service.criteria_config

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.google.gson.annotations.SerializedName
import org.joda.time.DateTime

/**
 * Root structure for the Listing Quality criteria config JSON stored in S3.
 * Location: s3://<bucket>/lq_criteria_config.json
 *
 * Used by the Listing Quality hackweek project for criteria benchmark scoring.
 */
data class ListingQualityCriteriaConfig(
    @SerializedName("generated_at") val generatedAt: DateTime,
    val taxonomy: Map<String, TaxonomyCriteria>,
)

/**
 * Criteria configuration for a taxonomy, keyed by taxonomy_type_token in the config.
 */
data class TaxonomyCriteria(
    val name: String,
    val criteria: List<ListingQualityCriterion>,
)

/**
 * Product area this criterion evaluates.
 * Helps identify which part of the product (images, description, attributes) to look at.
 */
enum class ListingQualityCriteriaField {
    @SerializedName("image")
    IMAGE,

    @SerializedName("description")
    DESCRIPTION,

    @SerializedName("title")
    TITLE,

    @SerializedName("attributes")
    ATTRIBUTES,
}

/**
 * Comparison operator for criterion evaluation.
 */
enum class ListingQualityCriteriaOp {
    @SerializedName(">=")
    GREATER_OR_EQUAL,

    @SerializedName("<=")
    LESS_OR_EQUAL,

    @SerializedName("==")
    EQUALS,

    @SerializedName("exists")
    EXISTS,

    @SerializedName("between")
    BETWEEN,
}

/**
 * Specific metric the evaluator checks within a product area.
 * Tells backend logic exactly what to look at (e.g. description_length vs description_content).
 */
enum class ListingQualityCriteriaType {
    @SerializedName("description_length")
    DESCRIPTION_LENGTH,

    @SerializedName("description_content")
    DESCRIPTION_CONTENT,

    @SerializedName("description_case_ratio")
    DESCRIPTION_CASE_RATIO,

    @SerializedName("title_length")
    TITLE_LENGTH,

    @SerializedName("title_case_ratio")
    TITLE_CASE_RATIO,

    @SerializedName("product_image_count")
    PRODUCT_IMAGE_COUNT,

    @SerializedName("total_image_count")
    TOTAL_IMAGE_COUNT,

    @SerializedName("minimum_image_resolution")
    MINIMUM_IMAGE_RESOLUTION,

    @SerializedName("median_image_resolution")
    MEDIAN_IMAGE_RESOLUTION,

    @SerializedName("hero_image_resolution")
    HERO_IMAGE_RESOLUTION,

    @SerializedName("attributes_count")
    ATTRIBUTES_COUNT,

    @SerializedName("attribute_exists")
    ATTRIBUTE_EXISTS,
}

/**
 * A single benchmark criterion rule.
 *
 * @param field Product area this criterion evaluates (images, description, attributes)
 * @param type Specific metric to evaluate (e.g. description_length, image_count)
 * @param op Comparison operator (>=, <=, ==, exists, between)
 * @param value The benchmark threshold (ignored for "exists" operator)
 * @param message Display copy returned when the rule fails
 * @param ctaLabel Call-to-action label (e.g. "Edit description", "Add images")
 */
data class ListingQualityCriterion(
    val field: ListingQualityCriteriaField,
    val type: ListingQualityCriteriaType,
    val op: ListingQualityCriteriaOp,
    val value: Double = 0.0,
    val message: ListingQualityCriterionMessage,
    @SerializedName("cta_label") val ctaLabel: String? = null,
    @SerializedName("attribute_token") val attributeToken: String? = null,
)

/**
 * Display copy shown when a criterion fails.
 */
data class ListingQualityCriterionMessage(
    val title: String,
    val body: String,
)

data class ProductCriteriaSnapshot(
    val taxonomyTypeToken: Token<TokenType.TAXONOMY_TYPE>?,
    val descriptionPresent: Boolean,
    val descriptionLength: Int,
    val descriptionCaseRatio: Double,
    val titleLength: Int,
    val titleCaseRatio: Double,
    val productImageCount: Int,
    val totalImageCount: Int,
    val minImageResolution: Int,
    val medianImageResolution: Int,
    val heroImageResolution: Int,
    val attributeCount: Int,
    val attributeTokens: List<Token<TAXONOMY_ATTRIBUTE>>,
)
