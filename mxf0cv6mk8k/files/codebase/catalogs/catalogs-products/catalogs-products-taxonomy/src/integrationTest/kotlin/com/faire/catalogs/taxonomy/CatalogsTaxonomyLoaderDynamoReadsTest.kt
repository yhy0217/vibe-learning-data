package com.faire.catalogs.taxonomy

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.seedMap
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeAttributeValue
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.TaxonomyAttributeAndValues
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyType
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.BaseTaxonomyLoader
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class CatalogsTaxonomyLoaderDynamoReadsTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(RecordingLocalizationDataAccessorModule)

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var taxonomyLoader: BaseTaxonomyLoader

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dynamoTranslationSeeder: TaxonomyDynamoTranslationSeeder

    @Inject
    private lateinit var localizationDataAccessor: RecordingLocalizationDataAccessor

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var typeToken: Token<TAXONOMY_TYPE>
    private lateinit var attributeToken: Token<TAXONOMY_ATTRIBUTE>
    private lateinit var valueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>

    @BeforeEach
    fun setUp() {
        typeToken = serviceEventFixture.createTaxonomyType(
            name = "Candles",
            groupName = "Home",
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        valueToken = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Cotton",
            attributeToken = attributeToken,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyTypeAttributeValue(
            taxonomyTypeToken = typeToken,
            taxonomyAttributeToken = attributeToken,
            taxonomyAttributeValueToken = valueToken,
        )
        for ((locale, prefix) in mapOf(LocaleKey.FRENCH to "crdb", LocaleKey.ENGLISH to "crdb-english")) {
            serviceEventFixture.createTaxonomyTypeLocalizedData(
                taxonomyTypeToken = typeToken,
                localeKey = locale,
                nameTranslation = Translation.userProvided("$prefix:Candles"),
                groupNameTranslation = Translation.userProvided("$prefix:Home"),
            )
            serviceEventFixture.createTaxonomyAttributeLocalizedData(
                token = attributeToken,
                localeKey = locale,
                nameTranslation = Translation.userProvided("$prefix:Material"),
                tooltipTranslation = Translation.userProvided("$prefix:Tooltip"),
            )
            serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
                token = valueToken,
                localeKey = locale,
                valueTranslation = Translation.userProvided("$prefix:Cotton"),
            )
        }
    }

    @Test
    fun `all types read Dynamo text in one batched read with the types toggle on`() {
        seedFrenchDynamoTranslations()
        localizationDataAccessor.clear()

        val type = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAllTypes() }.single { it.token == typeToken.id }

        assertThat(type).isEqualTo(
            TaxonomyType(
                token = typeToken.id,
                name = "dynamo:Candles",
                groupName = "dynamo:Home",
                cleanName = "dynamo:Candles",
            ),
        )
        assertThat(localizationDataAccessor.batchedReads).isEqualTo(1)
        assertThat(localizationDataAccessor.perRootReads).isEqualTo(0)
    }

    @Test
    fun `all types keep CRDB text and read no Dynamo with the types toggle off`() {
        seedFrenchDynamoTranslations()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, false)
        localizationDataAccessor.clear()

        val type = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAllTypes() }.single { it.token == typeToken.id }

        assertThat(type.name).isEqualTo("crdb:Candles")
        assertThat(type.groupName).isEqualTo("crdb:Home")
        assertThat(localizationDataAccessor.batchedReads + localizationDataAccessor.perRootReads).isEqualTo(0)
    }

    @Test
    fun `all types fall back to CRDB text when Dynamo has none`() {
        val type = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAllTypes() }.single { it.token == typeToken.id }

        assertThat(type.name).isEqualTo("crdb:Candles")
        assertThat(type.groupName).isEqualTo("crdb:Home")
    }

    @Test
    fun `all types read entity columns in English without reading Dynamo`() {
        seedFrenchDynamoTranslations()
        localizationDataAccessor.clear()

        val type = inLocale(LocaleKey.ENGLISH) { taxonomyLoader.getAllTypes() }.single { it.token == typeToken.id }

        assertThat(type.name).isEqualTo("Candles")
        assertThat(type.groupName).isEqualTo("Home")
        assertThat(localizationDataAccessor.batchedReads + localizationDataAccessor.perRootReads).isEqualTo(0)
    }

    @Test
    fun `fully qualified type lookup reads Dynamo text with the types toggle on`() {
        seedFrenchDynamoTranslations()

        val type = taxonomyLoader.getFullyQualifiedTaxonomyTypeOrNull(
            taxonomyType = TaxonomyType(token = typeToken.id),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(type?.name).isEqualTo("dynamo:Candles")
    }

    @Test
    fun `fully qualified type lookup keeps CRDB text with the types toggle off`() {
        seedFrenchDynamoTranslations()
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, false)

        val type = taxonomyLoader.getFullyQualifiedTaxonomyTypeOrNull(
            taxonomyType = TaxonomyType(token = typeToken.id),
            localeKey = LocaleKey.FRENCH,
        )

        assertThat(type?.name).isEqualTo("crdb:Candles")
    }

    @Test
    fun `all attributes and values read Dynamo text in one batched read with the attributes toggle on`() {
        seedFrenchDynamoTranslations()
        localizationDataAccessor.clear()

        val attributeAndValues = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAllAttributesAndValues() }
            .single { it.attribute?.token == attributeToken.id }

        assertThat(attributeAndValues.texts()).isEqualTo(prefixedAttributeTexts("dynamo"))
        assertThat(localizationDataAccessor.batchedReads).isEqualTo(1)
        assertThat(localizationDataAccessor.perRootReads).isEqualTo(0)
    }

    @Test
    fun `all attributes and values keep CRDB text and read no Dynamo with the attributes toggle off`() {
        seedFrenchDynamoTranslations()
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            false,
        )
        localizationDataAccessor.clear()

        val attributeAndValues = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAllAttributesAndValues() }
            .single { it.attribute?.token == attributeToken.id }

        assertThat(attributeAndValues.texts()).isEqualTo(prefixedAttributeTexts("crdb"))
        assertThat(localizationDataAccessor.batchedReads + localizationDataAccessor.perRootReads).isEqualTo(0)
    }

    @Test
    fun `attribute and values read Dynamo text in one Dynamo read`() {
        seedFrenchDynamoTranslations()
        localizationDataAccessor.clear()

        val attributeAndValues = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAttributeAndValues(attributeToken) }

        assertThat(attributeAndValues.texts()).isEqualTo(prefixedAttributeTexts("dynamo"))
        assertThat(localizationDataAccessor.batchedReads + localizationDataAccessor.perRootReads).isEqualTo(1)
    }

    @Test
    fun `attribute and values fall back to CRDB text when Dynamo has none`() {
        val attributeAndValues = inLocale(LocaleKey.FRENCH) { taxonomyLoader.getAttributeAndValues(attributeToken) }

        assertThat(attributeAndValues.texts()).isEqualTo(prefixedAttributeTexts("crdb"))
    }

    @Test
    fun `attribute and values read entity columns in English without reading Dynamo`() {
        seedFrenchDynamoTranslations()
        localizationDataAccessor.clear()

        val attributeAndValues = inLocale(LocaleKey.ENGLISH) { taxonomyLoader.getAttributeAndValues(attributeToken) }

        assertThat(attributeAndValues.texts()).isEqualTo(prefixedAttributeTexts(prefix = null))
        assertThat(localizationDataAccessor.batchedReads + localizationDataAccessor.perRootReads).isEqualTo(0)
    }

    @Test
    fun `brand-sourced attributes for types read Dynamo text in one Dynamo read per attribute`() {
        seedFrenchDynamoTranslations()
        localizationDataAccessor.clear()

        val attributesByType = inLocale(LocaleKey.FRENCH) {
            taxonomyLoader.getAllBrandSourcedAttributesAndValuesForTypes(listOf(typeToken))
        }

        assertThat(attributesByType.getValue(typeToken).single().texts())
            .isEqualTo(prefixedAttributeTexts("dynamo"))
        assertThat(localizationDataAccessor.batchedReads + localizationDataAccessor.perRootReads).isEqualTo(1)
    }

    @Test
    fun `product attribute values keep CRDB text with the attributes toggle off`() {
        seedFrenchDynamoTranslations()
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            false,
        )

        val productAttributeValues = inLocale(LocaleKey.FRENCH) {
            taxonomyLoader.getProductAttributeValues(attributeToken)
        }

        assertThat(productAttributeValues.attribute?.name).isEqualTo("crdb:Material")
        assertThat(productAttributeValues.values.map { it.value_ }).containsExactly("crdb:Cotton")
    }

    private fun seedFrenchDynamoTranslations() {
        dynamoTranslationSeeder.seed(LocaleKey.FRENCH, textPrefix = "dynamo") { session ->
            listOf(
                TaxonomyTypeQueries.getTypeByTokenOrNull(session, typeToken)!!,
                TaxonomyAttributeQueries.findByToken(session, attributeToken),
                TaxonomyAttributeValueQueries.findByToken(session, valueToken),
            )
        }
    }

    private fun <T> inLocale(localeKey: LocaleKey, block: () -> T): T {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = localeKey.seedMap(),
        ) {
            block()
        }
    }
}

private data class AttributeTexts(val name: String?, val values: List<String?>)

private fun prefixedAttributeTexts(prefix: String?): AttributeTexts {
    val textPrefix = prefix?.let { "$it:" }.orEmpty()
    return AttributeTexts(name = "${textPrefix}Material", values = listOf("${textPrefix}Cotton"))
}

private fun TaxonomyAttributeAndValues.texts(): AttributeTexts {
    return AttributeTexts(name = attribute?.name, values = values.map { it.value_ })
}
