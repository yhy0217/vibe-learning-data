package com.faire.product_detail_page.producers

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.core.event.TestEventBus
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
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
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductProto
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductVariationType
import com.faire.proto.languages.Language
import com.faire.settings.LocalizationSetting
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COLOR = "Color"
private const val RED = "Red"
private const val BLUE = "Blue"
private val ENTRY_NAME = LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME
private val ENTRY_VALUE = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BaseProductProducerVariationTranslationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var producer: BaseProductProducer

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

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
    private val colorNameId = LocalizableStringIdentifier.generate()
    private val redValueId = LocalizableStringIdentifier.generate()
    private val blueValueId = LocalizableStringIdentifier.generate()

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
        product = testSetupHelper.createProductForBrand(brandToken = brand.token, createProductOption = false)
        eventBus.simulatePublish(
            ProductVariationMapEvent(
                productToken = product.token,
                brandToken = brand.token,
                version = 1L,
                entries = listOf(
                    ProductVariationMapEvent.Entry(
                        name = COLOR,
                        type = ProductVariationType.COLOR,
                        nameLocalizableStringId = colorNameId,
                        values = listOf(
                            ProductVariationMapEvent.Value(
                                value = RED,
                                orderIndex = 0,
                                valueLocalizableStringId = redValueId,
                            ),
                            ProductVariationMapEvent.Value(
                                value = BLUE,
                                orderIndex = 1,
                                valueLocalizableStringId = blueValueId,
                            ),
                        ),
                    ),
                ),
            ),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            variations = mapOf(COLOR to RED),
        )
    }

    @Test
    fun `translates variation map entries and option variations into the viewer's locale`() {
        seedTranslation(ENTRY_NAME, colorNameId, LocaleKey.FRENCH, "Couleur")
        seedTranslation(ENTRY_VALUE, redValueId, LocaleKey.FRENCH, "Rouge")

        val layoutProduct = produce()

        with(layoutProduct.variationMap!!.entries.single()) {
            assertThat(name).isEqualTo("Couleur")
            assertThat(entryValues.map { it.value_ }).containsExactly("Rouge", BLUE)
            assertThat(values).containsExactly("Rouge", BLUE)
        }
        with(layoutProduct.options.single().variations.single()) {
            assertThat(name).isEqualTo("Couleur")
            assertThat(value_).isEqualTo("Rouge")
        }
    }

    @Test
    fun `the converted product's option display name is in the viewer's locale`() {
        seedTranslation(ENTRY_VALUE, redValueId, LocaleKey.FRENCH, "Rouge")

        val baseProductData = produceData()
        val convertedProduct = baseProductData.product.toProductProto(baseProductData.productOrderabilityCounts)

        assertThat(convertedProduct.options.single().displayName).isEqualTo("Rouge")
    }

    @Test
    fun `falls back to the english translation when the viewer's locale has none`() {
        seedTranslation(ENTRY_VALUE, redValueId, LocaleKey.ENGLISH, "Crimson")

        assertThat(produce().options.single().variations.single().value_).isEqualTo("Crimson")
    }

    @Test
    fun `keeps the brand's text when no translation exists`() {
        val layoutProduct = produce()

        assertThat(layoutProduct.variationMap!!.entries.single().name).isEqualTo(COLOR)
        assertThat(layoutProduct.options.single().variations.single().value_).isEqualTo(RED)
    }

    @Test
    fun `keeps the brand's text when the translation is empty`() {
        seedTranslation(ENTRY_VALUE, redValueId, LocaleKey.FRENCH, "")

        assertThat(produce().options.single().variations.single().value_).isEqualTo(RED)
    }

    @Test
    fun `keeps the brand's text when the dynamo read fails`() {
        seedTranslation(ENTRY_VALUE, redValueId, LocaleKey.FRENCH, "Rouge")
        localizationDataAccessor.failGetTranslationsForLocales = true

        assertThat(produce().options.single().variations.single().value_).isEqualTo(RED)
    }

    private fun seedTranslation(
        field: LocalizableField,
        stringIdentifier: LocalizableStringIdentifier,
        locale: LocaleKey,
        text: String,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(product.token.id, field, stringIdentifier.value),
            sourceText = "source",
            sourceLocale = LocaleKey.ENGLISH,
            translation = Translation(
                text = text,
                source = TranslationSource.FAKE,
                locale = locale,
                state = TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
    }

    private fun produce(): LayoutProduct = produceData().product

    private fun produceData(): BaseProductProducer.BaseProductData = retailerUser.inSession {
        producer.produces(
            productToken = product.token,
            sessionData = FakeRetailerSessionData(retailerToken = retailerUser.token),
        )
    }
}
