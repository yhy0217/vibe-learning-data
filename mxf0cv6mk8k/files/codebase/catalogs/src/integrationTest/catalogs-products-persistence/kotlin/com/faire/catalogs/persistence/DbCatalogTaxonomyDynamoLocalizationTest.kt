package com.faire.catalogs.persistence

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
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.event.ServiceEventFixture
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
import com.faire.products.taxonomy.createTaxonomyAttribute
import com.faire.products.taxonomy.createTaxonomyAttributeLocalizedData
import com.faire.products.taxonomy.createTaxonomyAttributeValue
import com.faire.products.taxonomy.createTaxonomyAttributeValueLocalizedData
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.createTaxonomyTypeLocalizedData
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.TaxonomyType
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.localization.Translation as ReplicatedTranslation

@MiskTest(startService = true)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class DbCatalogTaxonomyDynamoLocalizationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var clock: TestClock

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

    private lateinit var typeToken: Token<TAXONOMY_TYPE>
    private lateinit var attributeToken: Token<TAXONOMY_ATTRIBUTE>
    private lateinit var valueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>

    @BeforeEach
    fun setup() {
        typeToken = serviceEventFixture.createTaxonomyType(
            name = "Candles",
            groupName = "Home",
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            groupNameLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        attributeToken = serviceEventFixture.createTaxonomyAttribute(
            name = "Material",
            type = TaxonomyAttributeType.SELECT_CONSTRAINED_STRING,
            brandTooltipMessage = "Pick one",
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
            brandTooltipMessageLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        valueToken = serviceEventFixture.createTaxonomyAttributeValue(
            value = "Cotton",
            attributeToken = attributeToken,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        ).token
        for ((locale, prefix) in mapOf(LocaleKey.FRENCH to "crdb-french", LocaleKey.ENGLISH to "crdb-english")) {
            serviceEventFixture.createTaxonomyTypeLocalizedData(
                taxonomyTypeToken = typeToken,
                localeKey = locale,
                nameTranslation = ReplicatedTranslation.userProvided("$prefix:Candles"),
                groupNameTranslation = ReplicatedTranslation.userProvided("$prefix:Home"),
            )
            serviceEventFixture.createTaxonomyAttributeLocalizedData(
                token = attributeToken,
                localeKey = locale,
                nameTranslation = ReplicatedTranslation.userProvided("$prefix:Material"),
                tooltipTranslation = ReplicatedTranslation.userProvided("$prefix:Pick one"),
            )
            serviceEventFixture.createTaxonomyAttributeValueLocalizedData(
                token = valueToken,
                localeKey = locale,
                valueTranslation = ReplicatedTranslation.userProvided("$prefix:Cotton"),
            )
        }
    }

    @Test
    fun `with the toggles on, a non-English locale reads each taxonomy root from Dynamo`() {
        seedFrenchDynamoTranslations()

        val wired = wireAll(LocaleKey.FRENCH)

        assertThat(wired.type).isEqualTo(
            TaxonomyType(
                token = typeToken.id,
                name = "dynamo:Candles",
                groupName = "dynamo:Home",
                cleanName = "dynamo:Candles",
            ),
        )
        assertThat(wired.attribute.name).isEqualTo("dynamo:Material")
        assertThat(wired.attribute.brandTooltip?.message).isEqualTo("dynamo:Pick one")
        assertThat(wired.value.value_).isEqualTo("dynamo:Cotton")
    }

    @Test
    fun `with the toggles on, a Dynamo miss falls back to the CRDB translation`() {
        val wired = wireAll(LocaleKey.FRENCH)

        assertThat(wired.type.name).isEqualTo("crdb-french:Candles")
        assertThat(wired.type.groupName).isEqualTo("crdb-french:Home")
        assertThat(wired.attribute.name).isEqualTo("crdb-french:Material")
        assertThat(wired.attribute.brandTooltip?.message).isEqualTo("crdb-french:Pick one")
        assertThat(wired.value.value_).isEqualTo("crdb-french:Cotton")
    }

    @Test
    fun `with the toggles off, reads keep the CRDB translations`() {
        seedFrenchDynamoTranslations()
        setToggles(types = false, attributes = false)

        val wired = wireAll(LocaleKey.FRENCH)

        assertThat(wired.type.name).isEqualTo("crdb-french:Candles")
        assertThat(wired.attribute.name).isEqualTo("crdb-french:Material")
        assertThat(wired.value.value_).isEqualTo("crdb-french:Cotton")
    }

    @Test
    fun `with only the type toggle off, the type reads CRDB while attributes and values read Dynamo`() {
        seedFrenchDynamoTranslations()
        setToggles(types = false, attributes = true)

        val wired = wireAll(LocaleKey.FRENCH)

        assertThat(wired.type.name).isEqualTo("crdb-french:Candles")
        assertThat(wired.type.groupName).isEqualTo("crdb-french:Home")
        assertThat(wired.attribute.name).isEqualTo("dynamo:Material")
        assertThat(wired.attribute.brandTooltip?.message).isEqualTo("dynamo:Pick one")
        assertThat(wired.value.value_).isEqualTo("dynamo:Cotton")
    }

    @Test
    fun `with only the attribute toggle off, attributes and values read CRDB while the type reads Dynamo`() {
        seedFrenchDynamoTranslations()
        setToggles(types = true, attributes = false)

        val wired = wireAll(LocaleKey.FRENCH)

        assertThat(wired.type.name).isEqualTo("dynamo:Candles")
        assertThat(wired.type.groupName).isEqualTo("dynamo:Home")
        assertThat(wired.attribute.name).isEqualTo("crdb-french:Material")
        assertThat(wired.attribute.brandTooltip?.message).isEqualTo("crdb-french:Pick one")
        assertThat(wired.value.value_).isEqualTo("crdb-french:Cotton")
    }

    @Test
    fun `with the toggles on, English reads the entity columns instead of the English localized rows`() {
        val wired = wireAll(LocaleKey.ENGLISH)

        assertThat(wired.type.name).isEqualTo("Candles")
        assertThat(wired.type.groupName).isEqualTo("Home")
        assertThat(wired.attribute.name).isEqualTo("Material")
        assertThat(wired.attribute.brandTooltip?.message).isEqualTo("Pick one")
        assertThat(wired.value.value_).isEqualTo("Cotton")

        setToggles(types = false, attributes = false)
        assertThat(wireAll(LocaleKey.ENGLISH).type.name).isEqualTo("crdb-english:Candles")
    }

    private fun setToggles(types: Boolean, attributes: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_TYPES_IN_CATALOGS_261130, types)
        settingsMutator.writeSingleValue(
            ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130,
            attributes,
        )
    }

    private fun wireAll(locale: LocaleKey): WiredTaxonomy {
        return transactor.callPrimary { session ->
            WiredTaxonomy(
                type = dynamoLocalizableWireAdapterFactory.create(locale)
                    .toWire(TaxonomyTypeQueries.getTypeByTokenOrNull(session, typeToken)!!),
                attribute = dynamoLocalizableWireAdapterFactory.create(locale)
                    .toWire(TaxonomyAttributeQueries.findByToken(session, attributeToken)),
                value = dynamoLocalizableWireAdapterFactory.create(locale)
                    .toWire(TaxonomyAttributeValueQueries.findByToken(session, valueToken)),
            )
        }
    }

    private fun seedFrenchDynamoTranslations() {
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

private class WiredTaxonomy(
    val type: TaxonomyType,
    val attribute: TaxonomyAttribute,
    val value: TaxonomyAttributeValue,
)
