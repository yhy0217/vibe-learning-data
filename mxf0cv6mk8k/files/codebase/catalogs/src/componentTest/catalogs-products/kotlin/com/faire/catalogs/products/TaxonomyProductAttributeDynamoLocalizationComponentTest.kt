package com.faire.catalogs.products

import com.faire.catalogs.CatalogsBuildersComponentTestModule
import com.faire.catalogs.persistence.queries.TaxonomyAttributeQueries
import com.faire.catalogs.persistence.queries.TaxonomyAttributeValueQueries
import com.faire.catalogs.settings.CatalogsTranslatedStringsSettings.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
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
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.localization.Translation as ReplicatedTranslation

@MiskTest(startService = false)
@TagProductArea(ProductArea.TRANSLATIONS)
internal class TaxonomyProductAttributeDynamoLocalizationComponentTest {
    @MiskTestModule
    private val module = CatalogsBuildersComponentTestModule

    @Inject
    private lateinit var clock: Clock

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

    private lateinit var attributeToken: Token<TAXONOMY_ATTRIBUTE>
    private lateinit var valueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>

    @BeforeEach
    fun setup() {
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
        for ((locale, prefix) in mapOf(LocaleKey.FRENCH to "crdb-french", LocaleKey.ENGLISH to "crdb-english")) {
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
    fun `with the attribute toggle on, product attribute name and value read Dynamo`() {
        seedFrenchDynamoTranslations()
        setAttributeToggle(enabled = true)

        val wired = wireProductAttribute(LocaleKey.FRENCH)

        assertThat(wired.attributeName).isEqualTo("dynamo:Material")
        assertThat(wired.value).isEqualTo("dynamo:Cotton")
    }

    @Test
    fun `with the attribute toggle on, a Dynamo miss falls back to the CRDB translation`() {
        setAttributeToggle(enabled = true)

        val wired = wireProductAttribute(LocaleKey.FRENCH)

        assertThat(wired.attributeName).isEqualTo("crdb-french:Material")
        assertThat(wired.value).isEqualTo("crdb-french:Cotton")
    }

    @Test
    fun `with the attribute toggle off, product attribute name and value keep the CRDB translation`() {
        seedFrenchDynamoTranslations()
        setAttributeToggle(enabled = false)

        val wired = wireProductAttribute(LocaleKey.FRENCH)

        assertThat(wired.attributeName).isEqualTo("crdb-french:Material")
        assertThat(wired.value).isEqualTo("crdb-french:Cotton")
    }

    @Test
    fun `English reads the entity columns with the toggle on and the English localized rows with it off`() {
        setAttributeToggle(enabled = true)
        val toggleOn = wireProductAttribute(LocaleKey.ENGLISH)

        setAttributeToggle(enabled = false)
        val toggleOff = wireProductAttribute(LocaleKey.ENGLISH)

        assertThat(toggleOn).isEqualTo(WiredProductAttribute(attributeName = "Material", value = "Cotton"))
        assertThat(toggleOff).isEqualTo(
            WiredProductAttribute(attributeName = "crdb-english:Material", value = "crdb-english:Cotton"),
        )
    }

    private fun setAttributeToggle(enabled: Boolean) {
        settingsMutator.writeSingleValue(ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_CATALOGS_261130, enabled)
    }

    private fun wireProductAttribute(locale: LocaleKey): WiredProductAttribute {
        return transactor.callPrimaryReadOnly { session ->
            WiredProductAttribute(
                attributeName = TaxonomyAttributeQueries.findByToken(session, attributeToken)
                    .toProductTaxonomyAttribute(dynamoLocalizableWireAdapterFactory.create(locale))
                    .name,
                value = TaxonomyAttributeValueQueries.findByToken(session, valueToken)
                    .toProductTaxonomyAttributeValue(dynamoLocalizableWireAdapterFactory.create(locale))
                    .value_,
            )
        }
    }

    private fun seedFrenchDynamoTranslations() {
        transactor.callPrimary { session ->
            val entities = listOf<DynamoLocalizable>(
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

private data class WiredProductAttribute(
    val attributeName: String?,
    val value: String?,
)
