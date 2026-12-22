package com.faire.pdp.producers

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver.DedicatedSectionAttributes
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.settings.Settings
import com.faire.taxonomy.EcoFriendlyAttributeMapper
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val INGREDIENTS_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>()
private val GENERIC_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>()

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class TaxonomyAttributeVisibilityResolverTest {
    private val settings = mockk<Settings>()

    @BeforeEach
    fun setUp() {
        every { settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf("ta-home-decor-hard-material")
        every { settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf("ta-fabric-apparel")
        every { settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) } returns "ta-lq-fabric"
        every { settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) } returns "ta-lq-material"
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns "ta-lq-dimensions"
        every { settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) } returns "ta-lq-weight"
        every { settings.get(INGREDIENTS_ATTRIBUTE_TOKEN) } returns INGREDIENTS_TOKEN
    }

    @Test
    fun `collects all dedicated PDP section attribute slugs and tokens`() {
        val dedicated = TaxonomyAttributeVisibilityResolver.dedicatedSectionAttributes(settings)

        with(dedicated) {
            assertThat(slugs).containsExactlyInAnyOrder(
                "ta-home-decor-hard-material",
                "ta-fabric-apparel",
                "ta-lq-fabric",
                "ta-lq-material",
                "ta-lq-dimensions",
                "ta-lq-weight",
                FoodAndBeverageAttributeSlugs.DIET.id,
                FoodAndBeverageAttributeSlugs.ALLERGENS.id,
                FoodAndBeverageAttributeSlugs.SHELF_LIFE.id,
                FoodAndBeverageAttributeSlugs.STORAGE.id,
                *EcoFriendlyAttributeMapper.ecoFriendlyAttributeSlugs.toTypedArray(),
            )
            assertThat(tokens).containsExactly(INGREDIENTS_TOKEN.id)
        }
    }

    @Test
    fun `omits blank LQ attribute slugs from dedicated section attributes`() {
        every { settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) } returns "   "
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) } returns ""

        val dedicated = TaxonomyAttributeVisibilityResolver.dedicatedSectionAttributes(settings)

        assertThat(dedicated.slugs).doesNotContain("", "   ")
    }

    @Test
    fun `matches dedicated section attributes by token or slug and ignores nulls`() {
        val dedicated = DedicatedSectionAttributes(
            slugs = setOf("ta-material"),
            tokens = setOf(INGREDIENTS_TOKEN.id),
        )

        with(dedicated) {
            assertThat(contains(ProductTaxonomyAttribute(token = INGREDIENTS_TOKEN.id, slug = "ta-other"))).isTrue()
            assertThat(contains(ProductTaxonomyAttribute(token = GENERIC_TOKEN.id, slug = "ta-material"))).isTrue()
            assertThat(contains(ProductTaxonomyAttribute(token = GENERIC_TOKEN.id, slug = "ta-color"))).isFalse()
            assertThat(contains(ProductTaxonomyAttribute())).isFalse()
            assertThat(contains(null)).isFalse()
        }
    }

    @Test
    fun `resolves displayOnProductPage preferring the taxonomy attribute map over embedded value`() {
        val hiddenEmbedded = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(
                token = GENERIC_TOKEN.id,
                slug = "ta-color",
                displayOnProductPage = false,
            ),
        )
        val shownEmbedded = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(
                token = GENERIC_TOKEN.id,
                slug = "ta-color",
                displayOnProductPage = true,
            ),
        )
        val nullEmbedded = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(token = GENERIC_TOKEN.id, slug = "ta-color"),
        )

        assertThat(TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(hiddenEmbedded)).isFalse()
        assertThat(TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(shownEmbedded)).isTrue()
        assertThat(TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(nullEmbedded)).isFalse()
        assertThat(
            TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(
                attributeValues = hiddenEmbedded,
                taxonomyAttributes = mapOf(
                    GENERIC_TOKEN to TaxonomyAttribute(
                        token = GENERIC_TOKEN.id,
                        displayOnProductPage = true,
                    ),
                ),
            ),
        ).isTrue()
        assertThat(
            TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(
                attributeValues = shownEmbedded,
                taxonomyAttributes = mapOf(
                    GENERIC_TOKEN to TaxonomyAttribute(
                        token = GENERIC_TOKEN.id,
                        displayOnProductPage = false,
                    ),
                ),
            ),
        ).isFalse()
        assertThat(
            TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(
                attributeValues = shownEmbedded,
                taxonomyAttributes = mapOf(
                    GENERIC_TOKEN to TaxonomyAttribute(
                        token = GENERIC_TOKEN.id,
                        displayOnProductPage = null,
                    ),
                ),
            ),
        ).isTrue()
        assertThat(
            TaxonomyAttributeVisibilityResolver.shouldDisplayOnProductPage(ProductTaxonomyAttributeValues()),
        ).isFalse()
    }
}
