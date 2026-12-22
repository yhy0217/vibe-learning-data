package com.faire.product

import com.faire.common.Descriptions.MAX_PRODUCT_DESCRIPTION_LENGTH
import com.faire.common.Descriptions.MAX_SHORT_DESCRIPTION_LENGTH
import com.faire.common.Descriptions.truncate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBackendTranslation
import com.faire.localization.DynamoLocalizable
import com.faire.product.DbBackendProductLocalizeTest.Companion.localizedData
import com.faire.product.DbBackendProductLocalizeTest.Companion.stubDynamo
import com.faire.product.DbBackendProductLocalizeTest.Companion.stubEntity
import com.faire.product.DbBackendProductLocalizeTest.Companion.translation
import com.faire.product.DbBackendProductLocalizeTest.LocalizableFieldCase
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.taxonomy.DbBackendProductTaxonomyAttributeValue
import com.faire.taxonomy.DbBackendTaxonomyAttributeValue
import com.faire.taxonomy.DbTaxonomyType
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.reflect.KProperty1

private const val ORIGINAL_NAME = "Original Name"
private const val ORIGINAL_SHORT_DESCRIPTION = "Original Short Description"
private const val ORIGINAL_DESCRIPTION = "Original Description"

// `nameTranslation` is non-null on the Hibernate row, so cases that only care about a
// description still have to supply one. Tests never assert against it.
private const val PLACEHOLDER = "placeholder"

/**
 * Covers the fallback ordering inside [DbBackendProduct.localize] against a stubbed [WireAdapter].
 *
 * The adapter exposes Dynamo (`localize`) and Hibernate (`getDataForLocale`) as siblings, and this
 * body picks the first hit before falling back to the proto's baked-in raw value. Stubbing the two
 * legs directly is what lets a single test pin one rung of that chain; the wiring that makes the
 * real adapter resolve those legs is covered by `DbBackendProductDynamoLocalizationTest`.
 */
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbBackendProductLocalizeTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("localizableFieldCases")
    fun `dynamo translation wins over hibernate and proto fallback`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = "Dynamo Value", hibernateValue = "Hibernate Value")

        assertThat(result).isEqualTo("Dynamo Value")
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localizableFieldCases")
    fun `hibernate translation used when dynamo returns null`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = null, hibernateValue = "Hibernate Value")

        assertThat(result).isEqualTo("Hibernate Value")
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localizableFieldCases")
    fun `proto value used when both dynamo and hibernate return null`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = null, hibernateValue = null)

        assertThat(result).isEqualTo(case.originalValue)
    }

    /**
     * Fields whose Dynamo leg is guarded by `?.ifEmpty { null }` treat a translation row holding an
     * empty string as a miss and keep falling through rather than blanking the field.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("emptyStringFallbackCases")
    fun `empty dynamo translation falls back to hibernate`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = "", hibernateValue = "Hibernate Value")

        assertThat(result).isEqualTo("Hibernate Value")
    }

    /**
     * The remaining fields have no `?.ifEmpty { null }` guard, so an empty Dynamo translation wins
     * outright. Pinned so the asymmetry stays deliberate rather than drifting per field.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("noEmptyStringFallbackCases")
    fun `empty dynamo translation is kept as-is`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = "", hibernateValue = "Hibernate Value")

        assertThat(result).isEqualTo("")
    }

    // `shortDescription` resolves through a five-rung chain rather than the three the other fields
    // use: both frameworks are consulted for the short description, then both again for the full
    // description, before the proto's own value wins. Each test below pins one rung by starving
    // every rung above it.

    @Test
    fun `shortDescription falls back to the hibernate short description`() {
        val result = runShortDescriptionLocalize(
            dynamoShortDescription = null,
            hibernateShortDescription = "Hibernate Short",
            dynamoDescription = "Dynamo Description",
            hibernateDescription = "Hibernate Description",
        )

        assertThat(result).isEqualTo("Hibernate Short")
    }

    @Test
    fun `shortDescription falls back to the dynamo description before the hibernate description`() {
        val result = runShortDescriptionLocalize(
            dynamoShortDescription = null,
            hibernateShortDescription = null,
            dynamoDescription = "Dynamo Description",
            hibernateDescription = "Hibernate Description",
        )

        assertThat(result).isEqualTo("Dynamo Description")
    }

    @Test
    fun `shortDescription falls back to the hibernate description`() {
        val result = runShortDescriptionLocalize(
            dynamoShortDescription = null,
            hibernateShortDescription = null,
            dynamoDescription = null,
            hibernateDescription = "Hibernate Description",
        )

        assertThat(result).isEqualTo("Hibernate Description")
    }

    @Test
    fun `shortDescription falls back to the proto value when neither framework has a translation`() {
        val result = runShortDescriptionLocalize(
            dynamoShortDescription = null,
            hibernateShortDescription = null,
            dynamoDescription = null,
            hibernateDescription = null,
        )

        assertThat(result).isEqualTo(ORIGINAL_SHORT_DESCRIPTION)
    }

    // Truncation is applied after the chain resolves, so it has to hold for whichever rung won.

    @Test
    fun `shortDescription is truncated when the winning value exceeds the max length`() {
        val longValue = "c".repeat(MAX_SHORT_DESCRIPTION_LENGTH + 100)

        val result = runShortDescriptionLocalize(
            dynamoShortDescription = longValue,
            hibernateShortDescription = null,
            dynamoDescription = null,
            hibernateDescription = null,
        )

        assertThat(result).isEqualTo(truncate(longValue, MAX_SHORT_DESCRIPTION_LENGTH))
    }

    @Test
    fun `shortDescription is truncated when it falls through to a long description`() {
        val longValue = "c".repeat(MAX_SHORT_DESCRIPTION_LENGTH + 100)

        val result = runShortDescriptionLocalize(
            dynamoShortDescription = null,
            hibernateShortDescription = null,
            dynamoDescription = longValue,
            hibernateDescription = null,
        )

        assertThat(result).isEqualTo(truncate(longValue, MAX_SHORT_DESCRIPTION_LENGTH))
    }

    @Test
    fun `description is truncated when the dynamo translation exceeds the max length`() {
        val longValue = "c".repeat(MAX_PRODUCT_DESCRIPTION_LENGTH + 100)
        val adapter = stubAdapter()
        val entity = stubEntity(adapter)
        stubDynamo(adapter, entity, DbBackendProduct::description, longValue)
        stubDynamo(adapter, entity, DbBackendProduct::shortDescription, null)
        every { adapter.getDataForLocale(entity, any()) } returns null

        val result = entity.localize(defaultProto(), adapter).description

        assertThat(result).isEqualTo(truncate(longValue, MAX_PRODUCT_DESCRIPTION_LENGTH))
    }

    private fun runShortDescriptionLocalize(
        dynamoShortDescription: String?,
        hibernateShortDescription: String?,
        dynamoDescription: String?,
        hibernateDescription: String?,
    ): String? {
        val adapter = stubAdapter()
        val entity = stubEntity(adapter)
        stubDynamo(adapter, entity, DbBackendProduct::shortDescription, dynamoShortDescription)
        stubDynamo(adapter, entity, DbBackendProduct::description, dynamoDescription)
        every { adapter.getDataForLocale(entity, any()) } returns localizedData(
            shortDescriptionText = hibernateShortDescription,
            descriptionText = hibernateDescription,
        )

        return entity.localize(defaultProto(), adapter).shortDescription
    }

    // Child entities hang off the product's `localize` body. Each one resolves its own two legs,
    // so they are exercised directly rather than through `DbBackendProduct.localize`.

    @Test
    fun `variation map localize recurses through entries and value entries`() {
        val adapter = stubAdapter()
        val map = mockk<DbBackendProductVariationMap>(relaxed = true)
        val entry = mockk<DbBackendProductVariationMapEntry>(relaxed = true)
        val entryValue = mockk<DbBackendProductVariationMapEntryValue>(relaxed = true)
        every { map.entries } returns mutableListOf(entry)
        every { entry.valueEntries } returns mutableListOf(entryValue)
        stubDynamoOn(adapter, entry, DbBackendProductVariationMapEntry::name, "Localized Entry")
        stubDynamoOn(adapter, entryValue, DbBackendProductVariationMapEntryValue::value, "Localized Value")
        every { adapter.getDataForLocale(entry, any()) } returns null
        every { adapter.getDataForLocale(entryValue, any()) } returns null
        every { map.localize(any<ProductVariationMap>(), adapter) } answers { callOriginal() }
        every { entry.localize(any<ProductVariationMap.Entry>(), adapter) } answers { callOriginal() }
        every { entryValue.localize(any<ProductVariationMap.Entry.Value>(), adapter) } answers { callOriginal() }

        val result = map.localize(variationMapProto(), adapter)

        val resultEntry = result.entries.single()
        assertThat(resultEntry.name).isEqualTo("Localized Entry")
        assertThat(resultEntry.entryValues.map { it.value_ }).containsExactly("Localized Value")
        // `values` is derived from the localized entry values, not carried over from the proto.
        assertThat(resultEntry.values).containsExactly("Localized Value")
    }

    @Test
    fun `customization localize recursively localizes allowed values by token`() {
        val adapter = stubAdapter()
        val entity = mockk<DbBackendProductCustomization>(relaxed = true)
        val firstValue = mockk<DbBackendProductCustomizationAllowedValue>(relaxed = true)
        val secondValue = mockk<DbBackendProductCustomizationAllowedValue>(relaxed = true)
        val firstToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val secondToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val unmatchedToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        every { firstValue.token } returns firstToken
        every { secondValue.token } returns secondToken
        every { entity.allowedValues } returns listOf(firstValue, secondValue)
        stubDynamoOn(adapter, firstValue, DbBackendProductCustomizationAllowedValue::value, "Localized Small")
        stubDynamoOn(adapter, secondValue, DbBackendProductCustomizationAllowedValue::value, "Localized Large")
        every { adapter.getDataForLocale(entity, any()) } returns null
        every { adapter.getDataForLocale(firstValue, any()) } returns null
        every { adapter.getDataForLocale(secondValue, any()) } returns null
        every { entity.localize(any<ProductCustomization>(), adapter) } answers { callOriginal() }
        every { firstValue.localize(any<ProductCustomizationAllowedValue>(), adapter) } answers { callOriginal() }
        every { secondValue.localize(any<ProductCustomizationAllowedValue>(), adapter) } answers { callOriginal() }

        val result = entity.localize(
            ProductCustomization(
                instructions = "Original Instructions",
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(token = secondToken.id, value_ = "Large"),
                    ProductCustomizationAllowedValue(token = unmatchedToken.id, value_ = "Unmatched"),
                    ProductCustomizationAllowedValue(token = firstToken.id, value_ = "Small"),
                ),
            ),
            adapter,
        )

        assertThat(result.allowedValues).containsExactly(
            ProductCustomizationAllowedValue(token = secondToken.id, value_ = "Localized Large"),
            ProductCustomizationAllowedValue(token = unmatchedToken.id, value_ = "Unmatched"),
            ProductCustomizationAllowedValue(token = firstToken.id, value_ = "Localized Small"),
        )
    }

    @Test
    fun `taxonomy attribute value wires value_ from the shared definition through the adapter`() {
        val adapter = stubAdapter()
        val entity = mockk<DbBackendProductTaxonomyAttributeValue>(relaxed = true)
        val definition = mockk<DbBackendTaxonomyAttributeValue>(relaxed = true)
        every { entity.taxonomyAttributeValue } returns definition
        stubDynamoOn(adapter, entity, DbBackendProductTaxonomyAttributeValue::strValue, null)
        every { adapter.getDataForLocale(entity, any()) } returns null
        every { adapter.toWire(definition) } returns TaxonomyAttributeValue(value_ = "Localized Definition")
        every { entity.localize(any<ProductTaxonomyAttributeValue>(), adapter) } answers { callOriginal() }

        val result = entity.localize(
            ProductTaxonomyAttributeValue(strValue = "Original Str", value_ = "Original Value"),
            adapter,
        )

        assertThat(result.value_).isEqualTo("Localized Definition")
    }

    @Test
    fun `taxonomy attribute value keeps the proto value_ when the definition has no translation`() {
        val adapter = stubAdapter()
        val entity = mockk<DbBackendProductTaxonomyAttributeValue>(relaxed = true)
        // Unstubbed, the relaxed adapter would resolve the nested definition to a mistyped
        // DbLocalizedData rather than reporting no translation.
        every { entity.taxonomyAttributeValue } returns null
        stubDynamoOn(adapter, entity, DbBackendProductTaxonomyAttributeValue::strValue, null)
        every { adapter.getDataForLocale(entity, any()) } returns null
        every { entity.localize(any<ProductTaxonomyAttributeValue>(), adapter) } answers { callOriginal() }

        val result = entity.localize(
            ProductTaxonomyAttributeValue(strValue = "Original Str", value_ = "Original Value"),
            adapter,
        )

        assertThat(result.value_).isEqualTo("Original Value")
    }

    @Test
    fun `taxonomy type is wired through the adapter`() {
        val adapter = stubAdapter()
        val entity = stubEntity(adapter)
        val dbTaxonomyType = mockk<DbTaxonomyType>()
        val wiredType = TaxonomyType(token = "tt_wired", name = "Localized Type")
        every { adapter.getDataForLocale(entity, any()) } returns null
        every { entity.taxonomyType } returns dbTaxonomyType
        every { adapter.toWire(dbTaxonomyType) } returns wiredType

        val result = entity.localize(defaultProto().copy(taxonomyType = TaxonomyType(name = "Raw Type")), adapter)

        assertThat(result.taxonomyType).isEqualTo(wiredType)
    }

    // `localizeOptions` and `localizeAttributeValues` are private to DbBackendProduct and read
    // entity state (`getNonDeletedOptions()`, …) rather than taking it as a parameter. Those self-reads resolve against the real instance even under
    // `callOriginal`, so they cannot be driven from here and stay covered by
    // `DbBackendProductDynamoLocalizationTest`.

    class LocalizableFieldCase(
        private val label: String,
        val originalValue: String,
        val hasEmptyFallback: Boolean,
        private val execute: (dynamoValue: String?, hibernateValue: String?) -> String?,
    ) {
        fun runLocalize(dynamoValue: String?, hibernateValue: String?): String? =
            execute(dynamoValue, hibernateValue)

        override fun toString(): String = label
    }

    companion object {
        fun stubEntity(adapter: WireAdapter): DbBackendProduct {
            val entity = mockk<DbBackendProduct>(relaxed = true)
            every { entity.localize(any<Product>(), adapter) } answers { callOriginal() }
            return entity
        }

        fun stubDynamo(
            adapter: WireAdapter,
            entity: DbBackendProduct,
            property: KProperty1<DbBackendProduct, *>,
            value: String?,
        ) {
            every { adapter.localize(entity as DynamoLocalizable, property) } returns value
        }

        fun translation(value: String): DbBackendTranslation = mockk {
            every { text } returns value
        }

        fun localizedData(
            nameText: String? = null,
            shortDescriptionText: String? = null,
            descriptionText: String? = null,
        ): DbBackendProduct.DbLocalizedData = mockk {
            every { nameTranslation } returns translation(nameText ?: PLACEHOLDER)
            every { shortDescriptionTranslation } returns shortDescriptionText?.let { translation(it) }
            every { descriptionTranslation } returns descriptionText?.let { translation(it) }
        }

        @JvmStatic
        fun localizableFieldCases(): List<LocalizableFieldCase> = listOf(
            nameCase(),
            shortDescriptionCase(),
            descriptionCase(),
            customizationCase(),
            productInformationCase(),
            variationMapEntryCase(),
            variationMapEntryValueCase(),
            taxonomyAttributeValueCase(),
        )

        @JvmStatic
        fun emptyStringFallbackCases(): List<LocalizableFieldCase> =
            localizableFieldCases().filter { it.hasEmptyFallback }

        @JvmStatic
        fun noEmptyStringFallbackCases(): List<LocalizableFieldCase> =
            localizableFieldCases().filter { !it.hasEmptyFallback }
    }
}

private fun defaultProto() = Product(
    name = ORIGINAL_NAME,
    shortDescription = ORIGINAL_SHORT_DESCRIPTION,
    description = ORIGINAL_DESCRIPTION,
)

private fun stubAdapter(): WireAdapter = mockk(relaxed = true)

private fun stubDynamoOn(
    adapter: WireAdapter,
    entity: DynamoLocalizable,
    property: KProperty1<*, *>,
    value: String?,
) {
    every { adapter.localize(entity, property) } returns value
}

private fun variationMapProto() = ProductVariationMap(
    entries = listOf(
        ProductVariationMap.Entry(
            name = "Original Entry",
            type = ProductVariationType.COLOR,
            entryValues = listOf(ProductVariationMap.Entry.Value(value_ = "Original Value")),
            values = listOf("Original Value"),
        ),
    ),
)

private fun customizationCase() = LocalizableFieldCase(
    label = "DbBackendProductCustomization.instructions",
    originalValue = "Original Instructions",
    hasEmptyFallback = false,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = mockk<DbBackendProductCustomization>(relaxed = true)
    stubDynamoOn(adapter, entity, DbBackendProductCustomization::instructions, dynamoValue)
    every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
        mockk<DbBackendProductCustomization.DbLocalizedData> {
            every { instructionsTranslation } returns translation(text)
            every { fieldNameTranslation } returns null
        }
    }
    every { entity.localize(any<ProductCustomization>(), adapter) } answers { callOriginal() }

    entity.localize(ProductCustomization(instructions = "Original Instructions"), adapter).instructions
}

private fun productInformationCase() = LocalizableFieldCase(
    label = "DbProductInformation.fieldContent",
    originalValue = "Original Content",
    hasEmptyFallback = false,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = mockk<DbProductInformation>(relaxed = true)
    stubDynamoOn(adapter, entity, DbProductInformation::fieldContent, dynamoValue)
    every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
        mockk<DbProductInformation.DbLocalizedData> {
            every { fieldContentTranslation } returns translation(text)
        }
    }
    every { entity.localize(any<ProductInformation>(), adapter) } answers { callOriginal() }

    entity.localize(ProductInformation(fieldContent = "Original Content"), adapter).fieldContent
}

private fun variationMapEntryCase() = LocalizableFieldCase(
    label = "DbBackendProductVariationMapEntry.name",
    originalValue = "Original Entry",
    hasEmptyFallback = true,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = mockk<DbBackendProductVariationMapEntry>(relaxed = true)
    every { entity.valueEntries } returns mutableListOf()
    stubDynamoOn(adapter, entity, DbBackendProductVariationMapEntry::name, dynamoValue)
    every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
        mockk<DbBackendProductVariationMapEntry.DbLocalizedData> {
            every { nameTranslation } returns translation(text)
        }
    }
    every { entity.localize(any<ProductVariationMap.Entry>(), adapter) } answers { callOriginal() }

    val proto = ProductVariationMap.Entry(name = "Original Entry", type = ProductVariationType.COLOR)
    entity.localize(proto, adapter).name
}

private fun variationMapEntryValueCase() = LocalizableFieldCase(
    label = "DbBackendProductVariationMapEntryValue.value",
    originalValue = "Original Value",
    hasEmptyFallback = true,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = mockk<DbBackendProductVariationMapEntryValue>(relaxed = true)
    stubDynamoOn(adapter, entity, DbBackendProductVariationMapEntryValue::value, dynamoValue)
    every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
        mockk<DbBackendProductVariationMapEntryValue.DbLocalizedData> {
            every { valueTranslation } returns translation(text)
        }
    }
    every { entity.localize(any<ProductVariationMap.Entry.Value>(), adapter) } answers { callOriginal() }

    entity.localize(ProductVariationMap.Entry.Value(value_ = "Original Value"), adapter).value_
}

private fun taxonomyAttributeValueCase() = LocalizableFieldCase(
    label = "DbBackendProductTaxonomyAttributeValue.strValue",
    originalValue = "Original Str",
    hasEmptyFallback = false,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = mockk<DbBackendProductTaxonomyAttributeValue>(relaxed = true)
    // `value_` is covered separately; leaving the nested definition unstubbed would resolve
    // it through the relaxed adapter and yield a mistyped DbLocalizedData.
    every { entity.taxonomyAttributeValue } returns null
    stubDynamoOn(adapter, entity, DbBackendProductTaxonomyAttributeValue::strValue, dynamoValue)
    every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
        mockk<DbBackendProductTaxonomyAttributeValue.DbLocalizedData> {
            every { strValueTranslation } returns translation(text)
        }
    }
    every { entity.localize(any<ProductTaxonomyAttributeValue>(), adapter) } answers { callOriginal() }

    val proto = ProductTaxonomyAttributeValue(strValue = "Original Str", value_ = "Original Value")
    entity.localize(proto, adapter).strValue
}

private fun nameCase() = LocalizableFieldCase(
    label = "DbBackendProduct.name",
    originalValue = ORIGINAL_NAME,
    hasEmptyFallback = true,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = stubEntity(adapter)
    stubDynamo(adapter, entity, DbBackendProduct::name, dynamoValue)
    every { adapter.getDataForLocale(entity, any()) } returns
        hibernateValue?.let { localizedData(nameText = it) }

    entity.localize(defaultProto(), adapter).name
}

private fun shortDescriptionCase() = LocalizableFieldCase(
    label = "DbBackendProduct.shortDescription",
    originalValue = ORIGINAL_SHORT_DESCRIPTION,
    hasEmptyFallback = true,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = stubEntity(adapter)
    stubDynamo(adapter, entity, DbBackendProduct::shortDescription, dynamoValue)
    // Starved so the assertion pins the short-description rungs rather than the
    // description ones the chain falls through to next.
    stubDynamo(adapter, entity, DbBackendProduct::description, null)
    every { adapter.getDataForLocale(entity, any()) } returns
        hibernateValue?.let { localizedData(shortDescriptionText = it) }

    entity.localize(defaultProto(), adapter).shortDescription
}

private fun descriptionCase() = LocalizableFieldCase(
    label = "DbBackendProduct.description",
    originalValue = ORIGINAL_DESCRIPTION,
    hasEmptyFallback = true,
) { dynamoValue, hibernateValue ->
    val adapter = stubAdapter()
    val entity = stubEntity(adapter)
    stubDynamo(adapter, entity, DbBackendProduct::description, dynamoValue)
    stubDynamo(adapter, entity, DbBackendProduct::shortDescription, null)
    every { adapter.getDataForLocale(entity, any()) } returns
        hibernateValue?.let { localizedData(descriptionText = it) }

    entity.localize(defaultProto(), adapter).description
}
