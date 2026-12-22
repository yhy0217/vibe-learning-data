package com.faire.catalogs.persistence

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.TRANSLATIONS
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.DynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyType
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.localization.Translation as ReplicatedTranslation

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogProductNestedTaxonomyLocalizationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var extractor: LocalizableStringExtractor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productTaxonomyAttributeValueFactory: DbCatalogProductTaxonomyAttributeValue.Factory

    private lateinit var brand: BrandEvent
    private lateinit var typeToken: Token<TAXONOMY_TYPE>
    private lateinit var attributeToken: Token<TAXONOMY_ATTRIBUTE>
    private lateinit var valueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        typeToken = serviceEventFixture.createTaxonomyType(
            name = "Candles",
            groupName = "Home",
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyTypeLocalizedData(
            taxonomyTypeToken = typeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = ReplicatedTranslation.userProvided("crdb:Candles"),
            groupNameTranslation = ReplicatedTranslation.userProvided("crdb:Home"),
        )
        attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyAttributeLocalizedData(
            token = attributeToken,
            localeKey = LocaleKey.FRENCH,
            nameTranslation = ReplicatedTranslation.userProvided("crdb:Material"),
            tooltipTranslation = ReplicatedTranslation.userProvided("crdb:Tooltip"),
        )
        valueToken = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Cotton",
            attributeToken = attributeToken,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
            token = valueToken,
            localeKey = LocaleKey.FRENCH,
            valueTranslation = ReplicatedTranslation.userProvided("crdb:Cotton"),
        )

        productToken = productBuilderProvider.get()
            .setTaxonomyType(TaxonomyType(token = typeToken.id))
            .build(brand)
            .token!!
            .toToken<PRODUCT>()
        transactor.callPrimary { session ->
            productTaxonomyAttributeValueFactory.createConstrainedProductTaxonomyAttributeValue(
                session = session,
                dbTaxonomyAttributeValue = TaxonomyAttributeValueQueries.findByToken(session, valueToken),
                dbProduct = ProductQueries.findByToken(session, productToken),
                source = ProductAttributeValueSource.BRAND_TAG,
            )
        }
        seedFrenchDynamoTaxonomyTranslations()
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a Dynamo-localized product reads its nested taxonomy from Dynamo when the taxonomy toggles are on`() {
        assertThat(nestedTaxonomyText(wireProduct(LocaleKey.FRENCH))).isEqualTo(
            NestedTaxonomyText(
                type = "dynamo:Candles",
                groupName = "dynamo:Home",
                attribute = "dynamo:Material",
                value = "dynamo:Cotton",
            ),
        )

        settingsMutator.writeSingleValue(DISABLE_LOCALIZATION_KEY_INDEX_IN_CATALOGS_261016, true)
        assertThat(nestedTaxonomyText(wireProduct(LocaleKey.FRENCH)).type).isEqualTo("dynamo:Candles")
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `a Dynamo-localized product keeps CRDB taxonomy text while the taxonomy toggles are off`() {
        setTaxonomyToggles(enabled = false)

        assertThat(nestedTaxonomyText(wireProduct(LocaleKey.FRENCH))).isEqualTo(
            NestedTaxonomyText(
                type = "crdb:Candles",
                groupName = "crdb:Home",
                attribute = "crdb:Material",
                value = "crdb:Cotton",
            ),
        )
    }

    @Test
    @RunJobs([TRANSLATIONS])
    fun `English reads the nested taxonomy entity columns`() {
        assertThat(nestedTaxonomyText(wireProduct(LocaleKey.ENGLISH))).isEqualTo(
            NestedTaxonomyText(
                type = "Candles",
                groupName = "Home",
                attribute = "Material",
                value = "Cotton",
            ),
        )
    }

    private fun setTaxonomyToggles(enabled: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, enabled)
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            enabled,
        )
    }

    private fun wireProduct(locale: LocaleKey): Product {
        return transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dynamoLocalizableWireAdapterFactory.create(locale).toWire(dbProduct)
        }
    }

    private fun nestedTaxonomyText(product: Product): NestedTaxonomyText {
        val attributeValues = product.attributeValues.single()
        return NestedTaxonomyText(
            type = product.taxonomyType?.name,
            groupName = product.taxonomyType?.groupName,
            attribute = attributeValues.attribute?.name,
            value = attributeValues.values.single().value_,
        )
    }

    private fun seedFrenchDynamoTaxonomyTranslations() {
        transactor.callPrimary { session ->
            val entities = listOf<DynamoLocalizable>(
                TaxonomyTypeQueries.getTypeByTokenOrNull(session, typeToken)!!,
                TaxonomyAttributeQueries.findByToken(session, attributeToken),
                TaxonomyAttributeValueQueries.findByToken(session, valueToken),
            )
            for (entity in entities) {
                for ((stringId, sourceText) in extractor.extract(entity)) {
                    localizationDataWriter.createOrUpdateTranslation(
                        stringId = stringId,
                        sourceText = sourceText,
                        sourceLocale = LocaleKey.ENGLISH,
                        translation = Translation(
                            text = "dynamo:$sourceText",
                            source = TranslationSource.FAKE,
                            locale = LocaleKey.FRENCH,
                            state = State.TRANSLATED,
                            createdAt = clock.currentInstant(),
                            updatedAt = clock.currentInstant(),
                        ),
                    )
                }
            }
        }
    }
}

private data class NestedTaxonomyText(
    val type: String?,
    val groupName: String?,
    val attribute: String?,
    val value: String?,
)
