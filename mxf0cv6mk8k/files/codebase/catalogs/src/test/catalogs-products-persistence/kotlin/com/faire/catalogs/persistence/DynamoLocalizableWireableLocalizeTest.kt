package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.catalogs.persistence.entities.DbCatalogProductInformation
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslatedString
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslationEntityMapping
import com.faire.common.Descriptions
import com.faire.common.Descriptions.MAX_SHORT_DESCRIPTION_LENGTH
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableEntityToken
import com.faire.localization.TranslationSource
import com.faire.proto.data.BrandTooltip
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.reflect.KProperty1

@TagProductArea(ProductArea.TRANSLATIONS)
internal class DynamoLocalizableWireableLocalizeTest {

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

    @ParameterizedTest(name = "{0}")
    @MethodSource("emptyStringFallbackCases")
    fun `empty dynamo translation falls back to hibernate`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = "", hibernateValue = "Hibernate Value")
        assertThat(result).isEqualTo("Hibernate Value")
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("noEmptyStringFallbackCases")
    fun `empty dynamo translation is kept as-is`(case: LocalizableFieldCase) {
        val result = case.runLocalize(dynamoValue = "", hibernateValue = "Hibernate Value")
        assertThat(result).isEqualTo("")
    }

    @Test
    fun `localize truncates description exceeding max length when no short description exist`() {
        val longValue = "c".repeat(100)
        val result = runShortDescriptionLocalize(
            dynamoShortValue = null,
            dynamoDescriptionValue = longValue,
            hibernateValue = null,
            protoShortDescription = null,
        )
        assertThat(result).isEqualTo(Descriptions.truncate(longValue, MAX_SHORT_DESCRIPTION_LENGTH))
    }

    private fun runShortDescriptionLocalize(
        dynamoShortValue: String?,
        dynamoDescriptionValue: String?,
        hibernateValue: String?,
        protoShortDescription: String?,
    ): String? {
        val adapter = mockk<WireAdapter>(relaxed = true)
        // A real product, so localize runs end to end; only its variation map is stubbed, empty.
        val entity = spyk(DbCatalogProduct())
        every { entity.variationMap } returns mockk { every { entries } returns mutableListOf() }
        every { entity.shortDescription } returns protoShortDescription
        val proto = Product(shortDescription = protoShortDescription)
        every { adapter.localize(entity as DynamoLocalizable, DbCatalogProduct::shortDescription) } returns dynamoShortValue
        every { adapter.localize(entity as DynamoLocalizable, DbCatalogProduct::description) } returns dynamoDescriptionValue
        if (hibernateValue != null) {
            every { adapter.getDataForLocale(entity, any()) } returns DbCatalogProduct.DbLocalizedData().apply {
                nameTranslation = PLACEHOLDER_TRANSLATION
                shortDescriptionTranslation = buildTranslation(hibernateValue)
            }
        } else {
            every { adapter.getDataForLocale(entity, any()) } returns null
        }
        return entity.localize(proto, adapter).shortDescription
    }

    @Test
    fun `DbCatalogProductVariationMapEntry localize recursively localizes value entries`() {
        val adapter = mockk<WireAdapter>(relaxed = true)
        val entry = mockk<DbCatalogProductVariationMapEntry>(relaxed = true)
        val valueEntry = mockk<DbCatalogProductVariationMapEntryValue>(relaxed = true)
        every { entry.valueEntries } returns mutableListOf(valueEntry)
        every { adapter.localize(entry as DynamoLocalizable, DbCatalogProductVariationMapEntry::name) } returns "Localized Entry"
        every { adapter.getDataForLocale(entry, any()) } returns null
        every { adapter.localize(valueEntry as DynamoLocalizable, DbCatalogProductVariationMapEntryValue::value) } returns "Localized Value"
        every { adapter.getDataForLocale(valueEntry, any()) } returns null
        every { entry.localize(any<ProductVariationMap.Entry>(), adapter) } answers { callOriginal() }
        every { valueEntry.localize(any<ProductVariationMap.Entry.Value>(), adapter) } answers { callOriginal() }

        val proto = ProductVariationMap.Entry(
            name = "Original Entry",
            type = ProductVariationType.COLOR,
            entryValues = listOf(ProductVariationMap.Entry.Value(value_ = "Original Value")),
            values = listOf("Original Value"),
        )
        val result = entry.localize(proto, adapter)
        assertThat(result.name).isEqualTo("Localized Entry")
        assertThat(result.entryValues).hasSize(1)
        assertThat(result.entryValues[0].value_).isEqualTo("Localized Value")
        assertThat(result.values).containsExactly("Localized Value")
    }

    @Test
    fun `DbCatalogProductVariationMap localize recursively localizes entries and values`() {
        val adapter = mockk<WireAdapter>(relaxed = true)
        val map = mockk<DbCatalogProductVariationMap>(relaxed = true)
        val entry = mockk<DbCatalogProductVariationMapEntry>(relaxed = true)
        val valueEntry = mockk<DbCatalogProductVariationMapEntryValue>(relaxed = true)
        every { map.entries } returns mutableListOf(entry)
        every { entry.valueEntries } returns mutableListOf(valueEntry)
        every { adapter.localize(entry as DynamoLocalizable, DbCatalogProductVariationMapEntry::name) } returns "Localized Entry"
        every { adapter.getDataForLocale(entry, any()) } returns null
        every { adapter.localize(valueEntry as DynamoLocalizable, DbCatalogProductVariationMapEntryValue::value) } returns "Localized Value"
        every { adapter.getDataForLocale(valueEntry, any()) } returns null
        every { map.localize(any<ProductVariationMap>(), adapter) } answers { callOriginal() }
        every { entry.localize(any<ProductVariationMap.Entry>(), adapter) } answers { callOriginal() }
        every { valueEntry.localize(any<ProductVariationMap.Entry.Value>(), adapter) } answers { callOriginal() }

        val proto = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Original Entry",
                    type = ProductVariationType.COLOR,
                    entryValues = listOf(ProductVariationMap.Entry.Value(value_ = "Original Value")),
                    values = listOf("Original Value"),
                ),
            ),
        )
        val result = map.localize(proto, adapter)
        assertThat(result.entries).hasSize(1)
        assertThat(result.entries[0].name).isEqualTo("Localized Entry")
        assertThat(result.entries[0].entryValues).hasSize(1)
        assertThat(result.entries[0].entryValues[0].value_).isEqualTo("Localized Value")
        assertThat(result.entries[0].values).containsExactly("Localized Value")
    }

    @Test
    fun `DbCatalogProductCustomization localize recursively localizes allowed values by token`() {
        val adapter = mockk<WireAdapter>(relaxed = true)
        val entity = mockk<DbCatalogProductCustomization>(relaxed = true)
        val firstValue = mockk<DbCatalogProductCustomizationAllowedValue>(relaxed = true)
        val secondValue = mockk<DbCatalogProductCustomizationAllowedValue>(relaxed = true)
        val firstToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val secondToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val unmatchedToken = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()

        every { firstValue.token } returns firstToken
        every { secondValue.token } returns secondToken
        every { entity.allowedValues } returns listOf(firstValue, secondValue)
        every { adapter.localize(firstValue as DynamoLocalizable, DbCatalogProductCustomizationAllowedValue::value) } returns "Localized Small"
        every { adapter.localize(secondValue as DynamoLocalizable, DbCatalogProductCustomizationAllowedValue::value) } returns "Localized Large"
        every { adapter.getDataForLocale(entity, any()) } returns null
        every { adapter.getDataForLocale(firstValue, any()) } returns null
        every { adapter.getDataForLocale(secondValue, any()) } returns null
        every { entity.localize(any<ProductCustomization>(), adapter) } answers { callOriginal() }
        every { firstValue.localize(any<ProductCustomizationAllowedValue>(), adapter) } answers { callOriginal() }
        every { secondValue.localize(any<ProductCustomizationAllowedValue>(), adapter) } answers { callOriginal() }

        val proto = ProductCustomization(
            instructions = "Original Instructions",
            allowedValues = listOf(
                ProductCustomizationAllowedValue(token = secondToken.id, value_ = "Large"),
                ProductCustomizationAllowedValue(token = unmatchedToken.id, value_ = "Unmatched"),
                ProductCustomizationAllowedValue(token = firstToken.id, value_ = "Small"),
            ),
        )
        val result = entity.localize(proto, adapter)

        assertThat(result.allowedValues).containsExactly(
            ProductCustomizationAllowedValue(token = secondToken.id, value_ = "Localized Large"),
            ProductCustomizationAllowedValue(token = unmatchedToken.id, value_ = "Unmatched"),
            ProductCustomizationAllowedValue(token = firstToken.id, value_ = "Localized Small"),
        )
    }

    @Test
    fun `DbCatalogProductTaxonomyAttributeValue localize takes the value from wiring its taxonomy value`() {
        assertThat(localizeAttributeValue(wiredTaxonomyValue = "Localized Value").value_).isEqualTo("Localized Value")
    }

    @Test
    fun `DbCatalogProductTaxonomyAttributeValue localize keeps the proto value without a taxonomy value`() {
        assertThat(localizeAttributeValue(wiredTaxonomyValue = null).value_).isEqualTo("Raw Value")
    }

    private fun localizeAttributeValue(wiredTaxonomyValue: String?): ProductTaxonomyAttributeValue {
        val adapter = mockk<WireAdapter>(relaxed = true)
        val entity = mockk<DbCatalogProductTaxonomyAttributeValue>(relaxed = true)
        val dbTaxonomyAttributeValue = wiredTaxonomyValue?.let { text ->
            val dbValue = mockk<DbCatalogTaxonomyAttributeValue>(relaxed = true)
            every { adapter.toWire(dbValue) } returns TaxonomyAttributeValue(value_ = text)
            dbValue
        }
        every { adapter.getDataForLocale(entity, any()) } returns null
        every { adapter.localize(entity as DynamoLocalizable, DbCatalogProductTaxonomyAttributeValue::strValue) } returns null
        every { entity.taxonomyAttributeValue } returns dbTaxonomyAttributeValue
        every { entity.localize(any<ProductTaxonomyAttributeValue>(), adapter) } answers { callOriginal() }
        return entity.localize(
            ProductTaxonomyAttributeValue(strValue = "Original Str", value_ = "Raw Value"),
            adapter,
        )
    }

    @Test
    fun `a localized taxonomy type copies its resolved name into its clean name`() {
        val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
        val entity = localizingMock<DbCatalogTaxonomyType, TaxonomyType>()
        every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyType::name) } returns "Chemises"
        every { adapter.getDataForLocale(entity, any()) } returns null

        val result = entity.localize(TaxonomyType(name = "Shirts", cleanName = "Shirts"), adapter)

        assertThat(result.cleanName).isEqualTo("Chemises")
    }

    @ParameterizedTest
    @MethodSource("entityReadLocales")
    fun `taxonomy entities keep their entity text for entity-read locales`(locale: LocaleKey) {
        val adapter = taxonomyReadAdapter(locale)
        val type = localizingMock<DbCatalogTaxonomyType, TaxonomyType>()
        val attribute = localizingMock<DbCatalogTaxonomyAttribute, TaxonomyAttribute>()
        val value = localizingMock<DbCatalogTaxonomyAttributeValue, TaxonomyAttributeValue>()
        val typeProto = TaxonomyType(name = "Shirts", groupName = "Tops", cleanName = "Shirts")
        val attributeProto = TaxonomyAttribute(name = "Material", brandTooltip = BrandTooltip(message = "Pick one"))
        val valueProto = TaxonomyAttributeValue(value_ = "Cotton")

        assertThat(type.localize(typeProto, adapter)).isEqualTo(typeProto)
        assertThat(attribute.localize(attributeProto, adapter)).isEqualTo(attributeProto)
        assertThat(value.localize(valueProto, adapter)).isEqualTo(valueProto)
        verify(exactly = 0) { adapter.localize(any(), any()) }
    }

    @Test
    fun `a taxonomy attribute without a tooltip gets none from a translation`() {
        val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
        val entity = localizingMock<DbCatalogTaxonomyAttribute, TaxonomyAttribute>()
        every { adapter.localize(entity as DynamoLocalizable, any()) } returns "Traduit"
        every { adapter.getDataForLocale(entity, any()) } returns null

        assertThat(entity.localize(TaxonomyAttribute(name = "Material"), adapter).brandTooltip).isNull()
    }

    class LocalizableFieldCase(
        private val label: String,
        val originalValue: String?,
        val hasEmptyFallback: Boolean,
        private val execute: (dynamoValue: String?, hibernateValue: String?) -> String?,
    ) {
        fun runLocalize(dynamoValue: String?, hibernateValue: String?): String? =
            execute(dynamoValue, hibernateValue)

        override fun toString(): String = label
    }

    companion object {
        @JvmStatic
        fun localizableFieldCases(): List<LocalizableFieldCase> = allCases()

        @JvmStatic
        fun entityReadLocales(): List<LocaleKey> = listOf(LocaleKey.ENGLISH, LocaleKey.GIBBERISH, LocaleKey.STRING_ID)

        @JvmStatic
        fun emptyStringFallbackCases(): List<LocalizableFieldCase> =
            allCases().filter { it.hasEmptyFallback }

        @JvmStatic
        fun noEmptyStringFallbackCases(): List<LocalizableFieldCase> =
            allCases().filter { !it.hasEmptyFallback }

        private val dummyEntityMapping = mockk<DbCatalogTranslationEntityMapping>()

        private fun buildTranslation(text: String) = DbCatalogTranslation(
            localizableEntityIdentifier = LocalizableEntityToken("p_test".toToken<PRODUCT>()),
            dbEntityMapping = dummyEntityMapping,
            localeKey = com.faire.localization.LocaleKey.ENGLISH,
            dbTranslatedString = DbCatalogTranslatedString(text),
            source = TranslationSource.USER,
        )

        private fun allCases(): List<LocalizableFieldCase> = listOf(
            dbCatalogProductNameCase(),
            dbCatalogProductShortDescriptionCase(),
            dbCatalogProductDescriptionCase(),
            dbCatalogProductCustomizationCase(),
            dbCatalogProductInformationCase(),
            dbCatalogProductTaxonomyAttributeValueCase(),
            dbCatalogProductVariationMapEntryCase(),
            dbCatalogProductVariationMapEntryValueCase(),
            taxonomyTypeNameCase(),
            taxonomyTypeGroupNameCase(),
            taxonomyAttributeNameCase(),
            taxonomyAttributeBrandTooltipCase(),
            taxonomyAttributeValueCase(),
        )

        private fun taxonomyReadAdapter(locale: LocaleKey): WireAdapter {
            return mockk<WireAdapter>(relaxed = true) {
                every { getStringTranslator().getLocaleKey() } returns locale
            }
        }

        private inline fun <reified E : DynamoLocalizableWireable<V>, reified V : Message<V, *>> localizingMock(): E {
            return mockk<E>(relaxed = true) {
                every { localize(any(), any()) } answers { callOriginal() }
            }
        }

        private fun taxonomyTypeNameCase(): LocalizableFieldCase = LocalizableFieldCase(
            label = "DbCatalogTaxonomyType.name",
            originalValue = "Shirts",
            hasEmptyFallback = true,
        ) { dynamoValue, hibernateValue ->
            val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
            val entity = localizingMock<DbCatalogTaxonomyType, TaxonomyType>()
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyType::name) } returns dynamoValue
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyType::groupName) } returns null
            every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
                mockk<DbCatalogTaxonomyType.DbLocalizedData>(relaxed = true) {
                    every { nameTranslation } returns buildTranslation(text)
                }
            }
            entity.localize(TaxonomyType(name = "Shirts", groupName = "Tops"), adapter).name
        }

        private fun taxonomyTypeGroupNameCase(): LocalizableFieldCase = LocalizableFieldCase(
            label = "DbCatalogTaxonomyType.groupName",
            originalValue = "Tops",
            hasEmptyFallback = true,
        ) { dynamoValue, hibernateValue ->
            val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
            val entity = localizingMock<DbCatalogTaxonomyType, TaxonomyType>()
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyType::name) } returns null
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyType::groupName) } returns dynamoValue
            every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
                mockk<DbCatalogTaxonomyType.DbLocalizedData>(relaxed = true) {
                    every { nameTranslation } returns null
                    every { groupNameTranslation } returns buildTranslation(text)
                }
            }
            entity.localize(TaxonomyType(name = "Shirts", groupName = "Tops"), adapter).groupName
        }

        private fun taxonomyAttributeNameCase(): LocalizableFieldCase = LocalizableFieldCase(
            label = "DbCatalogTaxonomyAttribute.name",
            originalValue = "Material",
            hasEmptyFallback = true,
        ) { dynamoValue, hibernateValue ->
            val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
            val entity = localizingMock<DbCatalogTaxonomyAttribute, TaxonomyAttribute>()
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyAttribute::name) } returns dynamoValue
            every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
                mockk<DbCatalogTaxonomyAttribute.DbLocalizedData>(relaxed = true) {
                    every { nameTranslation } returns buildTranslation(text)
                }
            }
            entity.localize(TaxonomyAttribute(name = "Material"), adapter).name
        }

        private fun taxonomyAttributeBrandTooltipCase(): LocalizableFieldCase = LocalizableFieldCase(
            label = "DbCatalogTaxonomyAttribute.brandTooltipMessage",
            originalValue = "Pick one",
            hasEmptyFallback = true,
        ) { dynamoValue, hibernateValue ->
            val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
            val entity = localizingMock<DbCatalogTaxonomyAttribute, TaxonomyAttribute>()
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyAttribute::name) } returns null
            every {
                adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyAttribute::brandTooltipMessage)
            } returns dynamoValue
            every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
                mockk<DbCatalogTaxonomyAttribute.DbLocalizedData>(relaxed = true) {
                    every { nameTranslation } returns null
                    every { brandTooltipMessageTranslation } returns buildTranslation(text)
                }
            }
            val proto = TaxonomyAttribute(name = "Material", brandTooltip = BrandTooltip(message = "Pick one"))
            entity.localize(proto, adapter).brandTooltip?.message
        }

        private fun taxonomyAttributeValueCase(): LocalizableFieldCase = LocalizableFieldCase(
            label = "DbCatalogTaxonomyAttributeValue.value",
            originalValue = "Cotton",
            hasEmptyFallback = true,
        ) { dynamoValue, hibernateValue ->
            val adapter = taxonomyReadAdapter(LocaleKey.FRENCH)
            val entity = localizingMock<DbCatalogTaxonomyAttributeValue, TaxonomyAttributeValue>()
            every { adapter.localize(entity as DynamoLocalizable, DbCatalogTaxonomyAttributeValue::value) } returns dynamoValue
            every { adapter.getDataForLocale(entity, any()) } returns hibernateValue?.let { text ->
                mockk<DbCatalogTaxonomyAttributeValue.DbLocalizedData>(relaxed = true) {
                    every { valueTranslation } returns buildTranslation(text)
                }
            }
            entity.localize(TaxonomyAttributeValue(value_ = "Cotton"), adapter).value_
        }

        private val PLACEHOLDER_TRANSLATION = buildTranslation("placeholder")

        private fun dbCatalogProductNameCase() = catalogProductFieldCase(
            fieldName = "name",
            originalValue = "Original Name",
            entityProperty = DbCatalogProduct::name,
            extractField = { it.name },
            buildHibernateData = { text ->
                DbCatalogProduct.DbLocalizedData().apply {
                    nameTranslation = buildTranslation(text)
                }
            },
            hasEmptyFallback = true,
        )

        private fun dbCatalogProductShortDescriptionCase() = catalogProductFieldCase(
            fieldName = "shortDescription",
            originalValue = "Original Short Desc",
            entityProperty = DbCatalogProduct::shortDescription,
            extractField = { it.shortDescription },
            buildHibernateData = { text ->
                DbCatalogProduct.DbLocalizedData().apply {
                    nameTranslation = PLACEHOLDER_TRANSLATION
                    shortDescriptionTranslation = buildTranslation(text)
                }
            },
            hasEmptyFallback = true,
        )

        private fun dbCatalogProductDescriptionCase() = catalogProductFieldCase(
            fieldName = "description",
            originalValue = "Original Desc",
            entityProperty = DbCatalogProduct::description,
            extractField = { it.description },
            buildHibernateData = { text ->
                DbCatalogProduct.DbLocalizedData().apply {
                    nameTranslation = PLACEHOLDER_TRANSLATION
                    descriptionTranslation = buildTranslation(text)
                }
            },
            hasEmptyFallback = true,
        )

        private fun catalogProductFieldCase(
            fieldName: String,
            originalValue: String,
            entityProperty: KProperty1<DbCatalogProduct, *>,
            extractField: (Product) -> String?,
            buildHibernateData: (String) -> DbCatalogProduct.DbLocalizedData,
            hasEmptyFallback: Boolean,
        ): LocalizableFieldCase {
            val proto = Product(
                name = "Original Name",
                shortDescription = "Original Short Desc",
                description = "Original Desc",
            )
            return LocalizableFieldCase(
                label = "DbCatalogProduct.$fieldName",
                originalValue = originalValue,
                hasEmptyFallback = hasEmptyFallback,
            ) { dynamoValue, hibernateValue ->
                val adapter = mockk<WireAdapter>(relaxed = true)
                val entity = spyk(DbCatalogProduct())
                every { entity.variationMap } returns mockk { every { entries } returns mutableListOf() }
                every { entity.shortDescription } returns proto.shortDescription
                every { adapter.localize(entity as DynamoLocalizable, entityProperty) } returns dynamoValue
                if (hibernateValue != null) {
                    every { adapter.getDataForLocale(entity, any()) } returns buildHibernateData(hibernateValue)
                } else {
                    every { adapter.getDataForLocale(entity, any()) } returns null
                }
                extractField(entity.localize(proto, adapter))
            }
        }

        private fun dbCatalogProductCustomizationCase(): LocalizableFieldCase {
            val proto = ProductCustomization(instructions = "Original Instructions")
            return LocalizableFieldCase(
                label = "DbCatalogProductCustomization.instructions",
                originalValue = "Original Instructions",
                hasEmptyFallback = true,
            ) { dynamoValue, hibernateValue ->
                val adapter = mockk<WireAdapter>(relaxed = true)
                val entity = mockk<DbCatalogProductCustomization>(relaxed = true)
                every { adapter.localize(entity as DynamoLocalizable, DbCatalogProductCustomization::instructions) } returns dynamoValue
                if (hibernateValue != null) {
                    val data = DbCatalogProductCustomization.DbLocalizedData().apply {
                        instructionsTranslation = buildTranslation(hibernateValue)
                    }
                    every { adapter.getDataForLocale(entity, any()) } returns data
                } else {
                    every { adapter.getDataForLocale(entity, any()) } returns null
                }
                every { entity.localize(any<ProductCustomization>(), adapter) } answers { callOriginal() }
                entity.localize(proto, adapter).instructions
            }
        }

        private fun dbCatalogProductInformationCase(): LocalizableFieldCase {
            val proto = ProductInformation(fieldContent = "Original Content")
            return LocalizableFieldCase(
                label = "DbCatalogProductInformation.fieldContent",
                originalValue = "Original Content",
                hasEmptyFallback = false,
            ) { dynamoValue, hibernateValue ->
                val adapter = mockk<WireAdapter>(relaxed = true)
                val entity = mockk<DbCatalogProductInformation>(relaxed = true)
                every { adapter.localize(entity as DynamoLocalizable, DbCatalogProductInformation::fieldContent) } returns dynamoValue
                if (hibernateValue != null) {
                    val data = DbCatalogProductInformation.DbLocalizedData().apply {
                        fieldContentTranslation = buildTranslation(hibernateValue)
                    }
                    every { adapter.getDataForLocale(entity, any()) } returns data
                } else {
                    every { adapter.getDataForLocale(entity, any()) } returns null
                }
                every { entity.localize(any<ProductInformation>(), adapter) } answers { callOriginal() }
                entity.localize(proto, adapter).fieldContent
            }
        }

        private fun dbCatalogProductTaxonomyAttributeValueCase(): LocalizableFieldCase {
            val proto = ProductTaxonomyAttributeValue(strValue = "Original Value")
            return LocalizableFieldCase(
                label = "DbCatalogProductTaxonomyAttributeValue.strValue",
                originalValue = "Original Value",
                hasEmptyFallback = false,
            ) { dynamoValue, hibernateValue ->
                val adapter = mockk<WireAdapter>(relaxed = true)
                val entity = mockk<DbCatalogProductTaxonomyAttributeValue>(relaxed = true)
                // value_ is covered separately; leaving this unstubbed would wire a relaxed nested taxonomy value.
                every { entity.taxonomyAttributeValue } returns null
                every { adapter.localize(entity as DynamoLocalizable, DbCatalogProductTaxonomyAttributeValue::strValue) } returns dynamoValue
                if (hibernateValue != null) {
                    val data = DbCatalogProductTaxonomyAttributeValue.DbLocalizedData().apply {
                        strValueTranslation = buildTranslation(hibernateValue)
                    }
                    every { adapter.getDataForLocale(entity, any()) } returns data
                } else {
                    every { adapter.getDataForLocale(entity, any()) } returns null
                }
                every { entity.localize(any<ProductTaxonomyAttributeValue>(), adapter) } answers { callOriginal() }
                entity.localize(proto, adapter).strValue
            }
        }

        private fun dbCatalogProductVariationMapEntryCase(): LocalizableFieldCase {
            val proto = ProductVariationMap.Entry(
                name = "Original Name",
                type = ProductVariationType.COLOR,
            )
            return LocalizableFieldCase(
                label = "DbCatalogProductVariationMapEntry.name",
                originalValue = "Original Name",
                hasEmptyFallback = true,
            ) { dynamoValue, hibernateValue ->
                val adapter = mockk<WireAdapter>(relaxed = true)
                val entity = mockk<DbCatalogProductVariationMapEntry>(relaxed = true)
                every { adapter.localize(entity as DynamoLocalizable, DbCatalogProductVariationMapEntry::name) } returns dynamoValue
                if (hibernateValue != null) {
                    val data = DbCatalogProductVariationMapEntry.DbLocalizedData().apply {
                        nameTranslation = buildTranslation(hibernateValue)
                    }
                    every { adapter.getDataForLocale(entity, any()) } returns data
                } else {
                    every { adapter.getDataForLocale(entity, any()) } returns null
                }
                every { entity.localize(any<ProductVariationMap.Entry>(), adapter) } answers { callOriginal() }
                entity.localize(proto, adapter).name
            }
        }

        private fun dbCatalogProductVariationMapEntryValueCase(): LocalizableFieldCase {
            val proto = ProductVariationMap.Entry.Value(value_ = "Original Value")
            return LocalizableFieldCase(
                label = "DbCatalogProductVariationMapEntryValue.value",
                originalValue = "Original Value",
                hasEmptyFallback = true,
            ) { dynamoValue, hibernateValue ->
                val adapter = mockk<WireAdapter>(relaxed = true)
                val entity = mockk<DbCatalogProductVariationMapEntryValue>(relaxed = true)
                every { adapter.localize(entity as DynamoLocalizable, DbCatalogProductVariationMapEntryValue::value) } returns dynamoValue
                if (hibernateValue != null) {
                    val data = DbCatalogProductVariationMapEntryValue.DbLocalizedData().apply {
                        valueTranslation = buildTranslation(hibernateValue)
                    }
                    every { adapter.getDataForLocale(entity, any()) } returns data
                } else {
                    every { adapter.getDataForLocale(entity, any()) } returns null
                }
                every { entity.localize(any<ProductVariationMap.Entry.Value>(), adapter) } answers { callOriginal() }
                entity.localize(proto, adapter).value_
            }
        }
    }
}
