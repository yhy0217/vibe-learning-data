package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.taxonomy.ProductTaxonomyAttributeValuesWithStringIdentifiers
import com.faire.localization.LocalizableStringIdentifier
import com.faire.pdp.producers.TaxonomyAttributeVisibilityResolver.DedicatedSectionAttributes
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.RetailerAssistantProduct.ProductAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.ProductMetafield
import com.faire.taxonomy.TaxonomyAttributeRelevance
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductAttributeFormatterTest {
    @Test
    fun `formats values by attribute type and sorts attributes by name`() {
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = "ta_material",
                    name = "Material",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(
                        ProductTaxonomyAttributeValue(value_ = "Cotton"),
                        ProductTaxonomyAttributeValue(value_ = "Cotton"),
                        ProductTaxonomyAttributeValue(value_ = "Linen"),
                    ),
                ),
                attribute(
                    token = "ta_volume",
                    name = "Volume",
                    type = TaxonomyAttributeType.DECIMAL,
                    values = listOf(
                        ProductTaxonomyAttributeValue(intValue = 1250),
                    ),
                    numberOfFractionalDigits = 2,
                ),
                attribute(
                    token = "ta_recycled",
                    name = "Recycled content",
                    type = TaxonomyAttributeType.PERCENTAGE,
                    values = listOf(
                        ProductTaxonomyAttributeValue(intValue = 4550),
                    ),
                ),
                attribute(
                    token = "ta_count",
                    name = "Count",
                    type = TaxonomyAttributeType.INTEGER,
                    values = listOf(
                        ProductTaxonomyAttributeValue(intValue = 4),
                    ),
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Count", values = listOf("4")),
            ProductAttribute(name = "Material", values = listOf("Cotton", "Linen")),
            ProductAttribute(name = "Recycled content", values = listOf("45.5%")),
            ProductAttribute(name = "Volume", values = listOf("12.5")),
        )
    }

    @Test
    fun `reads string values the way the product page does`() {
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = "ta_fabric",
                    name = "Fabric",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(
                        ProductTaxonomyAttributeValue(value_ = "Wool", strValue = "Brand wool"),
                        ProductTaxonomyAttributeValue(value_ = "Cotton"),
                        ProductTaxonomyAttributeValue(strValue = "Free text"),
                        ProductTaxonomyAttributeValue(value_ = "Linen"),
                    ),
                ),
                attribute(
                    token = "ta_care",
                    name = "Care",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(
                        ProductTaxonomyAttributeValue(strValue = "Hand wash"),
                        ProductTaxonomyAttributeValue(strValue = "Dry clean"),
                    ),
                ),
                attribute(
                    token = "ta_style",
                    name = "Style",
                    type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Free text")),
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Hand wash")),
            ProductAttribute(name = "Fabric", values = listOf("Cotton", "Linen", "Wool")),
        )
    }

    @Test
    fun `applies string value translations`() {
        val stringIdentifier = LocalizableStringIdentifier(UUID.randomUUID())

        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = "ta_care",
                    name = "Care",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Hand wash")),
                    strValueStringIdentifiers = listOf(stringIdentifier),
                ),
            ),
            strValueTranslations = mapOf(stringIdentifier to "Lavage à la main"),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
        )

        assertThat(result).containsExactly(ProductAttribute(name = "Care", values = listOf("Lavage à la main")))
    }

    @Test
    fun `skips excluded, unnamed, and empty attributes`() {
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = "ta_excluded",
                    name = "Language",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(
                        ProductTaxonomyAttributeValue(strValue = "English"),
                    ),
                ),
                attribute(
                    token = "ta_unnamed",
                    name = " ",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(
                        ProductTaxonomyAttributeValue(strValue = "Value"),
                    ),
                ),
                attribute(
                    token = "ta_blank",
                    name = "Notes",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(
                        ProductTaxonomyAttributeValue(strValue = " "),
                    ),
                ),
                attribute(
                    token = "ta_no_digits",
                    name = "Weight",
                    type = TaxonomyAttributeType.DECIMAL,
                    values = listOf(
                        ProductTaxonomyAttributeValue(intValue = 10),
                    ),
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf("ta_excluded"),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `excludes generic Details attributes unless displayOnProductPage is true`() {
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-visible-color",
                    name = "Color",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Blue")),
                    displayOnProductPage = true,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-internal-ranking-tag",
                    name = "Internal ranking tag",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Hidden")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-unset-visibility",
                    name = "Unset visibility",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Unknown")),
                    displayOnProductPage = null,
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Color", values = listOf("Blue")),
        )
    }

    @Test
    fun `preserves dedicated PDP section attributes regardless of displayOnProductPage`() {
        val ingredientsToken = Token.generate<TAXONOMY_ATTRIBUTE>().id
        val dedicatedSectionAttributes = DedicatedSectionAttributes(
            slugs = setOf(
                "ta-home-decor-hard-material",
                "ta-fabric-apparel",
                "ta-lq-material",
                "ta-lq-fabric",
                "ta-lq-dimensions",
                "ta-lq-weight",
                "ta-diet",
                "ta-allergens",
                "ta-shelf-life",
                "ta-storage",
                "ta-product-materials-eco-friendly",
            ),
            tokens = setOf(ingredientsToken),
        )

        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-home-decor-hard-material",
                    name = "Material",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Stoneware")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-fabric-apparel",
                    name = "Fabric",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Linen")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-lq-material",
                    name = "LQ Material",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Solid oak")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-lq-fabric",
                    name = "LQ Fabric",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "100% organic cotton")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = ingredientsToken,
                    slug = "ta-ingredients",
                    name = "Ingredients",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Shea butter")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-diet",
                    name = "Diet",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Vegan")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-allergens",
                    name = "Allergens",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Nut-free")),
                    displayOnProductPage = null,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-shelf-life",
                    name = "Shelf life",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "12 months")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-storage",
                    name = "Storage",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Keep refrigerated")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-product-materials-eco-friendly",
                    name = "Eco-friendly materials",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Recycled")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-lq-dimensions",
                    name = "Dimensions",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "4 x 4 x 6 in")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-lq-weight",
                    name = "Weight",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "12 oz")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-hidden-generic",
                    name = "Hidden generic",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Should not appear")),
                    displayOnProductPage = false,
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = dedicatedSectionAttributes,
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Allergens", values = listOf("Nut-free")),
            ProductAttribute(name = "Diet", values = listOf("Vegan")),
            ProductAttribute(name = "Dimensions", values = listOf("4 x 4 x 6 in")),
            ProductAttribute(name = "Eco-friendly materials", values = listOf("Recycled")),
            ProductAttribute(name = "Fabric", values = listOf("Linen")),
            ProductAttribute(name = "Ingredients", values = listOf("Shea butter")),
            ProductAttribute(name = "LQ Fabric", values = listOf("100% organic cotton")),
            ProductAttribute(name = "LQ Material", values = listOf("Solid oak")),
            ProductAttribute(name = "Material", values = listOf("Stoneware")),
            ProductAttribute(name = "Shelf life", values = listOf("12 months")),
            ProductAttribute(name = "Storage", values = listOf("Keep refrigerated")),
            ProductAttribute(name = "Weight", values = listOf("12 oz")),
        )
    }

    @Test
    fun `skips dedicated LQ attributes with whitespace-only values and entries with null attribute`() {
        val dedicatedSectionAttributes = DedicatedSectionAttributes(
            slugs = setOf("ta-lq-material", "ta-lq-dimensions", "ta-lq-weight"),
        )
        val nullAttributeEntry = ProductTaxonomyAttributeValuesWithStringIdentifiers(
            attributeValues = ProductTaxonomyAttributeValues(
                attribute = null,
                values = listOf(ProductTaxonomyAttributeValue(strValue = "Ignored")),
            ),
            strValueStringIdentifiers = listOf(null),
            numberOfFractionalDigits = null,
        )
        val blankMaterial = attribute(
            token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
            slug = "ta-lq-material",
            name = "Material",
            type = TaxonomyAttributeType.TEXT,
            values = listOf(ProductTaxonomyAttributeValue(strValue = "   ")),
            displayOnProductPage = false,
        )
        val blankDimensions = attribute(
            token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
            slug = "ta-lq-dimensions",
            name = "Dimensions",
            type = TaxonomyAttributeType.TEXT,
            values = listOf(ProductTaxonomyAttributeValue(strValue = "   ")),
            displayOnProductPage = false,
        )
        val populatedWeight = attribute(
            token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
            slug = "ta-lq-weight",
            name = "Weight",
            type = TaxonomyAttributeType.TEXT,
            values = listOf(ProductTaxonomyAttributeValue(strValue = "2.5 lb")),
            displayOnProductPage = false,
        )

        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                nullAttributeEntry,
                blankMaterial,
                blankDimensions,
                populatedWeight,
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = dedicatedSectionAttributes,
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Weight", values = listOf("2.5 lb")),
        )
        assertThat(
            RetailerAssistantProductAttributeFormatter.isIncluded(
                attributeValues = blankMaterial,
                excludedAttributeTokens = setOf(),
                dedicatedSectionAttributes = dedicatedSectionAttributes,
            ),
        ).isTrue()
        assertThat(
            RetailerAssistantProductAttributeFormatter.isIncluded(
                attributeValues = blankDimensions,
                excludedAttributeTokens = setOf(),
                dedicatedSectionAttributes = dedicatedSectionAttributes,
            ),
        ).isTrue()
        assertThat(
            RetailerAssistantProductAttributeFormatter.isIncluded(
                attributeValues = nullAttributeEntry,
                excludedAttributeTokens = setOf(),
                dedicatedSectionAttributes = dedicatedSectionAttributes,
            ),
        ).isFalse()
    }

    @Test
    fun `still excludes explicitly excluded tokens even if they match a dedicated section slug`() {
        val candleMaterialToken = Token.generate<TAXONOMY_ATTRIBUTE>().id
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = candleMaterialToken,
                    slug = "ta-material-candle",
                    name = "Candle material",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Soy wax")),
                    displayOnProductPage = true,
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(candleMaterialToken),
            dedicatedSectionAttributes = DedicatedSectionAttributes(slugs = setOf("ta-material-candle")),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `merges non-blank metafields sorted by name and skips blank metafields`() {
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-color",
                    name = "Color",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_SINGLE,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Blue")),
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
            metafields = listOf(
                metafield(name = "Country of origin", value = "Italy"),
                metafield(name = "Care", value = "Hand wash"),
                metafield(name = "  ", value = "Ignored"),
                metafield(name = "Blank value", value = "   "),
            ),
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Hand wash")),
            ProductAttribute(name = "Color", values = listOf("Blue")),
            ProductAttribute(name = "Country of origin", values = listOf("Italy")),
        )
    }

    @Test
    fun `applies MaterialMetafieldFilter against non-blank non-excluded material and fabric attributes`() {
        val materialSlug = "ta-home-decor-hard-material"
        val candleMaterialToken = Token.generate<TAXONOMY_ATTRIBUTE>().id
        val config = RetailerAssistantProductAttributeFormatter.MaterialFilterConfig(
            lqMaterialsSlugs = setOf("ta-lq-material", "ta-lq-fabric"),
            structuredMaterialsSlugs = setOf(materialSlug),
            excludedStructuredAttributeTokens = setOf(candleMaterialToken),
        )

        val droppedWhenMaterialsPresent = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = materialSlug,
                    name = "Jewelry Material",
                    type = TaxonomyAttributeType.CONSTRAINED_STRING_MULTI,
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Gold Coated Brass")),
                    displayOnProductPage = false,
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(candleMaterialToken),
            dedicatedSectionAttributes = DedicatedSectionAttributes(slugs = setOf(materialSlug)),
            metafields = listOf(
                metafield(name = "Material", value = "Gold Vermeil"),
                metafield(name = " fabric ", value = "Cotton"),
                metafield(name = "Care", value = "Wipe clean"),
            ),
            materialFilterConfig = config,
        )

        assertThat(droppedWhenMaterialsPresent).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Wipe clean")),
            ProductAttribute(name = "Jewelry Material", values = listOf("Gold Coated Brass")),
        )

        val keptWhenBlankOrExcluded = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = candleMaterialToken,
                    slug = materialSlug,
                    name = "Material",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Soy wax")),
                    displayOnProductPage = false,
                ),
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-lq-material",
                    name = "LQ Material",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "  ")),
                    displayOnProductPage = false,
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(candleMaterialToken),
            dedicatedSectionAttributes = DedicatedSectionAttributes(slugs = setOf(materialSlug, "ta-lq-material")),
            metafields = listOf(
                metafield(name = "Material", value = "Beeswax"),
                metafield(name = "Fabric", value = "Cotton"),
            ),
            materialFilterConfig = config,
        )

        assertThat(keptWhenBlankOrExcluded).containsExactly(
            ProductAttribute(name = "Fabric", values = listOf("Cotton")),
            ProductAttribute(name = "Material", values = listOf("Beeswax")),
        )
    }

    @Test
    fun `applies MeasurementMetafieldFilter against option measurements`() {
        val metafields = listOf(
            metafield(name = "Item weight", value = "2 lb"),
            metafield(name = "Package width", value = "10 in"),
            metafield(name = "Care", value = "Hand wash"),
        )

        val filtered = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
            metafields = metafields,
            optionMeasurements = listOf(
                Measurements(massUnit = MassUnit.POUNDS, weight = 2.0),
                Measurements(distanceUnit = DistanceUnit.INCHES, width = 10.0),
            ),
        )
        assertThat(filtered).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Hand wash")),
        )

        val keptWithoutUnit = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
            metafields = metafields,
            optionMeasurements = listOf(Measurements(weight = 2.0)),
        )
        assertThat(keptWithoutUnit).containsExactly(
            ProductAttribute(name = "Care", values = listOf("Hand wash")),
            ProductAttribute(name = "Item weight", values = listOf("2 lb")),
            ProductAttribute(name = "Package width", values = listOf("10 in")),
        )
    }

    @Test
    fun `dedups metafields against unlocalized English BRAND_TAG names case-insensitively and trimmed`() {
        val result = RetailerAssistantProductAttributeFormatter.format(
            attributeValues = listOf(
                attribute(
                    token = Token.generate<TAXONOMY_ATTRIBUTE>().id,
                    slug = "ta-care",
                    name = "Entretien",
                    englishAttributeName = "Care",
                    type = TaxonomyAttributeType.TEXT,
                    values = listOf(ProductTaxonomyAttributeValue(strValue = "Lavage à la main")),
                ),
            ),
            strValueTranslations = mapOf(),
            excludedAttributeTokens = setOf(),
            dedicatedSectionAttributes = DedicatedSectionAttributes(),
            metafields = listOf(
                metafield(name = " care ", value = "Machine wash"),
                metafield(name = "Scent", value = "Lavender"),
            ),
        )

        assertThat(result).containsExactly(
            ProductAttribute(name = "Entretien", values = listOf("Lavage à la main")),
            ProductAttribute(name = "Scent", values = listOf("Lavender")),
        )
    }

    private fun metafield(
        name: String,
        value: String,
    ): ProductMetafield = ProductMetafield(
        productToken = Token.generate<PRODUCT>(),
        name = name,
        value = value,
        relevance = TaxonomyAttributeRelevance.MEDIUM,
        modelVersion = null,
    )

    private fun attribute(
        token: String,
        name: String,
        type: TaxonomyAttributeType,
        values: List<ProductTaxonomyAttributeValue>,
        slug: String? = null,
        displayOnProductPage: Boolean? = true,
        numberOfFractionalDigits: Int? = null,
        strValueStringIdentifiers: List<LocalizableStringIdentifier?> = values.map { null },
        englishAttributeName: String? = name,
    ): ProductTaxonomyAttributeValuesWithStringIdentifiers {
        return ProductTaxonomyAttributeValuesWithStringIdentifiers(
            attributeValues = ProductTaxonomyAttributeValues(
                attribute = ProductTaxonomyAttribute(
                    token = token,
                    slug = slug,
                    name = name,
                    type = type,
                    displayOnProductPage = displayOnProductPage,
                ),
                values = values,
            ),
            strValueStringIdentifiers = strValueStringIdentifiers,
            numberOfFractionalDigits = numberOfFractionalDigits,
            englishAttributeName = englishAttributeName,
        )
    }
}
