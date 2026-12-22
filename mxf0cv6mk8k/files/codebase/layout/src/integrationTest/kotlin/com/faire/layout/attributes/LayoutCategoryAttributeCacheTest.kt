package com.faire.layout.attributes

import com.faire.common.Slug
import com.faire.common.toSlug
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.TaxonomyTranslationSeeder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyAttributeEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.concurrent.TimeUnit

private const val ACTIVEWEAR = "apparel|womens_apparel|activewear"
private const val MATERIAL = "Material"
private const val COTTON = "Cotton"
private const val LINEN = "Linen"
private const val CRDB_MATERIAL = "Matière CRDB"
private const val CRDB_COTTON = "Coton CRDB"
private const val CRDB_LINEN = "Lin CRDB"
private const val DYNAMO_MATERIAL = "Matière Dynamo"
private const val DYNAMO_COTTON = "Coton Dynamo"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutCategoryAttributeCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var categoryAttributeCache: LayoutCategoryAttributeCache

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taxonomyTranslationSeeder: TaxonomyTranslationSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    private lateinit var styleAttribute: TaxonomyAttributeEvent
    private lateinit var seasonAttribute: TaxonomyAttributeEvent

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        // Create Season attribute with values
        seasonAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Season",
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
        val springValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Spring",
            attributeName = "Season",
        )
        val summerValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Summer",
            attributeName = "Season",
        )

        // Create Style attribute with values
        styleAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Style",
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
        val bohemianValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Bohemian",
            attributeName = "Style",
        )
        testSetupHelper.createTaxonomyAttributeValue(
            value = "Casual",
            attributeName = "Style",
        )

        // Create localized data for French
        testSetupHelper.createTaxonomyAttributeLocalizedData(FRENCH, seasonAttribute.token, "Saison")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, springValue.token, "Printemps")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, summerValue.token, "Été")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, bohemianValue.token, "Bohémienne")

        // Add filterable category associations
        testSetupHelper.addTaxonomyAttributeFilterableCategory("apparel", seasonAttribute.token, 2)
        testSetupHelper.addTaxonomyAttributeFilterableCategory("apparel", styleAttribute.token, 1)
    }

    @Test
    fun `fetching attributes for categories works`() {
        with(categoryAttributeCache.getAttributeData(listOf("apparel"), ENGLISH).englishAttributeNamesToAttributeValues) {
            assertThat(keys).containsExactly("Style", "Season")
            assertThat(getValue("Season")).containsExactlyInAnyOrder("Spring", "Summer")
            assertThat(getValue("Style")).containsExactlyInAnyOrder("Bohemian", "Casual")
        }

        testSetupHelper.deleteTaxonomyAttributeFilterableCategory("apparel", styleAttribute.token)
        // mappings are cached and expire every 4 hours
        clock.advance(4, TimeUnit.HOURS)

        with(categoryAttributeCache.getAttributeData(listOf("apparel"), ENGLISH).englishAttributeNamesToAttributeValues) {
            assertThat(keys).containsExactly("Season")
            assertThat(getValue("Season")).containsExactlyInAnyOrder("Spring", "Summer")
        }
    }

    @Test
    fun `fetching attribute data for categories works`() {
        with(categoryAttributeCache.getAttributeData(listOf("apparel"), FRENCH)) {
            assertThat(englishAttributeNamesToAttributeValues).hasSize(2)
            assertThat(englishAttributeNamesToAttributeValues.getValue("Season"))
                .containsExactlyInAnyOrder("Spring", "Summer")
            assertThat(englishAttributeNamesToAttributeValues.getValue("Style"))
                .containsExactlyInAnyOrder("Bohemian", "Casual")
            assertThat(attributeNamesToTranslations).isEqualTo(
                mapOf(
                    "Season" to "Saison",
                    "Style" to null,
                ),
            )
            assertThat(attributeValuesToTranslations)
                .isEqualTo(
                    mapOf(
                        "Spring" to "Printemps",
                        "Summer" to "Été",
                        "Bohemian" to "Bohémienne",
                        "Casual" to null,
                    ),
                )
        }
    }

    @Test
    fun `keeps untranslated attribute names and values null when the attribute Dynamo read setting is off`() {
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            false,
        )

        with(categoryAttributeCache.getAttributeData(listOf("apparel"), FRENCH)) {
            assertThat(attributeNamesToTranslations).isEqualTo(mapOf("Season" to "Saison", "Style" to null))
            assertThat(attributeValuesToTranslations).isEqualTo(
                mapOf("Spring" to "Printemps", "Summer" to "Été", "Bohemian" to "Bohémienne", "Casual" to null),
            )
        }
    }

    @Test
    fun `fetching attribute data for categories returns intersection for multiple categories`() {
        val patternAttribute = testSetupHelper.createTaxonomyAttribute(
            name = "Pattern",
        )
        val solidValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Solid",
            attributeName = "Pattern",
        )
        val tieDyeValue = testSetupHelper.createTaxonomyAttributeValue(
            value = "Tie-Dye",
            attributeName = "Pattern",
        )

        testSetupHelper.createTaxonomyAttributeLocalizedData(FRENCH, patternAttribute.token, "Motif")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, tieDyeValue.token, "Tie-Dye")
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, solidValue.token, "Unie")

        testSetupHelper.addTaxonomyAttributeFilterableCategory(
            pathIdentifier = "apparel|womens_apparel|activewear",
            taxonomyAttributeToken = styleAttribute.token,
            sequence = 1,
        )
        testSetupHelper.addTaxonomyAttributeFilterableCategory(
            pathIdentifier = "apparel|womens_apparel|activewear",
            taxonomyAttributeToken = patternAttribute.token,
            sequence = 2,
        )
        testSetupHelper.addTaxonomyAttributeFilterableCategory(
            "apparel",
            patternAttribute.token,
            3,
        )

        // apparel is linked to Style, Season, and Pattern
        // apparel|womens_apparel|activewear is linked to Style and Pattern
        // `getAttributeData` returns the intersection of the two, which is Style and Pattern
        with(categoryAttributeCache.getAttributeData(listOf("apparel", "apparel|womens_apparel|activewear"), FRENCH)) {
            assertThat(englishAttributeNamesToAttributeValues).hasSize(2)
            assertThat(englishAttributeNamesToAttributeValues.getValue("Style"))
                .containsExactlyInAnyOrder("Bohemian", "Casual")
            assertThat(englishAttributeNamesToAttributeValues.getValue("Pattern"))
                .containsExactlyInAnyOrder("Solid", "Tie-Dye")
            assertThat(attributeNamesToTranslations).isEqualTo(
                mapOf(
                    "Style" to null,
                    "Pattern" to "Motif",
                ),
            )
            assertThat(attributeValuesToTranslations)
                .isEqualTo(
                    mapOf(
                        "Bohemian" to "Bohémienne",
                        "Casual" to null,
                        "Solid" to "Unie",
                        "Tie-Dye" to "Tie-Dye",
                    ),
                )
        }
    }

    @Test
    fun `fetching attribute slug data works`() {
        val slugResults = categoryAttributeCache.getAttributeSlugData(listOf("apparel"), ENGLISH)

        with(slugResults) {
            assertThat(attributeSlugToAttributeValuesSlugs).hasSize(2)
            assertThat(attributeSlugToTranslations).containsKeys(seasonAttribute.slug.toSlug(), styleAttribute.slug.toSlug())
            assertThat(attributeSlugToTranslations[seasonAttribute.slug.toSlug()]).isEqualTo("Season")
            assertThat(attributeSlugToTranslations[styleAttribute.slug.toSlug()]).isEqualTo("Style")
        }
    }

    @Test
    fun `fetching attribute slug data with localization works`() {
        val slugResults = categoryAttributeCache.getAttributeSlugData(listOf("apparel"), FRENCH)

        with(slugResults) {
            assertThat(attributeSlugToAttributeValuesSlugs).hasSize(2)
            assertThat(attributeSlugToTranslations[seasonAttribute.slug.toSlug()]).isEqualTo("Saison")
            assertThat(attributeSlugToTranslations[styleAttribute.slug.toSlug()]).isEqualTo("Style")
        }
    }

    @Test
    fun `reads French attribute names and values from Dynamo before the CRDB localized data`() {
        val material = createMaterialWithDynamoTranslations(FRENCH)

        with(categoryAttributeCache.getAttributeData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeNamesToTranslations).isEqualTo(mapOf(MATERIAL to DYNAMO_MATERIAL))
            assertThat(attributeValuesToTranslations).isEqualTo(mapOf(COTTON to DYNAMO_COTTON, LINEN to CRDB_LINEN))
        }
        with(categoryAttributeCache.getAttributeSlugData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeSlugToTranslations).isEqualTo(mapOf(material.slug to DYNAMO_MATERIAL))
            assertThat(attributeValuesSlugToTranslations).isEqualTo(
                mapOf(material.cottonSlug to DYNAMO_COTTON, material.linenSlug to CRDB_LINEN),
            )
        }
    }

    @Test
    fun `keeps untranslated names and values null when the attribute Dynamo read setting is on`() {
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = MATERIAL,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val cotton = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = MATERIAL,
            value = COTTON,
            sequence = 1,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val linen = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = MATERIAL,
            value = LINEN,
            sequence = 2,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.addTaxonomyAttributeFilterableCategory(ACTIVEWEAR, attribute.token, 1)
        taxonomyTranslationSeeder.seed(
            rootToken = attribute.token,
            field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
            stringIdentifier = cotton.valueLocalizableStringId!!,
            sourceText = COTTON,
            text = DYNAMO_COTTON,
            locale = FRENCH,
        )

        with(categoryAttributeCache.getAttributeData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeNamesToTranslations).isEqualTo(mapOf(MATERIAL to null))
            assertThat(attributeValuesToTranslations).isEqualTo(mapOf(COTTON to DYNAMO_COTTON, LINEN to null))
        }
        with(categoryAttributeCache.getAttributeSlugData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeSlugToTranslations)
                .isEqualTo(mapOf(attribute.slug.toSlug<TaxonomyAttribute>() to MATERIAL))
            assertThat(attributeValuesSlugToTranslations).isEqualTo(
                mapOf(
                    cotton.slug.toSlug<TaxonomyAttributeValue>() to DYNAMO_COTTON,
                    linen.slug.toSlug<TaxonomyAttributeValue>() to LINEN,
                ),
            )
        }
    }

    @Test
    fun `reads the CRDB localized names and values when the attribute Dynamo read setting is off`() {
        val material = createMaterialWithDynamoTranslations(FRENCH)
        settingsMutator.writeSingleValue(
            LayoutServiceSetting.ENABLE_DYNAMO_LOCALIZATION_READS_FOR_TAXONOMY_ATTRIBUTES_IN_LAYOUT_261202,
            false,
        )

        with(categoryAttributeCache.getAttributeData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeNamesToTranslations).isEqualTo(mapOf(MATERIAL to CRDB_MATERIAL))
            assertThat(attributeValuesToTranslations).isEqualTo(mapOf(COTTON to CRDB_COTTON, LINEN to CRDB_LINEN))
        }
        with(categoryAttributeCache.getAttributeSlugData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeSlugToTranslations).isEqualTo(mapOf(material.slug to CRDB_MATERIAL))
            assertThat(attributeValuesSlugToTranslations).isEqualTo(
                mapOf(material.cottonSlug to CRDB_COTTON, material.linenSlug to CRDB_LINEN),
            )
        }
    }

    @Test
    fun `falls back to the CRDB localized names and values when the Dynamo read fails`() {
        val material = createMaterialWithDynamoTranslations(FRENCH)
        localizationDataAccessor.failGetTranslationsForLocales = true

        with(categoryAttributeCache.getAttributeData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeNamesToTranslations).isEqualTo(mapOf(MATERIAL to CRDB_MATERIAL))
            assertThat(attributeValuesToTranslations).isEqualTo(mapOf(COTTON to CRDB_COTTON, LINEN to CRDB_LINEN))
        }
        with(categoryAttributeCache.getAttributeSlugData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeSlugToTranslations).isEqualTo(mapOf(material.slug to CRDB_MATERIAL))
            assertThat(attributeValuesSlugToTranslations).isEqualTo(
                mapOf(material.cottonSlug to CRDB_COTTON, material.linenSlug to CRDB_LINEN),
            )
        }
        assertThat(TestErrorAppender.takeEntries().map { it.message })
            .containsOnly("Failed to fetch localizations from Dynamo")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  "])
    fun `falls back to the CRDB localized names and values when the Dynamo text is blank`(text: String) {
        val material = createMaterialWithDynamoTranslations(FRENCH, dynamoMaterial = text, dynamoCotton = text)

        with(categoryAttributeCache.getAttributeSlugData(listOf(ACTIVEWEAR), FRENCH)) {
            assertThat(attributeSlugToTranslations).isEqualTo(mapOf(material.slug to CRDB_MATERIAL))
            assertThat(attributeValuesSlugToTranslations).isEqualTo(
                mapOf(material.cottonSlug to CRDB_COTTON, material.linenSlug to CRDB_LINEN),
            )
        }
    }

    @Test
    fun `ignores Dynamo translations for English`() {
        val material = createMaterialWithDynamoTranslations(ENGLISH)

        with(categoryAttributeCache.getAttributeData(listOf(ACTIVEWEAR), ENGLISH)) {
            assertThat(attributeNamesToTranslations).isEqualTo(mapOf(MATERIAL to null))
            assertThat(attributeValuesToTranslations).isEqualTo(mapOf(COTTON to null, LINEN to null))
        }
        with(categoryAttributeCache.getAttributeSlugData(listOf(ACTIVEWEAR), ENGLISH)) {
            assertThat(attributeSlugToTranslations).isEqualTo(mapOf(material.slug to MATERIAL))
            assertThat(attributeValuesSlugToTranslations).isEqualTo(
                mapOf(material.cottonSlug to COTTON, material.linenSlug to LINEN),
            )
        }
    }

    private fun createMaterialWithDynamoTranslations(
        dynamoLocale: LocaleKey,
        dynamoMaterial: String = DYNAMO_MATERIAL,
        dynamoCotton: String = DYNAMO_COTTON,
    ): MaterialAttribute {
        val attribute = testSetupHelper.createTaxonomyAttribute(
            name = MATERIAL,
            nameLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val cotton = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = MATERIAL,
            value = COTTON,
            sequence = 1,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        val linen = testSetupHelper.createTaxonomyAttributeValue(
            attributeName = MATERIAL,
            value = LINEN,
            sequence = 2,
            valueLocalizableStringId = LocalizableStringIdentifier.generate(),
        )
        testSetupHelper.createTaxonomyAttributeLocalizedData(FRENCH, attribute.token, CRDB_MATERIAL)
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, cotton.token, CRDB_COTTON)
        testSetupHelper.createTaxonomyAttributeValueLocalizedData(FRENCH, linen.token, CRDB_LINEN)
        testSetupHelper.addTaxonomyAttributeFilterableCategory(ACTIVEWEAR, attribute.token, 1)
        taxonomyTranslationSeeder.seed(
            rootToken = attribute.token,
            field = LocalizableField.TAXONOMY_ATTRIBUTES__NAME,
            stringIdentifier = attribute.nameLocalizableStringId!!,
            sourceText = MATERIAL,
            text = dynamoMaterial,
            locale = dynamoLocale,
        )
        taxonomyTranslationSeeder.seed(
            rootToken = attribute.token,
            field = LocalizableField.TAXONOMY_ATTRIBUTE_VALUES__VALUE,
            stringIdentifier = cotton.valueLocalizableStringId!!,
            sourceText = COTTON,
            text = dynamoCotton,
            locale = dynamoLocale,
        )
        return MaterialAttribute(
            slug = attribute.slug.toSlug(),
            cottonSlug = cotton.slug.toSlug(),
            linenSlug = linen.slug.toSlug(),
        )
    }
}

private data class MaterialAttribute(
    val slug: Slug<TaxonomyAttribute>,
    val cottonSlug: Slug<TaxonomyAttributeValue>,
    val linenSlug: Slug<TaxonomyAttributeValue>,
)
