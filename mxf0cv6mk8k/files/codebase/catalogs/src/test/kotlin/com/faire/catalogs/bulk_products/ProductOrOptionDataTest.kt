package com.faire.catalogs.bulk_products

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.bulk_products.attributes.service.AttributeColumnIdentifierToAttributeTokenLookupProvider
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.bulk_products.service.modifyAttributesFromProductOrOptionData
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.settings.Settings
import com.faire.taxonomy.BaseTaxonomyLoader
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val NAME = "Logo file"
private const val CHAR_LIMIT = 12
private const val OTHER_CHAR_LIMIT = 20

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOrOptionDataTest {
    private val settings = mockk<Settings>(relaxed = true)
    private val taxonomyLoader = mockk<BaseTaxonomyLoader>(relaxed = true)

    @Test
    fun `fillOptionLevelData copies gtin from option`() {
        val option = ProductOption(
            token = "po_test",
            gtin = "12345670",
            lifecycleState = PUBLISHED,
        )

        val result = ProductOrOptionData().fillOptionLevelData(
            option = option,
            brandManagedOnHandQuantity = null,
        )

        assertThat(result.gtinCode).isEqualTo("12345670")
    }

    @Test
    fun `fillOptionLevelData leaves gtin null when option has no gtin`() {
        val option = ProductOption(
            token = "po_test",
            lifecycleState = PUBLISHED,
        )

        val result = ProductOrOptionData().fillOptionLevelData(
            option = option,
            brandManagedOnHandQuantity = null,
        )

        assertThat(result.gtinCode).isNull()
    }

    @Test
    fun `modifyAttributesFromProductOrOptionData leaves attribute values and product information unchanged when no attribute columns are present`() {
        val existingAttributeValues = listOf(
            productTaxonomyAttributeValues(attributeName = "Diet", values = listOf("Vegan", "Vegetarian")),
            productTaxonomyAttributeValues(attributeName = "Storage", values = listOf("Shelf-stable")),
        )
        val product = Product(
            attributeValues = existingAttributeValues,
            productInformation = listOf(
                ProductInformation(fieldName = FOOD_AND_BEVERAGE_INGREDIENTS, fieldContent = "Chocolate, sugar, and salt"),
            ),
        )

        val (result, isNoOp) = product.modifyAttributesFromProductOrOptionData(
            productOrOptionData = ProductOrOptionData(),
            settings = settings,
            taxonomyLoader = taxonomyLoader,
            attributeTokenLookupProvider = attributeTokenLookupProvider(mapOf()),
        )

        assertThat(isNoOp).isTrue()
        assertThat(result).isEqualTo(product)
    }

    @Test
    fun `modifyAttributesFromProductOrOptionData merges newly submitted attribute values while preserving attributes not present in the sheet`() {
        val existingAttributeValues = listOf(
            productTaxonomyAttributeValues(attributeName = "Diet", values = listOf("Vegan", "Vegetarian")),
            productTaxonomyAttributeValues(attributeName = "Storage", values = listOf("Shelf-stable")),
        )
        val product = Product(
            attributeValues = existingAttributeValues,
            productInformation = listOf(
                ProductInformation(fieldName = FOOD_AND_BEVERAGE_INGREDIENTS, fieldContent = "Chocolate, sugar, and salt"),
            ),
        )
        val occasionToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        val aestheticToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        val productOrOptionData = ProductOrOptionData(
            attributes = mutableMapOf(
                ProductColumnIdentifier.PRIMARY_OCCASION to ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(token = occasionToken.id, name = "Occasion"),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Work")),
                ),
                ProductColumnIdentifier.PRIMARY_AESTHETIC to ProductTaxonomyAttributeValues(
                    attribute = ProductTaxonomyAttribute(token = aestheticToken.id, name = "Aesthetic"),
                    values = listOf(ProductTaxonomyAttributeValue(value_ = "Classic")),
                ),
            ),
            fabricContent = "78% Cotton, 21% Polyester, 1% Elastane",
        )

        val (result, isNoOp) = product.modifyAttributesFromProductOrOptionData(
            productOrOptionData = productOrOptionData,
            settings = settings,
            taxonomyLoader = taxonomyLoader,
            attributeTokenLookupProvider = attributeTokenLookupProvider(
                mapOf(
                    ProductColumnIdentifier.PRIMARY_OCCASION to occasionToken,
                    ProductColumnIdentifier.PRIMARY_AESTHETIC to aestheticToken,
                ),
            ),
        )

        assertThat(isNoOp).isFalse()
        assertThat(result.attributeValues).containsExactlyInAnyOrder(
            *existingAttributeValues.toTypedArray(),
            productOrOptionData.attributes.getValue(ProductColumnIdentifier.PRIMARY_OCCASION),
            productOrOptionData.attributes.getValue(ProductColumnIdentifier.PRIMARY_AESTHETIC),
        )
        // Any product information change (fabric content, here) replaces the whole list with just the changed
        // fields; downstream persistence applies it as a per-fieldName upsert, so untouched fields such as
        // FOOD_AND_BEVERAGE_INGREDIENTS survive in the database even though they're absent from this delta.
        assertThat(result.productInformation).containsExactly(
            ProductInformation(fieldName = APPAREL_FABRIC_CONTENT, fieldContent = "78% Cotton, 21% Polyester, 1% Elastane"),
        )
    }

    @Test
    fun `modifyAttributesFromProductOrOptionData removes an attribute's values when its column is present but empty, without affecting other attributes`() {
        val occasionToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        val aestheticToken = Token.generate<TAXONOMY_ATTRIBUTE>()
        val dietAttributeValues = productTaxonomyAttributeValues(attributeName = "Diet", values = listOf("Vegan", "Vegetarian"))
        val occasionAttributeValues = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(token = occasionToken.id, name = "Occasion"),
            values = listOf(ProductTaxonomyAttributeValue(value_ = "Work")),
        )
        val aestheticAttributeValues = ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(token = aestheticToken.id, name = "Aesthetic"),
            values = listOf(ProductTaxonomyAttributeValue(value_ = "Classic")),
        )
        val product = Product(
            attributeValues = listOf(dietAttributeValues, occasionAttributeValues, aestheticAttributeValues),
            productInformation = listOf(
                ProductInformation(fieldName = FOOD_AND_BEVERAGE_INGREDIENTS, fieldContent = "Chocolate, sugar, and salt"),
            ),
        )
        val productOrOptionData = ProductOrOptionData(
            attributes = mutableMapOf(
                ProductColumnIdentifier.PRIMARY_OCCASION to null,
                ProductColumnIdentifier.PRIMARY_AESTHETIC to null,
            ),
        )

        val (result, isNoOp) = product.modifyAttributesFromProductOrOptionData(
            productOrOptionData = productOrOptionData,
            settings = settings,
            taxonomyLoader = taxonomyLoader,
            attributeTokenLookupProvider = attributeTokenLookupProvider(
                mapOf(
                    ProductColumnIdentifier.PRIMARY_OCCASION to occasionToken,
                    ProductColumnIdentifier.PRIMARY_AESTHETIC to aestheticToken,
                ),
            ),
        )

        assertThat(isNoOp).isFalse()
        assertThat(result.attributeValues).containsExactly(dietAttributeValues)
        assertThat(result.productInformation).isEqualTo(product.productInformation)
    }

    @Test
    fun `modifyAttributesFromProductOrOptionData clears fabric content when its column is present but empty`() {
        val product = Product(
            productInformation = listOf(
                ProductInformation(fieldName = APPAREL_FABRIC_CONTENT, fieldContent = "78% Cotton, 21% Polyester, 1% Elastane"),
            ),
        )
        val productOrOptionData = ProductOrOptionData(fabricContent = "")

        val (result, isNoOp) = product.modifyAttributesFromProductOrOptionData(
            productOrOptionData = productOrOptionData,
            settings = settings,
            taxonomyLoader = taxonomyLoader,
            attributeTokenLookupProvider = attributeTokenLookupProvider(mapOf()),
        )

        assertThat(isNoOp).isFalse()
        // An empty (but non-null, i.e. present-but-cleared) fabricContent still produces a change, unlike a null
        // (absent) fabricContent, which is a no-op. Downstream persistence treats the empty content as "clear this
        // field", per the per-fieldName upsert contract documented above.
        assertThat(result.productInformation).containsExactly(
            ProductInformation(fieldName = APPAREL_FABRIC_CONTENT, fieldContent = ""),
        )
    }

    @Test
    fun `legacy char limit column writes the legacy field and leaves the customization groups untouched`() {
        val data = ProductOrOptionData()

        data.applyLegacyCustomizationInputLimit(CHAR_LIMIT)

        with(data) {
            assertThat(customizationInputLimit).isEqualTo(CHAR_LIMIT)
            assertThat(customizationGroups).isEqualTo(CustomizationGroupData.emptyGroups())
        }
    }

    @Test
    fun `group columns write their group and leave the legacy fields untouched`() {
        val data = ProductOrOptionData()

        data.applyCustomizationGroupCharLimit(groupIndex = 0, value = CHAR_LIMIT)
        data.updateCustomizationGroup(groupIndex = 1) { copy(name = NAME) }

        with(data) {
            assertThat(customizationGroups[0]).isEqualTo(CustomizationGroupData(charLimit = CHAR_LIMIT))
            assertThat(customizationGroups[1]).isEqualTo(CustomizationGroupData(name = NAME))
            assertThat(customizationGroups.drop(2)).allMatch { it == CustomizationGroupData() }
            assertThat(customizationInputLimit).isNull()
        }
    }

    @Test
    fun `updating a customization group outside the five positions fails`() {
        val data = ProductOrOptionData()

        assertThatThrownBy { data.updateCustomizationGroup(groupIndex = 5) { copy(name = NAME) } }
            .isIllegalArgumentException("No customization group at index 5")
    }

    @Test
    fun `updating a customization group does not leak into copies of the row`() {
        val base = ProductOrOptionData()
        val copy = base.copy()

        copy.updateCustomizationGroup(groupIndex = 1) { copy(name = NAME) }

        assertThat(copy.customizationGroups[1].name).isEqualTo(NAME)
        assertThat(base.customizationGroups[1].name).isNull()
    }

    @Test
    fun `legacy and group one char limits conflict only when both are filled with different values`() {
        val agreeing = ProductOrOptionData()
        agreeing.applyLegacyCustomizationInputLimit(CHAR_LIMIT)
        agreeing.applyCustomizationGroupCharLimit(groupIndex = 0, value = CHAR_LIMIT)
        assertThat(agreeing.hasLegacyCustomizationConflict()).isFalse()

        val onlyGroupOneFilled = ProductOrOptionData()
        onlyGroupOneFilled.applyLegacyCustomizationInputLimit(null)
        onlyGroupOneFilled.applyCustomizationGroupCharLimit(groupIndex = 0, value = CHAR_LIMIT)
        assertThat(onlyGroupOneFilled.hasLegacyCustomizationConflict()).isFalse()

        val different = ProductOrOptionData()
        different.applyLegacyCustomizationInputLimit(CHAR_LIMIT)
        different.applyCustomizationGroupCharLimit(groupIndex = 0, value = OTHER_CHAR_LIMIT)
        assertThat(different.hasLegacyCustomizationConflict()).isTrue()
    }

    @Test
    fun `group one char limit prefers sheet writes over the pre-filled group value`() {
        val prefilledOnly = ProductOrOptionData().apply {
            updateCustomizationGroup(groupIndex = 0) { copy(charLimit = CHAR_LIMIT) }
        }
        assertThat(prefilledOnly.customizationGroupOneCharLimit()).isEqualTo(CHAR_LIMIT)

        val legacyWritten = ProductOrOptionData().apply {
            updateCustomizationGroup(groupIndex = 0) { copy(charLimit = CHAR_LIMIT) }
            applyLegacyCustomizationInputLimit(OTHER_CHAR_LIMIT)
        }
        assertThat(legacyWritten.customizationGroupOneCharLimit()).isEqualTo(OTHER_CHAR_LIMIT)

        val bothWritten = ProductOrOptionData().apply {
            applyLegacyCustomizationInputLimit(OTHER_CHAR_LIMIT)
            applyCustomizationGroupCharLimit(groupIndex = 0, value = CHAR_LIMIT)
        }
        assertThat(bothWritten.customizationGroupOneCharLimit()).isEqualTo(CHAR_LIMIT)
    }

    @Test
    fun `writes to later groups are not tracked as legacy alias writes`() {
        val data = ProductOrOptionData()
        data.applyLegacyCustomizationInputLimit(CHAR_LIMIT)

        data.applyCustomizationGroupCharLimit(groupIndex = 1, value = OTHER_CHAR_LIMIT)

        with(data) {
            assertThat(customizationGroups[1].charLimit).isEqualTo(OTHER_CHAR_LIMIT)
            assertThat(hasLegacyCustomizationConflict()).isFalse()
        }
    }

    private fun productTaxonomyAttributeValues(
        attributeName: String,
        values: List<String>,
    ): ProductTaxonomyAttributeValues {
        return ProductTaxonomyAttributeValues(
            attribute = ProductTaxonomyAttribute(token = Token.generate<TAXONOMY_ATTRIBUTE>().id, name = attributeName),
            values = values.map { ProductTaxonomyAttributeValue(value_ = it) },
        )
    }

    private fun attributeTokenLookupProvider(
        mapping: Map<ProductColumnIdentifier, Token<TAXONOMY_ATTRIBUTE>>,
    ): AttributeColumnIdentifierToAttributeTokenLookupProvider {
        every {
            settings.get(BulkProductsMigratingSharedSetting.ATTRIBUTE_COLUMN_IDENTIFIER_TO_ATTRIBUTE_TOKEN_V2)
        } returns mapping.mapKeys { it.key.value }
        return AttributeColumnIdentifierToAttributeTokenLookupProvider(settings)
    }
}
