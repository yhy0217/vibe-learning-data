package com.faire.catalogs.product_listing_quality.criteria_config

import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaConfig
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaField
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaOp
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaType
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.gson.adapters.DateTimeTypeAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListingQualityCriteriaConfigParsingTest {

    private val gson: Gson = GsonBuilder()
        .registerTypeAdapter(DateTime::class.java, DateTimeTypeAdapter())
        .create()

    @Test
    fun `parses full criteria config fixture`() {
        val json = javaClass.getResource("/lq_criteria_config_full.json")!!
            .readText()

        val config = gson.fromJson(json, ListingQualityCriteriaConfig::class.java)

        assertThat(config).isNotNull()
        assertThat(config.generatedAt).isEqualTo(DateTime(2026, 2, 26, 19, 15, 0, UTC))
        assertThat(config.taxonomy).containsKey("tt_4net6j99de")

        val taxonomy = config.taxonomy.getValue("tt_4net6j99de")
        assertThat(taxonomy.name).isEqualTo("Jar Candles & Filled Candle")
        assertThat(taxonomy.criteria).hasSize(14)

        // Spot-check a few criteria
        val descLength = taxonomy.criteria[0]
        assertThat(descLength.field).isEqualTo(ListingQualityCriteriaField.DESCRIPTION)
        assertThat(descLength.type).isEqualTo(ListingQualityCriteriaType.DESCRIPTION_LENGTH)
        assertThat(descLength.op).isEqualTo(ListingQualityCriteriaOp.GREATER_OR_EQUAL)
        assertThat(descLength.value).isEqualTo(250.0)
        assertThat(descLength.message.body).isEqualTo(
            "Top products typically have 250+ characters with key details buyers look for.",
        )

        val productImageCount = taxonomy.criteria[6]
        assertThat(productImageCount.type).isEqualTo(ListingQualityCriteriaType.PRODUCT_IMAGE_COUNT)
        assertThat(productImageCount.message.body).isEqualTo("Top products typically have at least 5 images.")

        val materialAttr = taxonomy.criteria[12]
        assertThat(materialAttr.type).isEqualTo(ListingQualityCriteriaType.ATTRIBUTE_EXISTS)
        assertThat(materialAttr.attributeToken).isEqualTo("ta_cvbwp5ebjk")
        assertThat(materialAttr.ctaLabel).isEqualTo("Set material attribute")
    }

    @Test
    fun `taxonomy lookup by token id works`() {
        val json = javaClass.getResource("/lq_criteria_config_full.json")!!
            .readText()
        val config = gson.fromJson(json, ListingQualityCriteriaConfig::class.java)

        val taxonomy = config.taxonomy.getValue("tt_4net6j99de".toToken<TAXONOMY_TYPE>().id)
        assertThat(taxonomy.name).isEqualTo("Jar Candles & Filled Candle")
    }
}
