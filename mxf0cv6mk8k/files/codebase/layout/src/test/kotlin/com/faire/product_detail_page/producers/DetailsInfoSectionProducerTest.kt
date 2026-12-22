package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.pdp.PdpSetting.FABRIC_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.PdpSetting.HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120
import com.faire.pdp.PdpSetting.LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_FABRIC_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_MATERIAL_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.LQ_PDP_WEIGHT_ATTRIBUTE_SLUG
import com.faire.pdp.PdpSetting.MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS
import com.faire.pdp.producers.CategoryInformationSectionBuilders.labeledFaireTextSubsection
import com.faire.pdp.producers.CategoryInformationSectionBuilders.sectionTitle
import com.faire.product.ApparelAttributeSlugs
import com.faire.product.FoodAndBeverageAttributeSlugs
import com.faire.proto.data.CategoryInformationSection
import com.faire.proto.data.CategoryInformationSubsection
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeType.INTEGER
import com.faire.proto.data.TaxonomyAttributeType.PERCENTAGE
import com.faire.proto.data.UserTranslatedString
import com.faire.settings.CoreProductListingQualitySettings.GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS
import com.faire.settings.Settings
import com.faire.settings.TaxonomySetting.PRODUCT_LANGUAGE_ATTRIBUTE_230307
import com.faire.taxonomy.ProductMetafield
import com.faire.taxonomy.ProductMetafields
import com.faire.taxonomy.TaxonomyAttributeRelevance
import com.faire.taxonomy.TaxonomyCoreSettings.INGREDIENTS_ATTRIBUTE_TOKEN
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val OPTION_TOKEN_1 = Token.generate<PRODUCT_OPTION>()
private val OPTION_TOKEN_2 = Token.generate<PRODUCT_OPTION>()
private val OPTION_TOKEN_3 = Token.generate<PRODUCT_OPTION>()
private val INGREDIENTS_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>()
private val PRODUCT_LANGUAGE_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>()
private val COLOR_TOKEN = Token.generate<TAXONOMY_ATTRIBUTE>()

private const val MATERIAL_SLUG = "ta-home-decor-hard-material"
private const val BRAND_FABRIC_SLUG = "ta-fabric-text-attribute-for-apparel"

private const val MADE_IN_LABEL = "pdp.details.made_in_label"
private const val SKU_LABEL = "pdp.details.sku_label"
private const val UPC_LABEL = "pdp.details.upc_label"
private const val EAN_LABEL = "pdp.details.ean_label"
private const val GTIN_LABEL = "pdp.details.gtin_label"
private const val MADE_IN_VALUE = "United States"

private const val SKU_VALUE = "ABC-123"
private const val UPC_GTIN = "012345678905"
private const val EAN_GTIN = "4006381333931"
private const val OTHER_GTIN = "1234567"

@TagProductArea(ProductArea.PRODUCT_PAGE_PRODUCT_DETAILS)
internal class DetailsInfoSectionProducerTest {

    private val settings = mockk<Settings>()
    private val stringTranslator = mockk<StringTranslator>()

    private val producer = DetailsInfoSectionProducer(
        settings = settings,
        stringTranslator = stringTranslator,
    )

    private val productData = EnhancedProductProducer.EnhancedProductData(
        product = Product(token = Token.generate<PRODUCT>().id),
        capitalizedProductName = UserTranslatedString(translated = "A Product"),
        capitalizedProductDescription = null,
        madeIn = null,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(any<String>()) } answers { firstArg() }
        every { stringTranslator.getCountryName(Country.USA) } returns MADE_IN_VALUE
        every { settings.get(MATERIAL_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf(MATERIAL_SLUG)
        every { settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf()
        every { settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) } returns ""
        every { settings.get(INGREDIENTS_ATTRIBUTE_TOKEN) } returns INGREDIENTS_TOKEN
        every { settings.get(PRODUCT_LANGUAGE_ATTRIBUTE_230307) } returns PRODUCT_LANGUAGE_TOKEN.id
        every { settings.get(HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120) } returns false
        every { settings.get(GPT_GENERATED_CANDLE_TAXONOMY_ATTRIBUTE_TOKENS) } returns listOf()
    }

    @Test
    fun `returns null when the product has nothing to publish in Details`() {
        assertThat(produce()).isNull()
    }

    @Test
    fun `sets the section title from the localized Details string`() {
        val result = produce(
            productData = productData.withOptions(
                ProductOption(token = OPTION_TOKEN_1.id, brandCode = SKU_VALUE),
            ),
        )!!

        assertThat(result.title).isEqualTo(sectionTitle("pdp.details.section_title"))
    }

    @Test
    fun `emits a Made in subsection after per-option SKU when the product has a country of origin`() {
        val result = produce(
            productData = productData
                .copy(madeIn = Country.USA)
                .withOptions(ProductOption(token = OPTION_TOKEN_1.id, brandCode = SKU_VALUE)),
        )!!

        assertThat(result.subsections).containsExactly(
            skuSubsection(SKU_VALUE, OPTION_TOKEN_1),
            labeledFaireTextSubsection(label = MADE_IN_LABEL, value = MADE_IN_VALUE),
        )
    }

    @Test
    fun `places Made in ahead of taxonomy attributes, metafields, and product language`() {
        val result = produce(
            productData = productData.copy(madeIn = Country.USA),
            attributeValues = listOf(constrainedAttributeValues(slug = "ta-color", name = "Color", "Blue")),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = MADE_IN_LABEL, value = MADE_IN_VALUE),
            labeledFaireTextSubsection(label = "Color:", value = "Blue"),
        )
    }

    @Test
    fun `emits a Details section with only Made in when the product has nothing else to publish`() {
        val result = produce(productData = productData.copy(madeIn = Country.USA))!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = MADE_IN_LABEL, value = MADE_IN_VALUE),
        )
    }

    @Test
    fun `emits per-option SKU and GTIN subsections tagged with the option token`() {
        val result = produce(
            productData = productData.withOptions(
                ProductOption(token = OPTION_TOKEN_1.id, brandCode = SKU_VALUE, gtin = UPC_GTIN),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            skuSubsection(SKU_VALUE, OPTION_TOKEN_1),
            gtinSubsection(UPC_LABEL, UPC_GTIN, OPTION_TOKEN_1),
        )
    }

    @Test
    fun `chooses GTIN label based on the digit length of the GTIN`() {
        val result = produce(
            productData = productData.withOptions(
                ProductOption(token = OPTION_TOKEN_1.id, gtin = UPC_GTIN),
                ProductOption(token = OPTION_TOKEN_2.id, gtin = EAN_GTIN),
                ProductOption(token = OPTION_TOKEN_3.id, gtin = OTHER_GTIN),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            gtinSubsection(UPC_LABEL, UPC_GTIN, OPTION_TOKEN_1),
            gtinSubsection(EAN_LABEL, EAN_GTIN, OPTION_TOKEN_2),
            gtinSubsection(GTIN_LABEL, OTHER_GTIN, OPTION_TOKEN_3),
        )
    }

    @Test
    fun `skips a blank or whitespace-only SKU`() {
        val result = produce(
            productData = productData.withOptions(ProductOption(token = OPTION_TOKEN_1.id, brandCode = "   ")),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `emits a subsection for each generic taxonomy attribute sorted alphabetically by name`() {
        val result = produce(
            attributeValues = listOf(
                constrainedAttributeValues(slug = "ta-color", name = "Color", "Blue"),
                constrainedAttributeValues(slug = "ta-pattern", name = "Pattern", "Striped"),
                constrainedAttributeValues(slug = "ta-finish", name = "Finish", "Matte"),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Color:", value = "Blue"),
            labeledFaireTextSubsection(label = "Finish:", value = "Matte"),
            labeledFaireTextSubsection(label = "Pattern:", value = "Striped"),
        )
    }

    @Test
    fun `omits numeric attributes, which the monolith Details section does not render`() {
        val result = produce(
            attributeValues = listOf(
                numericAttributeValues(slug = "ta-count", name = "Pieces", type = INTEGER, intValue = 12L),
                numericAttributeValues(slug = "ta-cotton", name = "Cotton", type = PERCENTAGE, intValue = 7_500L),
            ),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `joins multiple constrained values with commas in sorted order`() {
        val result = produce(
            attributeValues = listOf(
                constrainedAttributeValues(slug = "ta-color", name = "Color", "Red", "Blue"),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Color:", value = "Blue, Red"),
        )
    }

    @Test
    fun `excludes attributes already published in their own dedicated sections`() {
        val result = produce(
            attributeValues = listOf(
                constrainedAttributeValues(slug = MATERIAL_SLUG, name = "Material", "Wood"),
                constrainedAttributeValues(slug = FoodAndBeverageAttributeSlugs.DIET.id, name = "Diet", "Vegan"),
                constrainedAttributeValues(
                    slug = FoodAndBeverageAttributeSlugs.ALLERGENS.id,
                    name = "Allergens",
                    "Nuts",
                ),
                constrainedAttributeValues(
                    slug = FoodAndBeverageAttributeSlugs.SHELF_LIFE.id,
                    name = "Shelf life",
                    "12 months",
                ),
                constrainedAttributeValues(
                    slug = FoodAndBeverageAttributeSlugs.STORAGE.id,
                    name = "Storage",
                    "Keep refrigerated",
                ),
                textAttributeValues(
                    token = INGREDIENTS_TOKEN.id,
                    slug = "ta-ingredients",
                    name = "Ingredients",
                    value = "Niacinamide",
                ),
                constrainedAttributeValues(
                    slug = "ta-product-materials-eco-friendly",
                    name = "Product materials",
                    "Recycled",
                ),
                constrainedAttributeValues(slug = "ta-packaging-eco-friendly", name = "Packaging", "Recyclable"),
                constrainedAttributeValues(slug = "ta-production-eco-friendly", name = "Production", "Fair trade"),
                constrainedAttributeValues(slug = "ta-color", name = "Color", "Blue"),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Color:", value = "Blue"),
        )
    }

    @Test
    fun `excludes LQ fabric, material, dimensions, weight, and brand fabric attributes from Details`() {
        every { settings.get(LQ_PDP_FABRIC_ATTRIBUTE_SLUG) } returns "ta-lq-fabric"
        every { settings.get(LQ_PDP_MATERIAL_ATTRIBUTE_SLUG) } returns "ta-lq-material"
        every { settings.get(LQ_PDP_DIMENSIONS_ATTRIBUTE_SLUG) } returns "ta-lq-dimensions"
        every { settings.get(LQ_PDP_WEIGHT_ATTRIBUTE_SLUG) } returns "ta-lq-weight"
        every { settings.get(FABRIC_TAXONOMY_ATTRIBUTE_SLUGS) } returns listOf(BRAND_FABRIC_SLUG)

        val result = produce(
            attributeValues = listOf(
                textAttributeValues(slug = "ta-lq-fabric", name = "Fabric", value = "100% Linen"),
                textAttributeValues(slug = "ta-lq-material", name = "Material", value = "Wood"),
                textAttributeValues(slug = "ta-lq-dimensions", name = "Dimensions", value = "10 in"),
                textAttributeValues(slug = "ta-lq-weight", name = "Weight", value = "2 lb"),
                textAttributeValues(slug = BRAND_FABRIC_SLUG, name = "Fabric", value = "100% silk"),
                constrainedAttributeValues(slug = "ta-color", name = "Color", "Blue"),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Color:", value = "Blue"),
        )
    }

    @Test
    fun `surfaces care instructions in Details since they no longer have a dedicated section`() {
        val result = produce(
            attributeValues = listOf(
                constrainedAttributeValues(
                    slug = ApparelAttributeSlugs.CARE_INSTRUCTIONS.id,
                    name = "Care Instructions",
                    "Machine wash",
                ),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Care Instructions:", value = "Machine wash"),
        )
    }

    @Test
    fun `skips an attribute the product page should not display`() {
        val result = produce(
            attributeValues = listOf(
                ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(slug = "ta-color", name = "Color"),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Blue")),
                ),
            ),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `prefers the taxonomy attribute map over the embedded attribute for display and name`() {
        val attributeValues = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(
                token = COLOR_TOKEN.id,
                slug = "ta-color",
                name = "Stale name",
                displayOnProductPage = false,
            ),
            values = listOf(ProductTaxonomyAttributeValue(value_ = "Blue")),
        )

        val result = produce(
            taxonomyAttributes = mapOf(
                COLOR_TOKEN to TaxonomyAttribute(
                    token = COLOR_TOKEN.id,
                    name = "Colour",
                    displayOnProductPage = true,
                ),
            ),
            attributeValues = listOf(attributeValues),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Colour:", value = "Blue"),
        )
    }

    @Test
    fun `emits Shopify metafields sorted alphabetically by name`() {
        val result = produce(
            productMetafields = metafields(
                productMetafield(name = "Country of origin", value = "Italy"),
                productMetafield(name = "Care", value = "Hand wash"),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Care:", value = "Hand wash"),
            labeledFaireTextSubsection(label = "Country of origin:", value = "Italy"),
        )
    }

    @Test
    fun `pins the product language subsection at the end of the section`() {
        val result = produce(
            attributeValues = listOf(
                ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(
                        token = PRODUCT_LANGUAGE_TOKEN.id,
                        slug = "ta-product-language",
                        name = "Product language",
                        displayOnProductPage = true,
                    ),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "English")),
                ),
                constrainedAttributeValues(slug = "ta-color", name = "Color", "Blue"),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Color:", value = "Blue"),
            labeledFaireTextSubsection(label = "Product language:", value = "English"),
        )
    }

    @Test
    fun `orders subsections as per-option, taxonomy attributes, metafields, then product language`() {
        val result = produce(
            productData = productData.withOptions(
                ProductOption(token = OPTION_TOKEN_1.id, brandCode = SKU_VALUE),
            ),
            productMetafields = metafields(productMetafield(name = "Care", value = "Hand wash")),
            attributeValues = listOf(
                constrainedAttributeValues(slug = "ta-color", name = "Color", "Blue"),
                ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(
                        token = PRODUCT_LANGUAGE_TOKEN.id,
                        slug = "ta-product-language",
                        name = "Product language",
                        displayOnProductPage = true,
                    ),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "English")),
                ),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            skuSubsection(SKU_VALUE, OPTION_TOKEN_1),
            labeledFaireTextSubsection(label = "Color:", value = "Blue"),
            labeledFaireTextSubsection(label = "Care:", value = "Hand wash"),
            labeledFaireTextSubsection(label = "Product language:", value = "English"),
        )
    }

    @Test
    fun `hides Material and Fabric metafields when the toggle is on and the Materials section has a value`() {
        every { settings.get(HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120) } returns true

        val result = produce(
            productMetafields = metafields(
                productMetafield(name = "Material", value = "Sterling Silver, Gold Vermeil"),
                productMetafield(name = "Fabric", value = "Cotton"),
                productMetafield(name = "Care", value = "Hand wash"),
            ),
            attributeValues = listOf(
                textAttributeValues(
                    slug = MATERIAL_SLUG,
                    name = "Material",
                    value = "Gold Coated Brass",
                    type = TaxonomyAttributeType.TEXT,
                ),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Care:", value = "Hand wash"),
        )
    }

    @Test
    fun `keeps Material metafields when the toggle is on but the Materials section has no value`() {
        every { settings.get(HIDE_PDP_MATERIAL_METAFIELDS_WITH_MATERIALS_SECTION_261120) } returns true

        val result = produce(
            productMetafields = metafields(productMetafield(name = "Material", value = "Gold Vermeil")),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Material:", value = "Gold Vermeil"),
        )
    }

    @Test
    fun `keeps Material metafields when the toggle is off`() {
        val result = produce(
            productMetafields = metafields(productMetafield(name = "Material", value = "Gold Vermeil")),
            attributeValues = listOf(
                textAttributeValues(
                    slug = MATERIAL_SLUG,
                    name = "Material",
                    value = "Gold Coated Brass",
                    type = TaxonomyAttributeType.TEXT,
                ),
            ),
        )!!

        assertThat(result.subsections).containsExactly(
            labeledFaireTextSubsection(label = "Material:", value = "Gold Vermeil"),
        )
    }

    @Test
    fun `skips a metafield with a blank name or value`() {
        val result = produce(
            productMetafields = metafields(
                productMetafield(name = "  ", value = "Hand wash"),
                productMetafield(name = "Care", value = "  "),
            ),
        )

        assertThat(result).isNull()
    }

    private fun produce(
        productData: EnhancedProductProducer.EnhancedProductData = this.productData,
        productMetafields: ProductMetafields = metafields(),
        taxonomyAttributes: Map<Token<TAXONOMY_ATTRIBUTE>, TaxonomyAttribute> = mapOf(),
        attributeValues: List<ProductTaxonomyAttributeValues> = listOf(),
    ): CategoryInformationSection? = producer.produces(
        productData = productData,
        productMetafields = productMetafields,
        taxonomyAttributes = taxonomyAttributes,
        attributeValues = attributeValues,
    )

    private fun EnhancedProductProducer.EnhancedProductData.withOptions(
        vararg options: ProductOption,
    ): EnhancedProductProducer.EnhancedProductData =
        copy(product = product.copy(options = options.toList()))

    private fun skuSubsection(sku: String, optionToken: Token<PRODUCT_OPTION>): CategoryInformationSubsection = labeledFaireTextSubsection(
        label = SKU_LABEL,
        value = sku,
        productOptionsToDisplayThisFor = listOf(optionToken.id),
    )

    private fun gtinSubsection(label: String, gtin: String, optionToken: Token<PRODUCT_OPTION>): CategoryInformationSubsection =
        labeledFaireTextSubsection(
            label = label,
            value = gtin,
            productOptionsToDisplayThisFor = listOf(optionToken.id),
        )

    private fun numericAttributeValues(
        slug: String,
        name: String,
        type: TaxonomyAttributeType,
        intValue: Long,
    ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(
            slug = slug,
            name = name,
            type = type,
            displayOnProductPage = true,
        ),
        values = listOf(ProductTaxonomyAttributeValue(intValue = intValue)),
    )

    private fun constrainedAttributeValues(
        slug: String,
        name: String,
        vararg values: String,
    ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(slug = slug, name = name, displayOnProductPage = true),
        values = values.map { ProductTaxonomyAttributeValue(value_ = it) },
    )

    private fun textAttributeValues(
        token: String = Token.generate<TAXONOMY_ATTRIBUTE>().id,
        slug: String,
        name: String,
        value: String,
        type: TaxonomyAttributeType? = null,
    ): ProductTaxonomyAttributeValues = ProductTaxonomyAttributeValues(
        attribute = ProductTaxonomyAttribute(
            token = token,
            slug = slug,
            name = name,
            type = type,
            displayOnProductPage = true,
        ),
        values = listOf(ProductTaxonomyAttributeValue(strValue = value)),
    )

    private fun productMetafield(name: String, value: String): ProductMetafield = ProductMetafield(
        productToken = Token.generate<PRODUCT>(),
        name = name,
        value = value,
        relevance = TaxonomyAttributeRelevance.MEDIUM,
        modelVersion = null,
    )

    private fun metafields(vararg metafields: ProductMetafield): ProductMetafields = ProductMetafields(
        productMetafields = metafields.toList(),
    )
}
