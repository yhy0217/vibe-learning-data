package com.faire.catalogs.product_listing_quality.criteria_score

import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaConfigAdapter
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaField
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaOp
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaType
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriterion
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriterionMessage
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshot
import com.faire.catalogs.product_listing_quality.service.criteria_config.TaxonomyCriteria
import com.faire.catalogs.product_listing_quality.service.criteria_score.ListingQualityCriteriaScorer
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductListingQualityIssueType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityCriteriaScorerTest {

    private val criteriaConfigAdapter = mockk<ListingQualityCriteriaConfigAdapter>()
    private lateinit var scorer: ListingQualityCriteriaScorer

    private val taxonomyTypeToken = "tt_4net6j99de".toToken<TAXONOMY_TYPE>()
    private val productToken = "p_test123".toToken<PRODUCT>()
    private val productToken2 = "p_test456".toToken<PRODUCT>()
    private val productToken3 = "p_test789".toToken<PRODUCT>()
    private val materialAttrToken = "ta_cvbwp5ebjk".toToken<TAXONOMY_ATTRIBUTE>()
    private val scentAttrToken = "ta_gd93rcf3fc".toToken<TAXONOMY_ATTRIBUTE>()

    @BeforeEach
    fun setup() {
        scorer = ListingQualityCriteriaScorer(criteriaConfigAdapter)
        every { criteriaConfigAdapter.getTaxonomy(taxonomyTypeToken) } returns JAR_CANDLES_TAXONOMY
    }

    @Test
    fun `returns null when snapshot has no taxonomyTypeToken`() {
        val snapshot = buildSnapshot(taxonomyTypeToken = null)
        assertThat(scorer.score(productToken, snapshot)).isNull()
    }

    @Test
    fun `returns null when taxonomy not found for token`() {
        val unknownToken = "tt_unknown".toToken<TAXONOMY_TYPE>()
        every { criteriaConfigAdapter.getTaxonomy(unknownToken) } returns null
        val snapshot = buildSnapshot(taxonomyTypeToken = unknownToken)
        assertThat(scorer.score(productToken, snapshot)).isNull()
    }

    @Test
    fun `returns correct product token in result`() {
        val metrics = scorer.score(productToken, buildPerfectSnapshot())!!.productCriteriaMetrics!!
        assertThat(metrics.productToken).isEqualTo(productToken.toString())
    }

    @Test
    fun `can handle null product token`() {
        val metrics = scorer.score(null, buildPerfectSnapshot())!!.productCriteriaMetrics!!
        assertThat(metrics.productToken).isNull()
    }

    @Test
    fun `scores 10000bps when all criteria are met`() {
        val metrics = scorer.score(productToken, buildPerfectSnapshot())!!.productCriteriaMetrics!!
        assertThat(metrics.scoreBps).isEqualTo(10_000L)
        assertThat(metrics.criteria).allMatch { it.criteriaMet == true }
    }

    @Test
    fun `criteria count equals number of criteria in taxonomy`() {
        val metrics = scorer.score(productToken, buildPerfectSnapshot())!!.productCriteriaMetrics!!
        assertThat(metrics.criteria).hasSize(JAR_CANDLES_TAXONOMY.criteria.size)
    }

    @Test
    fun `score reflects partial criteria met`() {
        // only descriptionLength fails → 13/14 met
        val snapshot = buildPerfectSnapshot().copy(descriptionLength = 10)
        val metrics = scorer.score(productToken, snapshot)!!.productCriteriaMetrics!!
        assertThat(metrics.criteria.count { it.criteriaMet == true }).isEqualTo(13)
        assertThat(metrics.criteria).hasSize(14)
        assertThat(metrics.scoreBps).isEqualTo(9285L) // (13 * 10_000) / 14 = 9285
    }

    @Test
    fun `criterion fails when description_length is below threshold`() {
        val snapshot = buildPerfectSnapshot().copy(descriptionLength = 249)
        val criteria = scorer.score(productToken, snapshot)!!.productCriteriaMetrics!!.criteria
        val descLengthCriterion = criteria.first { it.issueType == ProductListingQualityIssueType.DESCRIPTION_LENGTH }
        assertThat(descLengthCriterion.criteriaMet).isFalse()
    }

    @Test
    fun `criterion passes at exact threshold boundary`() {
        val snapshot = buildPerfectSnapshot().copy(descriptionLength = 250)
        val criteria = scorer.score(productToken, snapshot)!!.productCriteriaMetrics!!.criteria
        val descLengthCriterion = criteria.first { it.issueType == ProductListingQualityIssueType.DESCRIPTION_LENGTH }
        assertThat(descLengthCriterion.criteriaMet).isTrue()
    }

    @Test
    fun `case_ratio lower and upper bounds evaluated independently`() {
        // caseRatio 0.0 → fails >= 0.1 (lower bound), passes <= 0.9 (upper bound)
        val snapshot = buildPerfectSnapshot().copy(descriptionCaseRatio = 0.0)
        val criteria = scorer.score(productToken, snapshot)!!.productCriteriaMetrics!!.criteria
        val lowerBound = criteria.first { it.message?.title == "Too much lowercase" }
        val upperBound = criteria.first { it.message?.title == "Too much uppercase" }
        assertThat(lowerBound.criteriaMet).isFalse()
        assertThat(upperBound.criteriaMet).isTrue()
    }

    @Test
    fun `attribute_exists met only when matching token present`() {
        val snapshot = buildPerfectSnapshot().copy(attributeTokens = listOf(materialAttrToken))
        val criteria = scorer.score(productToken, snapshot)!!.productCriteriaMetrics!!.criteria
        val materialCriterion = criteria.first { it.message?.title == "Material attribute not set" }
        val scentCriterion = criteria.first { it.message?.title == "Scent attribute not set" }
        assertThat(materialCriterion.criteriaMet).isTrue()
        assertThat(scentCriterion.criteriaMet).isFalse()
    }

    // scoreBrand tests

    @Test
    fun `scoreBrand returns zero scoreBps when map is empty`() {
        val result = scorer.scoreBrand(mapOf())
        assertThat(result.scoreBps).isEqualTo(0L)
        assertThat(result.improvableProductCount).isEqualTo(0L)
        assertThat(result.worstProductToken).isNull()
    }

    @Test
    fun `scoreBrand returns 10000bps when all products are perfect`() {
        val result = scorer.scoreBrand(
            mapOf(
                productToken to buildPerfectSnapshot(),
                productToken2 to buildPerfectSnapshot(),
            ),
        )
        assertThat(result.scoreBps).isEqualTo(10_000L)
        assertThat(result.improvableProductCount).isEqualTo(0L)
    }

    @Test
    fun `scoreBrand averages scores across products`() {
        // productToken: 13/14 met → 9285bps, productToken2: 14/14 met → 10000bps → avg = 9642
        val result = scorer.scoreBrand(
            mapOf(
                productToken to buildPerfectSnapshot().copy(descriptionLength = 10),
                productToken2 to buildPerfectSnapshot(),
            ),
        )
        assertThat(result.scoreBps).isEqualTo(9642L) // (9285 + 10_000) / 2
        assertThat(result.improvableProductCount).isEqualTo(1L)
    }

    @Test
    fun `scoreBrand worstProductToken is the lowest scoring product`() {
        // productToken: 13/14 → 9285bps, productToken2: 14/14 → 10000bps, productToken3: 12/14 → 8571bps
        val worstSnapshot = buildPerfectSnapshot().copy(descriptionLength = 10, titleLength = 10)
        val result = scorer.scoreBrand(
            mapOf(
                productToken to buildPerfectSnapshot().copy(descriptionLength = 10),
                productToken2 to buildPerfectSnapshot(),
                productToken3 to worstSnapshot,
            ),
        )
        assertThat(result.worstProductToken).isEqualTo(productToken3.toString())
    }

    @Test
    fun `scoreBrand excludes products with no taxonomyTypeToken`() {
        val result = scorer.scoreBrand(
            mapOf(
                productToken to buildPerfectSnapshot(),
                productToken2 to buildSnapshot(taxonomyTypeToken = null),
            ),
        )
        assertThat(result.scoreBps).isEqualTo(10_000L)
        assertThat(result.improvableProductCount).isEqualTo(0L)
    }

    @Test
    fun `scoreBrand improvableProductCount counts products scoring below 10000bps`() {
        val result = scorer.scoreBrand(
            mapOf(
                productToken to buildPerfectSnapshot().copy(descriptionLength = 10), // 9285bps
                productToken2 to buildPerfectSnapshot().copy(descriptionLength = 10), // 9285bps
                productToken3 to buildPerfectSnapshot(), // 10_000bps
            ),
        )
        assertThat(result.improvableProductCount).isEqualTo(2L)
    }

    private fun buildPerfectSnapshot(): ProductCriteriaSnapshot = buildSnapshot(
        taxonomyTypeToken = taxonomyTypeToken,
        descriptionLength = 300,
        descriptionCaseRatio = 0.5,
        titleLength = 50,
        titleCaseRatio = 0.5,
        productImageCount = 6,
        totalImageCount = 10,
        minImageResolution = 900,
        medianImageResolution = 1400,
        heroImageResolution = 1800,
        attributeCount = 5,
        attributeTokens = listOf(materialAttrToken, scentAttrToken),
    )

    private fun buildSnapshot(
        taxonomyTypeToken: Token<TAXONOMY_TYPE>? = null,
        descriptionPresent: Boolean = true,
        descriptionLength: Int = 0,
        descriptionCaseRatio: Double = 0.5,
        titleLength: Int = 0,
        titleCaseRatio: Double = 0.5,
        productImageCount: Int = 0,
        totalImageCount: Int = 0,
        minImageResolution: Int = 0,
        medianImageResolution: Int = 0,
        heroImageResolution: Int = 0,
        attributeCount: Int = 0,
        attributeTokens: List<Token<TAXONOMY_ATTRIBUTE>> = listOf(),
    ): ProductCriteriaSnapshot = ProductCriteriaSnapshot(
        taxonomyTypeToken = taxonomyTypeToken,
        descriptionPresent = descriptionPresent,
        descriptionLength = descriptionLength,
        descriptionCaseRatio = descriptionCaseRatio,
        titleLength = titleLength,
        titleCaseRatio = titleCaseRatio,
        productImageCount = productImageCount,
        totalImageCount = totalImageCount,
        minImageResolution = minImageResolution,
        medianImageResolution = medianImageResolution,
        heroImageResolution = heroImageResolution,
        attributeCount = attributeCount,
        attributeTokens = attributeTokens,
    )
}

private val JAR_CANDLES_TAXONOMY = TaxonomyCriteria(
    name = "Jar Candles & Filled Candle",
    criteria = listOf(
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.DESCRIPTION,
            type = ListingQualityCriteriaType.DESCRIPTION_LENGTH,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 250.0,
            message = ListingQualityCriterionMessage("Description too short", "Top products typically have 250+ characters with key details buyers look for."),
            ctaLabel = "Expand description",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.DESCRIPTION,
            type = ListingQualityCriteriaType.DESCRIPTION_CASE_RATIO,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 0.1,
            message = ListingQualityCriterionMessage("Too much lowercase", "Use more uppercase letters. All lowercase can hurt readability."),
            ctaLabel = "Fix capitalization",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.DESCRIPTION,
            type = ListingQualityCriteriaType.DESCRIPTION_CASE_RATIO,
            op = ListingQualityCriteriaOp.LESS_OR_EQUAL,
            value = 0.9,
            message = ListingQualityCriterionMessage("Too much uppercase", "Use more lowercase. All caps can hurt readability."),
            ctaLabel = "Fix capitalization",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.TITLE,
            type = ListingQualityCriteriaType.TITLE_LENGTH,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 40.0,
            message = ListingQualityCriterionMessage("Title too short", "Aim for 40+ characters to include key product details."),
            ctaLabel = "Expand title",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.TITLE,
            type = ListingQualityCriteriaType.TITLE_CASE_RATIO,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 0.1,
            message = ListingQualityCriterionMessage("Title: too much lowercase", "Use more uppercase in the title."),
            ctaLabel = "Fix title capitalization",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.TITLE,
            type = ListingQualityCriteriaType.TITLE_CASE_RATIO,
            op = ListingQualityCriteriaOp.LESS_OR_EQUAL,
            value = 0.9,
            message = ListingQualityCriterionMessage("Title: too much uppercase", "Use more lowercase in the title."),
            ctaLabel = "Fix title capitalization",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.IMAGE,
            type = ListingQualityCriteriaType.PRODUCT_IMAGE_COUNT,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 5.0,
            message = ListingQualityCriterionMessage("Add more product images", "Top products typically have at least 5 images."),
            ctaLabel = "Add product images",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.IMAGE,
            type = ListingQualityCriteriaType.TOTAL_IMAGE_COUNT,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 8.0,
            message = ListingQualityCriterionMessage("Add more images", "Top products have 8+ total images."),
            ctaLabel = "Add images",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.IMAGE,
            type = ListingQualityCriteriaType.MINIMUM_IMAGE_RESOLUTION,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 800.0,
            message = ListingQualityCriterionMessage("Low image resolution", "All images should be at least 800px on the shortest side."),
            ctaLabel = "Upload higher resolution images",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.IMAGE,
            type = ListingQualityCriteriaType.MEDIAN_IMAGE_RESOLUTION,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 1200.0,
            message = ListingQualityCriterionMessage("Image resolution could be higher", "Median resolution should be at least 1200px for best display."),
            ctaLabel = "Improve image quality",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.IMAGE,
            type = ListingQualityCriteriaType.HERO_IMAGE_RESOLUTION,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 1600.0,
            message = ListingQualityCriterionMessage("Hero image resolution", "Hero image should be at least 1600px for quality display."),
            ctaLabel = "Upload higher resolution hero image",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.ATTRIBUTES,
            type = ListingQualityCriteriaType.ATTRIBUTES_COUNT,
            op = ListingQualityCriteriaOp.GREATER_OR_EQUAL,
            value = 3.0,
            message = ListingQualityCriterionMessage("Add more attributes", "Add additional product attributes."),
            ctaLabel = "Add product attributes",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.ATTRIBUTES,
            type = ListingQualityCriteriaType.ATTRIBUTE_EXISTS,
            op = ListingQualityCriteriaOp.EXISTS,
            value = 0.0,
            message = ListingQualityCriterionMessage("Material attribute not set", "Add the material attribute for this product type."),
            ctaLabel = "Set material attribute",
            attributeToken = "ta_cvbwp5ebjk",
        ),
        ListingQualityCriterion(
            field = ListingQualityCriteriaField.ATTRIBUTES,
            type = ListingQualityCriteriaType.ATTRIBUTE_EXISTS,
            op = ListingQualityCriteriaOp.EXISTS,
            value = 0.0,
            message = ListingQualityCriterionMessage("Scent attribute not set", "Add the scent attribute for this product type."),
            ctaLabel = "Set scent attribute",
            attributeToken = "ta_gd93rcf3fc",
        ),
    ),
)
