package com.faire.catalogs.product_listing_quality.criteria_config

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaConfigAdapter
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaField
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaOp
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaType
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityCriteriaConfigAdapterTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var adapter: ListingQualityCriteriaConfigAdapter

    @BeforeEach
    fun clearCache() {
        adapter.clearCache()
    }

    @Test
    fun `returns null when config file does not exist`() {
        val config = adapter.getConfig()
        assertThat(config).isNull()
    }

    @Test
    fun `returns null when config is invalid JSON`() {
        s3Client.put(
            adapter.getBucketName(),
            ListingQualityCriteriaConfigAdapter.CONFIG_FILE_NAME,
            "not valid json {{{",
        )

        val config = adapter.getConfig()
        assertThat(config).isNull()

        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Failed to parse Listing Quality criteria config from S3")
    }

    @Test
    fun `parses valid config and returns taxonomy by token`() {
        val configJson = """
            {
              "generated_at": "2026-02-25T16:00:00Z",
              "taxonomy": {
                "tt_candle": {
                  "name": "Candle",
                  "criteria": [
                    {
                      "field": "image",
                      "type": "total_image_count",
                      "op": ">=",
                      "value": 5,
                      "cta_label": "Add images",
                      "message": {
                        "title": "Add more images",
                        "body": "Top products typically have at least 5 images."
                      }
                    },
                    {
                      "field": "description",
                      "type": "description_length",
                      "op": ">=",
                      "value": 250,
                      "cta_label": "Edit description",
                      "message": {
                        "title": "Expand your description",
                        "body": "Aim for 250+ characters with key details buyers look for."
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        s3Client.put(
            adapter.getBucketName(),
            ListingQualityCriteriaConfigAdapter.CONFIG_FILE_NAME,
            configJson,
        )

        val config = adapter.getConfig()
        assertThat(config).isNotNull()
        assertThat(config!!.generatedAt).isEqualTo(DateTime(2026, 2, 25, 16, 0, 0, UTC))
        assertThat(config.taxonomy).containsKey("tt_candle")

        val taxonomy = adapter.getTaxonomy("tt_candle".toToken<TAXONOMY_TYPE>())
        assertThat(taxonomy).isNotNull()
        assertThat(taxonomy!!.name).isEqualTo("Candle")
        assertThat(taxonomy.criteria).hasSize(2)

        val imagesCriterion = taxonomy.criteria[0]
        assertThat(imagesCriterion.field).isEqualTo(ListingQualityCriteriaField.IMAGE)
        assertThat(imagesCriterion.type).isEqualTo(ListingQualityCriteriaType.TOTAL_IMAGE_COUNT)
        assertThat(imagesCriterion.op).isEqualTo(ListingQualityCriteriaOp.GREATER_OR_EQUAL)
        assertThat(imagesCriterion.value).isEqualTo(5.0)
        assertThat(imagesCriterion.message.title).isEqualTo("Add more images")
        assertThat(imagesCriterion.ctaLabel).isEqualTo("Add images")

        val descCriterion = taxonomy.criteria[1]
        assertThat(descCriterion.field).isEqualTo(ListingQualityCriteriaField.DESCRIPTION)
        assertThat(descCriterion.type).isEqualTo(ListingQualityCriteriaType.DESCRIPTION_LENGTH)
        assertThat(descCriterion.ctaLabel).isEqualTo("Edit description")
        assertThat(descCriterion.value).isEqualTo(250.0)
    }

    @Test
    fun `getTaxonomy returns null for unknown taxonomy token`() {
        val configJson = """
            {
              "generated_at": "2026-02-25T16:00:00Z",
              "taxonomy": {
                "tt_candle": { "name": "Candle", "criteria": [] }
              }
            }
        """.trimIndent()

        s3Client.put(
            adapter.getBucketName(),
            ListingQualityCriteriaConfigAdapter.CONFIG_FILE_NAME,
            configJson,
        )

        val taxonomy = adapter.getTaxonomy("tt_unknown".toToken<TAXONOMY_TYPE>())
        assertThat(taxonomy).isNull()
    }
}
