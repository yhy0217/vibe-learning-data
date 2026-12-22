package com.faire.product_detail_page.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SOURCE_TEXT = "Cocoa, sugar"
private const val ENGLISH_TEXT = "Cocoa and sugar"
private const val FRENCH_TEXT = "Cacao, sucre"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductTaxonomyAttributeValuesProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: ProductTaxonomyAttributeValuesProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var localizationDataAccessor: FailableLocalizationDataAccessor

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var ingredientsAttributeToken: Token<TAXONOMY_ATTRIBUTE>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            LocalizationSetting.PENDING_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )
        settingsMutator.writeSingleValue(
            LocalizationSetting.SUPPORTED_LOCALES,
            setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN),
        )

        retailerUser = retailerUserTesterFactory.create(language = Language.FRA)
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        ingredientsAttributeToken = testSetupHelper.createTaxonomyAttribute(
            name = "Ingredients",
            type = TaxonomyAttributeType.LONG_STRING,
        ).token
    }

    @Test
    fun `translates a brand-entered value into the viewer's locale`() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.FRENCH, FRENCH_TEXT)

        assertThat(produceStrValues()).containsExactly(FRENCH_TEXT)
    }

    @Test
    fun `falls back to the english translation when the viewer's locale has none`() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.ENGLISH, ENGLISH_TEXT)

        assertThat(produceStrValues()).containsExactly(ENGLISH_TEXT)
    }

    @Test
    fun `prefers the viewer's locale over the english translation`() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.ENGLISH, ENGLISH_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.FRENCH, FRENCH_TEXT)

        assertThat(produceStrValues()).containsExactly(FRENCH_TEXT)
    }

    @Test
    fun `keeps the brand's text when no translation exists`() {
        tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)

        assertThat(produceStrValues()).containsExactly(SOURCE_TEXT)
    }

    @Test
    fun `keeps the brand's text when the translation is empty`() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.FRENCH, "")

        assertThat(produceStrValues()).containsExactly(SOURCE_TEXT)
    }

    @Test
    fun `keeps the brand's text for a value without a string id`() {
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = ingredientsAttributeToken,
            strValue = SOURCE_TEXT,
        )

        assertThat(produceStrValues()).containsExactly(SOURCE_TEXT)
    }

    @Test
    fun `keeps the brand's text when the dynamo read fails`() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.FRENCH, FRENCH_TEXT)
        localizationDataAccessor.failGetTranslationsForLocales = true

        assertThat(produceStrValues()).containsExactly(SOURCE_TEXT)
    }

    @Test
    fun `translates each attribute's value independently`() {
        val careAttributeToken = testSetupHelper.createTaxonomyAttribute(
            name = "Care instructions",
            type = TaxonomyAttributeType.LONG_STRING,
        ).token
        val ingredientsStringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        tagStrValue(careAttributeToken, "Hand wash")
        seedTranslation(ingredientsStringIdentifier, LocaleKey.FRENCH, FRENCH_TEXT)

        val strValuesByAttribute = produce().associate { attributeValues ->
            attributeValues.attribute!!.token to attributeValues.values.single().strValue
        }

        assertThat(strValuesByAttribute).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                ingredientsAttributeToken.id to FRENCH_TEXT,
                careAttributeToken.id to "Hand wash",
            ),
        )
    }

    @Test
    fun `does not translate a value with the same text from a non brand source`() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, SOURCE_TEXT)
        seedTranslation(stringIdentifier, LocaleKey.FRENCH, FRENCH_TEXT)
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = ingredientsAttributeToken,
            strValue = SOURCE_TEXT,
            strValueLocalizableStringId = LocalizableStringIdentifier.generate(),
            source = ProductAttributeValueSource.GPT_TAG,
        )

        assertThat(produceStrValues()).containsExactly(FRENCH_TEXT)
    }

    @Test
    fun `shows a french brand's own text to a french viewer`() {
        seedFrenchBrandValue()

        assertThat(produceStrValues()).containsExactly(FRENCH_TEXT)
    }

    @Test
    fun `shows a french brand's english translation to a viewer in a third locale`() {
        seedFrenchBrandValue()
        val germanRetailerUser = retailerUserTesterFactory.create(language = Language.DEU)

        assertThat(produceStrValues(germanRetailerUser)).containsExactly(ENGLISH_TEXT)
    }

    private fun seedFrenchBrandValue() {
        val stringIdentifier = tagStrValue(ingredientsAttributeToken, FRENCH_TEXT)
        seedTranslation(
            stringIdentifier = stringIdentifier,
            locale = LocaleKey.FRENCH,
            text = FRENCH_TEXT,
            sourceText = FRENCH_TEXT,
            sourceLocale = LocaleKey.FRENCH,
            source = TranslationSource.USER,
        )
        seedTranslation(
            stringIdentifier = stringIdentifier,
            locale = LocaleKey.ENGLISH,
            text = ENGLISH_TEXT,
            sourceText = FRENCH_TEXT,
            sourceLocale = LocaleKey.FRENCH,
        )
    }

    private fun tagStrValue(
        attributeToken: Token<TAXONOMY_ATTRIBUTE>,
        strValue: String,
    ): LocalizableStringIdentifier {
        val stringIdentifier = LocalizableStringIdentifier.generate()
        testSetupHelper.createProductTaxonomyAttributeValue(
            productToken = product.token,
            brandToken = brand.token,
            taxonomyAttributeToken = attributeToken,
            strValue = strValue,
            strValueLocalizableStringId = stringIdentifier,
        )
        return stringIdentifier
    }

    private fun seedTranslation(
        stringIdentifier: LocalizableStringIdentifier,
        locale: LocaleKey,
        text: String,
        sourceText: String = SOURCE_TEXT,
        sourceLocale: LocaleKey = LocaleKey.ENGLISH,
        source: TranslationSource = TranslationSource.FAKE,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(
                product.token.id,
                LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE,
                stringIdentifier.value,
            ),
            sourceText = sourceText,
            sourceLocale = sourceLocale,
            translation = Translation(
                text = text,
                source = source,
                locale = locale,
                state = TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
    }

    private fun produce(viewer: RetailerUserTester = retailerUser): List<ProductTaxonomyAttributeValues> =
        viewer.inSession {
            producer.produces(product.token)
        }

    private fun produceStrValues(viewer: RetailerUserTester = retailerUser): List<String?> =
        produce(viewer).single().values.map { it.strValue }
}
