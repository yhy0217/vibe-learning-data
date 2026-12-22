package com.faire.layout

import com.faire.common.Slug
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttributeType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutProductAttributeFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var layoutProductAttributeFetcher: LayoutProductAttributeFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `getting attribute and value pairs works`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.createProductForBrand(brand.token)
        val product2 = testSetupHelper.createProductForBrand(brand.token)
        val product3 = testSetupHelper.createProductForBrand(brand.token)
        val product4 = testSetupHelper.createProductForBrand(brand.token)
        val product5 = testSetupHelper.createProductForBrand(brand.token)

        val attribute = testSetupHelper.createTaxonomyAttribute("Fur")
        val value1 = testSetupHelper.createTaxonomyAttributeValue(value = "Brown", attributeName = "Fur")
        val value2 = testSetupHelper.createTaxonomyAttributeValue(value = "Silver", attributeName = "Fur")
        val deletedValue = testSetupHelper.createTaxonomyAttributeValue(value = "Short", attributeName = "Fur", deleted = true)
        val value3 = testSetupHelper.createTaxonomyAttributeValue(value = "Snow", attributeName = "Fur")

        val attribute2 = testSetupHelper.createTaxonomyAttribute("Glitter")
        val value21 = testSetupHelper.createTaxonomyAttributeValue(value = "Yes", attributeName = "Glitter")
        val value22 = testSetupHelper.createTaxonomyAttributeValue(value = "No", attributeName = "Glitter")

        val nonFilterableAttribute = testSetupHelper.createTaxonomyAttribute("Volume", isFilterable = false)
        val nonFilterableValue = testSetupHelper.createTaxonomyAttributeValue(value = "Loud", attributeName = "Volume")

        // Percentage attributes are non-filterable
        val percentageAttribute = testSetupHelper.createTaxonomyAttribute(
            "Opacity",
            isFilterable = false,
            type = TaxonomyAttributeType.PERCENTAGE,
        )

        // String attributes are non-filterable
        val stringAttribute = testSetupHelper.createTaxonomyAttribute(
            "Ingredients",
            isFilterable = false,
            type = TaxonomyAttributeType.TEXT,
        )

        val deletedAttribute = testSetupHelper.createTaxonomyAttribute("Nose Color", deleted = true)
        val deletedAttributeValue = testSetupHelper.createTaxonomyAttributeValue(value = "Brick Red", attributeName = "Nose Color")

        // Link products to taxonomy attribute values using the layout service's pattern
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product1.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute.token,
            taxonomyAttributeValueToken = value1.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product1.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute.token,
            taxonomyAttributeValueToken = deletedValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
            deleted = true,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product1.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute2.token,
            taxonomyAttributeValueToken = value22.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product1.token,
            brandToken = brand.token,
            taxonomyAttributeToken = nonFilterableAttribute.token,
            taxonomyAttributeValueToken = nonFilterableValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product1.token,
            brandToken = brand.token,
            taxonomyAttributeToken = percentageAttribute.token,
            intValue = 30_00L,
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product2.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute.token,
            taxonomyAttributeValueToken = value2.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product2.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute.token,
            taxonomyAttributeValueToken = value3.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product2.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute2.token,
            taxonomyAttributeValueToken = value21.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product3.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attribute2.token,
            taxonomyAttributeValueToken = value21.token,
            source = ProductAttributeValueSource.BRAND_TAG,
            deleted = true, // Simulating unlinking
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product3.token,
            brandToken = brand.token,
            taxonomyAttributeToken = deletedAttribute.token,
            taxonomyAttributeValueToken = deletedAttributeValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product3.token,
            brandToken = brand.token,
            taxonomyAttributeToken = percentageAttribute.token,
            intValue = 30_00L,
            source = ProductAttributeValueSource.BRAND_TAG,
            deleted = true, // Simulating unlinking
        )

        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product4.token,
            brandToken = brand.token,
            taxonomyAttributeToken = deletedAttribute.token,
            taxonomyAttributeValueToken = deletedAttributeValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product4.token,
            brandToken = brand.token,
            taxonomyAttributeToken = stringAttribute.token,
            strValue = "Flour, eggs, and sugar",
            source = ProductAttributeValueSource.BRAND_TAG,
        )

        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product5.token,
            brandToken = brand.token,
            taxonomyAttributeToken = deletedAttribute.token,
            taxonomyAttributeValueToken = deletedAttributeValue.token,
            source = ProductAttributeValueSource.BRAND_TAG,
        )
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product5.token,
            brandToken = brand.token,
            taxonomyAttributeToken = stringAttribute.token,
            strValue = "Grain, nuts and baking products.",
            source = ProductAttributeValueSource.BRAND_TAG,
            deleted = true, // Simulating unlinking
        )

        val resultSlugs = layoutProductAttributeFetcher.getAttributeSlugPairsForTokens(
            setOf(product1.token, product2.token, product3.token, product4.token, product5.token),
        )
        assertThat(resultSlugs).hasSize(2)
        assertThat(resultSlugs.getValue(product1.token))
            .containsExactlyInAnyOrder(
                Pair(
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE, "ta-fur"),
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE_VALUE, "tv-fur-brown"),
                ),
                Pair(
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE, "ta-glitter"),
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE_VALUE, "tv-glitter-no"),
                ),
            )
        assertThat(resultSlugs.getValue(product2.token))
            .containsExactlyInAnyOrder(
                Pair(
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE, "ta-fur"),
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE_VALUE, "tv-fur-silver"),
                ),
                Pair(
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE, "ta-fur"),
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE_VALUE, "tv-fur-snow"),
                ),
                Pair(
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE, "ta-glitter"),
                    Slug.of(TokenType.TAXONOMY_ATTRIBUTE_VALUE, "tv-glitter-yes"),
                ),
            )
        assertThat(resultSlugs[product3.token]).isNull()
        assertThat(resultSlugs[product4.token]).isNull()
        assertThat(resultSlugs[product5.token]).isNull()
    }
}
