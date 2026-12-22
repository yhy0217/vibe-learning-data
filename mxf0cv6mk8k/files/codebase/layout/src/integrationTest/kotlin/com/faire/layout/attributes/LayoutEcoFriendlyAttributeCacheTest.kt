package com.faire.layout.attributes

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.EcoFriendlyAttributeCache.EcoFriendlyAttributeData
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyCoreSettings.ECO_FRIENDLY_ATTRIBUTE_TOKENS_230308
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NATURAL_DYES = "Natural Dyes"
private const val PLANT_BASED = "Plant Based"
private const val MINERAL = "Mineral"
private const val CRDB_NATURAL_DYES = "Teintures naturelles CRDB"
private const val CRDB_PLANT_BASED = "Végétal CRDB"
private const val CRDB_MINERAL = "Minéral CRDB"
private const val DYNAMO_NATURAL_DYES = "Teintures naturelles Dynamo"
private const val DYNAMO_PLANT_BASED = "Végétal Dynamo"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutEcoFriendlyAttributeCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var ecoFriendlyAttributeCache: LayoutEcoFriendlyAttributeCache

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    private lateinit var sustainableAttribute: TaxonomyAttributeEvent

    private lateinit var organicAttribute: TaxonomyAttributeEvent

    @BeforeEach
    fun setUp() {
        // Create Sustainable Materials attribute with values
        sustainableAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Sustainable Materials",
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
        val recycledValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Recycled",
            attributeName = "Sustainable Materials",
        )
        val renewableValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Renewable",
            attributeName = "Sustainable Materials",
        )

        // Create Organic Certification attribute with values
        organicAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Organic Certification",
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
        val gots = testSetupHelper.createTaxonomyAttributeValue(
            value = "GOTS",
            attributeName = "Organic Certification",
        )
        testSetupHelper.createTaxonomyAttributeValue(
            value = "OCS",
            attributeName = "Organic Certification",
        )

        // Create localized data for French
        testSetupHelper.createTaxonomyAttributeLocalizedData(FRENCH, sustainableAttribute.token, "Matériaux durables")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, recycledValue.token, "Recyclé")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, renewableValue.token, "Renouvelable")
        testSetupHelper.createTaxonomyAttributeLocalizedData(FRENCH, organicAttribute.token, "Certification biologique")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, gots.token, "GOTS")

        // Configure eco-friendly attribute tokens setting
        settingsMutator.writeSingleValue(
            setting = ECO_FRIENDLY_ATTRIBUTE_TOKENS_230308,
            value = listOf(
                sustainableAttribute.token.id,
                organicAttribute.token.id,
            ),
        )
    }

    @Test
    fun `fetching eco-friendly attribute and value data works`() {
        val attributeData = ecoFriendlyAttributeCache.getAttributeAndValueData(ENGLISH)

        assertThat(attributeData).hasSize(2)

        val sustainableData = attributeData.firstOrNull { it.name == "Sustainable Materials" }
        assertThat(sustainableData).isNotNull()
        assertThat(sustainableData!!.localizedName).isEqualTo("Sustainable Materials")
        assertThat(sustainableData.token).isEqualTo(sustainableAttribute.token)
        assertThat(sustainableData.attributeValues).hasSize(2)
        assertThat(sustainableData.attributeValues.map { it.value }).containsExactlyInAnyOrder("Recycled", "Renewable")

        val organicData = attributeData.firstOrNull { it.name == "Organic Certification" }
        assertThat(organicData).isNotNull()
        assertThat(organicData!!.localizedName).isEqualTo("Organic Certification")
        assertThat(organicData.token).isEqualTo(organicAttribute.token)
        assertThat(organicData.attributeValues).hasSize(2)
        assertThat(organicData.attributeValues.map { it.value }).containsExactlyInAnyOrder("GOTS", "OCS")
    }

    @Test
    fun `fetching eco-friendly attribute data with localization works`() {
        val attributeData = ecoFriendlyAttributeCache.getAttributeAndValueData(FRENCH)

        assertThat(attributeData).hasSize(2)

        val sustainableData = attributeData.firstOrNull { it.name == "Sustainable Materials" }
        assertThat(sustainableData).isNotNull()
        assertThat(sustainableData!!.localizedName).isEqualTo("Matériaux durables")
        assertThat(sustainableData.attributeValues.firstOrNull { it.value == "Recycled" }?.localizedName).isEqualTo("Recyclé")
        assertThat(
            sustainableData.attributeValues.firstOrNull {
                it.value == "Renewable"
            }?.localizedName,
        ).isEqualTo("Renouvelable")

        val organicData = attributeData.firstOrNull { it.name == "Organic Certification" }
        assertThat(organicData).isNotNull()
        assertThat(organicData!!.localizedName).isEqualTo("Certification biologique")
        assertThat(organicData.attributeValues.firstOrNull { it.value == "GOTS" }?.localizedName).isEqualTo("GOTS")
        assertThat(organicData.attributeValues.firstOrNull { it.value == "OCS" }?.localizedName).isEqualTo("OCS")
    }

    @Test
    fun `cache invalidation works`() {
        // Initial fetch
        val initialData = ecoFriendlyAttributeCache.getAttributeAndValueData(ENGLISH)
        assertThat(initialData).hasSize(2)

        // Invalidate cache
        ecoFriendlyAttributeCache.invalidateAll()

        // Data should still be available after invalidation (cache will reload)
        val dataAfterInvalidation = ecoFriendlyAttributeCache.getAttributeAndValueData(ENGLISH)
        assertThat(dataAfterInvalidation).hasSize(2)
    }

    @Test
    fun `attribute data includes required fields`() {
        val attributeData = ecoFriendlyAttributeCache.getAttributeAndValueData(ENGLISH)

        for (attribute in attributeData) {
            assertThat(attribute.name).isNotEmpty()
            assertThat(attribute.localizedName).isNotEmpty()
            assertThat(attribute.token).isNotNull()
            assertThat(attribute.attributeSlug).isNotNull()

            for (value in attribute.attributeValues) {
                assertThat(value.value).isNotEmpty()
                assertThat(value.localizedName).isNotEmpty()
                assertThat(value.token).isNotNull()
                assertThat(value.slug).isNotNull()
            }
        }
    }

    @Test
    fun `reads French attribute names and values from Dynamo before the CRDB localized data`() {
        createNaturalDyesWithDynamoTranslations(FRENCH)

        val naturalDyes = ecoFriendlyAttributeCache.getAttributeAndValueData(FRENCH).single()

        assertThat(naturalDyes.localizedName).isEqualTo(DYNAMO_NATURAL_DYES)
        assertThat(localizedValueNames(naturalDyes))
            .isEqualTo(mapOf(PLANT_BASED to DYNAMO_PLANT_BASED, MINERAL to CRDB_MINERAL))
    }

    @Test
    fun `reads the attribute names and the value translations in one batched Dynamo read each`() {
        createNaturalDyesWithDynamoTranslations(FRENCH)

        ecoFriendlyAttributeCache.getAttributeAndValueData(FRENCH)

        val requestedFields = localizationDataAccessor.getTranslationsForLocalesRequests
            .map { request -> request.stringIds.map { it.field } }
        assertThat(requestedFields).containsExactlyInAnyOrder(
            listOf(LocalizableField.TAXONOMY_ATTRIBUTES__NAME),
            listOf(
                LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
                LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
            ),
        )
        assertThat(localizationDataAccessor.getTranslationMapsRequests).isEmpty()
        assertThat(localizationDataAccessor.getTranslationMapRequests).isEmpty()
    }

    @Test
    fun `reads the CRDB localized names and values when the attribute Dynamo read setting is off`() {
        createNaturalDyesWithDynamoTranslations(FRENCH)
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            false,
        )

        val naturalDyes = ecoFriendlyAttributeCache.getAttributeAndValueData(FRENCH).single()

        assertThat(naturalDyes.localizedName).isEqualTo(CRDB_NATURAL_DYES)
        assertThat(localizedValueNames(naturalDyes))
            .isEqualTo(mapOf(PLANT_BASED to CRDB_PLANT_BASED, MINERAL to CRDB_MINERAL))
    }

    @Test
    fun `falls back to the CRDB localized names and values when the Dynamo read fails`() {
        createNaturalDyesWithDynamoTranslations(FRENCH)
        localizationDataAccessor.failGetTranslationsForLocales = true

        val naturalDyes = ecoFriendlyAttributeCache.getAttributeAndValueData(FRENCH).single()

        assertThat(naturalDyes.localizedName).isEqualTo(CRDB_NATURAL_DYES)
        assertThat(localizedValueNames(naturalDyes))
            .isEqualTo(mapOf(PLANT_BASED to CRDB_PLANT_BASED, MINERAL to CRDB_MINERAL))
        assertThat(TestErrorAppender.takeEntries().map { it.message })
            .containsExactly("Failed to fetch localizations from Dynamo")
    }

    @Test
    fun `ignores Dynamo translations for English`() {
        createNaturalDyesWithDynamoTranslations(ENGLISH)

        val naturalDyes = ecoFriendlyAttributeCache.getAttributeAndValueData(ENGLISH).single()

        assertThat(naturalDyes.localizedName).isEqualTo(NATURAL_DYES)
        assertThat(localizedValueNames(naturalDyes)).isEqualTo(mapOf(PLANT_BASED to PLANT_BASED, MINERAL to MINERAL))
    }

    private fun createNaturalDyesWithDynamoTranslations(dynamoLocale: LocaleKey) {
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = NATURAL_DYES,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val plantBased = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = NATURAL_DYES,
            value = PLANT_BASED,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val mineral = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = NATURAL_DYES,
            value = MINERAL,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.createTaxonomyAttributeLocalizedData(FRENCH, attribute.token, CRDB_NATURAL_DYES)
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, plantBased.token, CRDB_PLANT_BASED)
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, mineral.token, CRDB_MINERAL)
        taxonomyTranslationSeeder.seed(
            rootToken = attribute.token,
            field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
            stringIdentifier = attribute.nameLocalizableStringId!!,
            sourceText = NATURAL_DYES,
            text = DYNAMO_NATURAL_DYES,
            locale = dynamoLocale,
        )
        taxonomyTranslationSeeder.seed(
            rootToken = attribute.token,
            field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
            stringIdentifier = plantBased.valueLocalizableStringId!!,
            sourceText = PLANT_BASED,
            text = DYNAMO_PLANT_BASED,
            locale = dynamoLocale,
        )
        settingsMutator.writeSingleValue(
            setting = ECO_FRIENDLY_ATTRIBUTE_TOKENS_230308,
            value = listOf(attribute.token.id),
        )
    }

    private fun localizedValueNames(attributeData: EcoFriendlyAttributeData): Map<String, String> {
        return attributeData.attributeValues.associate { it.value to it.localizedName }
    }
}
