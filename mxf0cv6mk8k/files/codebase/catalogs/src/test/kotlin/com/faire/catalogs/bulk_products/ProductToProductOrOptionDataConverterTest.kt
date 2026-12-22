package com.faire.catalogs.bulk_products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand.InternalBrandTaxRatesClient
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.CustomizationFieldType
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductToProductOrOptionDataConverter
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductTaxProfileReader
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.data.TaxonomyType
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIELD_NAME = "Finish"
private const val INSTRUCTIONS = "Pick a finish"
private const val OLD_INSTRUCTIONS = "Old"
private const val OLD_FIELD_NAME = "Old logo"
private const val CHAR_LIMIT = 12L
private const val OPTION_GOLD = "Gold"
private const val OPTION_SILVER = "Silver"
private const val SECOND_FIELD_NAME = "Engraving"
private const val THIRD_FIELD_NAME = "Logo"
private const val MOQ = 6L
private const val CHARGE_CENTS = 500L
private const val USD = "USD"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductToProductOrOptionDataConverterTest {
    private val settings = mockk<Settings>(relaxed = true) {
        every { get(BulkProductsMigratingSharedSetting.ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2) } returns mapOf()
    }
    private val taxonomyLoader = mockk<BaseTaxonomyLoader>(relaxed = true)
    private val converter = ProductToProductOrOptionDataConverter(
        productTaxProfileReader = mockk<ProductTaxProfileReader>(relaxed = true),
        internalBrandTaxRatesClient = mockk<InternalBrandTaxRatesClient>(relaxed = true),
        attributeTokenLookupProvider = AttributeColumnIdentifierToAttributeTokenLookupProvider(settings),
        taxonomyLoader = taxonomyLoader,
    )

    @Test
    fun `pre-fills the first customization group without a char limit for a dropdown and the legacy fields`() {
        val product = Product(
            customizations = listOf(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.LIST,
                    fieldName = FIELD_NAME,
                    instructions = INSTRUCTIONS,
                    retailerInputMaxChars = CHAR_LIMIT,
                    allowedValues = listOf(
                        ProductCustomizationAllowedValue(value_ = OPTION_GOLD),
                        ProductCustomizationAllowedValue(value_ = OPTION_SILVER),
                    ),
                ),
            ),
        )

        val data = converter.convertProduct(product)

        with(data) {
            assertThat(customizationGroups).containsExactly(
                CustomizationGroupData(
                    name = FIELD_NAME,
                    type = CustomizationFieldType.DROPDOWN,
                    options = listOf(OPTION_GOLD, OPTION_SILVER),
                ),
                CustomizationGroupData(),
                CustomizationGroupData(),
                CustomizationGroupData(),
                CustomizationGroupData(),
            )
            assertThat(customizationInstructions).isEqualTo(INSTRUCTIONS)
            assertThat(customizationInputLimit).isEqualTo(CHAR_LIMIT.toInt())
            assertThat(hasCustomization).isTrue()
        }
    }

    @Test
    fun `pre-fills from the first active customization and skips inactive ones`() {
        val product = Product(
            customizations = listOf(
                ProductCustomization(
                    active = false,
                    type = CustomizationType.IMAGE,
                    fieldName = OLD_FIELD_NAME,
                    instructions = OLD_INSTRUCTIONS,
                ),
                ProductCustomization(
                    active = true,
                    type = CustomizationType.TEXT,
                    fieldName = FIELD_NAME,
                    instructions = INSTRUCTIONS,
                    retailerInputMaxChars = CHAR_LIMIT,
                ),
            ),
        )

        val data = converter.convertProduct(product)

        with(data) {
            assertThat(customizationGroups.first()).isEqualTo(
                CustomizationGroupData(
                    name = FIELD_NAME,
                    type = CustomizationFieldType.TEXT,
                    charLimit = CHAR_LIMIT.toInt(),
                ),
            )
            assertThat(customizationInstructions).isEqualTo(INSTRUCTIONS)
            assertThat(customizationInputLimit).isEqualTo(CHAR_LIMIT.toInt())
            assertThat(hasCustomization).isTrue()
        }
    }

    @Test
    fun `pre-fills the product-level cells from the first active customization when the first stored one is inactive`() {
        val product = Product(
            customizations = listOf(
                ProductCustomization(
                    active = false,
                    type = CustomizationType.TEXT,
                    fieldName = OLD_FIELD_NAME,
                    required = false,
                    minOrderQuantity = 0L,
                    additionalCharges = listOf(usdCharge(amountCents = 0L)),
                ),
                ProductCustomization(
                    active = true,
                    type = CustomizationType.TEXT,
                    fieldName = FIELD_NAME,
                    instructions = INSTRUCTIONS,
                    required = true,
                    minOrderQuantity = MOQ,
                    additionalCharges = listOf(usdCharge(CHARGE_CENTS)),
                ),
            ),
        )

        val data = converter.convertProduct(product)

        assertProductLevelCells(data)
    }

    @Test
    fun `pre-fills from customizationsV2 when the product carries it`() {
        val product = Product(
            customizations = listOf(
                ProductCustomization(active = true, type = CustomizationType.TEXT, fieldName = OLD_FIELD_NAME),
            ),
            customizationsV2 = ProductCustomizationsV2(
                additionalCharges = listOf(usdCharge(CHARGE_CENTS)),
                required = true,
                minOrderQuantity = MOQ,
                instructions = INSTRUCTIONS,
                customizations = listOf(
                    ProductCustomizationV2(active = false, type = CustomizationType.IMAGE, fieldName = THIRD_FIELD_NAME),
                    ProductCustomizationV2(active = true, type = CustomizationType.TEXT, fieldName = FIELD_NAME),
                ),
            ),
        )

        val data = converter.convertProduct(product)

        assertProductLevelCells(data)
    }

    @Test
    fun `with improved fields on for the brand leaves blank instructions blank`() {
        val product = Product(
            customizations = listOf(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.TEXT,
                    fieldName = SECOND_FIELD_NAME,
                    instructions = "",
                ),
            ),
        )

        assertThat(converter.convertProduct(product).customizationInstructions).isEmpty()
    }

    @Test
    fun `leaves the product-level cells blank when no customization is active`() {
        val data = converter.convertProduct(
            Product(
                customizations = listOf(
                    ProductCustomization(
                        active = false,
                        type = CustomizationType.TEXT,
                        required = true,
                        minOrderQuantity = MOQ,
                        instructions = INSTRUCTIONS,
                        additionalCharges = listOf(usdCharge(CHARGE_CENTS)),
                    ),
                ),
            ),
        )

        with(data) {
            assertThat(hasCustomization).isFalse()
            assertThat(customizationCharge).isNull()
            assertThat(customizationInputRequired).isNull()
            assertThat(customizationMOQ).isNull()
            assertThat(customizationInstructions).isNull()
            assertThat(customizationGroups).isEqualTo(CustomizationGroupData.emptyGroups())
        }
    }

    @Test
    fun `pre-fills one group per active customization in product order`() {
        val product = Product(
            customizations = listOf(
                ProductCustomization(active = true, type = CustomizationType.TEXT, fieldName = FIELD_NAME),
                ProductCustomization(active = false, type = CustomizationType.TEXT, fieldName = OLD_FIELD_NAME),
                ProductCustomization(
                    active = true,
                    type = CustomizationType.LIST,
                    fieldName = SECOND_FIELD_NAME,
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = OPTION_GOLD)),
                ),
                ProductCustomization(active = true, type = CustomizationType.IMAGE, fieldName = THIRD_FIELD_NAME),
            ),
        )

        val data = converter.convertProduct(product)

        assertThat(data.customizationGroups).containsExactly(
            CustomizationGroupData(name = FIELD_NAME, type = CustomizationFieldType.TEXT),
            CustomizationGroupData(name = SECOND_FIELD_NAME, type = CustomizationFieldType.DROPDOWN, options = listOf(OPTION_GOLD)),
            CustomizationGroupData(name = THIRD_FIELD_NAME, type = CustomizationFieldType.FILE),
            CustomizationGroupData(),
            CustomizationGroupData(),
        )
    }

    @Test
    fun `maps every customization type onto its sheet type`() {
        val expectedTypes = mapOf(
            CustomizationType.TEXT to CustomizationFieldType.TEXT,
            CustomizationType.LIST to CustomizationFieldType.DROPDOWN,
            CustomizationType.IMAGE to CustomizationFieldType.FILE,
        )

        for ((protoType, expectedType) in expectedTypes) {
            val product = Product(customizations = listOf(ProductCustomization(active = true, type = protoType)))

            assertThat(converter.convertProduct(product).customizationGroups.first().type).isEqualTo(expectedType)
        }
    }

    @Test
    fun `exports the current taxonomy type name instead of the stale name on the product`() {
        val taxonomyTypeToken = Token.generate<TAXONOMY_TYPE>()
        every { taxonomyLoader.getTaxonomyTypeByTokenOrNull(taxonomyTypeToken) } returns
            TaxonomyType(token = taxonomyTypeToken.id, name = "New Name")

        val data = converter.convertProduct(
            Product(taxonomyType = TaxonomyType(token = taxonomyTypeToken.id, name = "T-shirt")),
        )

        assertThat(data.productType).isEqualTo("New Name")
    }

    @Test
    fun `leaves every customization group empty for a product without customizations`() {
        val data = converter.convertProduct(Product())

        with(data) {
            assertThat(customizationGroups).isEqualTo(CustomizationGroupData.emptyGroups())
            assertThat(customLeadTimeRange).isNull()
            assertThat(hasCustomization).isFalse()
        }
    }

    @Test
    fun `pre-fills the lead time preset matching the override of a customizable product`() {
        val data = converter.convertProduct(
            productWithCustomization(active = true),
            CustomLeadTimeBounds(lowerBoundDays = 4, upperBoundDays = 7),
        )

        with(data) {
            assertThat(customLeadTimeRange).isEqualTo(CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS)
            assertThat(existingCustomLeadTimeRange).isEqualTo(CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS)
        }
    }

    @Test
    fun `leaves the lead time blank for an override that matches no preset`() {
        val data = converter.convertProduct(
            productWithCustomization(active = true),
            CustomLeadTimeBounds(lowerBoundDays = 10, upperBoundDays = 40),
        )

        assertThat(data.customLeadTimeRange).isNull()
    }

    @Test
    fun `leaves the lead time blank when the product has no active customization`() {
        val data = converter.convertProduct(
            productWithCustomization(active = false),
            CustomLeadTimeBounds(lowerBoundDays = 4, upperBoundDays = 7),
        )

        assertThat(data.customLeadTimeRange).isNull()
    }

    @Test
    fun `leaves the lead time blank when the product has no override`() {
        val data = converter.convertProduct(productWithCustomization(active = true))

        assertThat(data.customLeadTimeRange).isNull()
    }

    private fun assertProductLevelCells(data: ProductOrOptionData) {
        with(data) {
            assertThat(hasCustomization).isTrue()
            assertThat(customizationCharge).isEqualTo(moneyOf(CHARGE_CENTS, USD))
            assertThat(customizationInputRequired).isTrue()
            assertThat(customizationMOQ).isEqualTo(MOQ.toInt())
            assertThat(customizationInstructions).isEqualTo(INSTRUCTIONS)
            assertThat(customizationGroups.first()).isEqualTo(
                CustomizationGroupData(name = FIELD_NAME, type = CustomizationFieldType.TEXT),
            )
        }
    }

    private fun productWithCustomization(active: Boolean): Product =
        Product(customizations = listOf(ProductCustomization(active = active, type = CustomizationType.TEXT)))

    private fun usdCharge(amountCents: Long): ProductCustomizationAdditionalCharge = ProductCustomizationAdditionalCharge(
        geoConstraint = USA_GEOCONSTRAINT,
        additionalCharge = moneyOf(amountCents, USD),
    )
}
