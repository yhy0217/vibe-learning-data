package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductCustomization
import com.faire.core.event.TestEventBus
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.layout.FailableLocalizationDataAccessor
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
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

private const val SOURCE_INSTRUCTIONS = "Inserisci qui le iniziali"
private const val FRENCH_INSTRUCTIONS = "Saisissez les initiales ici"
private const val SOURCE_FIELD_NAME = "Iniziali"
private const val FRENCH_FIELD_NAME = "Initiales"
private const val COLOR = "Color"
private const val RED = "Red"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BaseProductProducerCustomizationTranslationTest {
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
    private val instructionsId = LocalizableStringIdentifier.generate()
    private val fieldNameId = LocalizableStringIdentifier.generate()

    @BeforeEach
    fun setUp() {
        val locales = setOf(LocaleKey.ENGLISH, LocaleKey.FRENCH, LocaleKey.GERMAN)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)

        retailerUser = retailerUserTesterFactory.create(country = Country.FRA, language = Language.FRA)
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brand.token,
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = InventoryQuantity.Quantity.get(1L),
            instructions = SOURCE_INSTRUCTIONS,
            retailerInputMaxChars = 50L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(),
            instructionsLocalizableStringId = instructionsId,
            fieldName = SOURCE_FIELD_NAME,
            fieldNameLocalizableStringId = fieldNameId,
        )
    }

    @Test
    fun `the product page serves the brand's v1 and v2 field name when no translation exists`() {
        val purchaseInformation = retailerUser.getProductDetailPage(product.token).product!!.purchaseInformation!!

        assertThat(purchaseInformation.customizations.single().fieldName).isEqualTo(SOURCE_FIELD_NAME)
        assertThat(purchaseInformation.customizationsV2!!.customizations.single().fieldName)
            .isEqualTo(SOURCE_FIELD_NAME)
    }

    @Test
    fun `the product page serves translated v1 and v2 field names`() {
        seedTranslation(fieldNameStringId(), LocaleKey.FRENCH, FRENCH_FIELD_NAME)

        val purchaseInformation = retailerUser.getProductDetailPage(product.token).product!!.purchaseInformation!!

        assertThat(purchaseInformation.customizations.single().fieldName).isEqualTo(FRENCH_FIELD_NAME)
        assertThat(purchaseInformation.customizationsV2!!.customizations.single().fieldName)
            .isEqualTo(FRENCH_FIELD_NAME)
    }

    @Test
    fun `reads instruction and field name translations in one dynamo request`() {
        seedTranslation(instructionsStringId(), LocaleKey.FRENCH, FRENCH_INSTRUCTIONS)
        seedTranslation(fieldNameStringId(), LocaleKey.FRENCH, FRENCH_FIELD_NAME)

        with(produce(retailerUser).customizations.single()) {
            assertThat(instructions).isEqualTo(FRENCH_INSTRUCTIONS)
            assertThat(fieldName).isEqualTo(FRENCH_FIELD_NAME)
        }
        assertThat(localizationDataAccessor.getTranslationsForLocalesRequests)
            .anySatisfy { assertThat(it.stringIds).contains(instructionsStringId(), fieldNameStringId()) }
    }

    @Test
    fun `the product page serves translated v1 and v2 customization instructions`() {
        seedTranslation(instructionsStringId(), LocaleKey.FRENCH, FRENCH_INSTRUCTIONS)

        val purchaseInformation = retailerUser.getProductDetailPage(product.token).product!!.purchaseInformation!!

        assertThat(purchaseInformation.customizations.single().instructions).isEqualTo(FRENCH_INSTRUCTIONS)
        assertThat(purchaseInformation.customizationsV2!!.instructions).isEqualTo(FRENCH_INSTRUCTIONS)
    }

    @Test
    fun `reads variation and customization translations in one dynamo request`() {
        val redValueId = LocalizableStringIdentifier.generate()
        val redValueStringId = LocalizableStringId(
            product.token.id,
            LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
            redValueId.value,
        )
        publishColorVariationMap(redValueId)
        seedTranslation(redValueStringId, LocaleKey.FRENCH, "Rouge")
        seedTranslation(instructionsStringId(), LocaleKey.FRENCH, FRENCH_INSTRUCTIONS)

        val layoutProduct = produce(retailerUser)

        assertThat(layoutProduct.variationMap!!.entries.single().entryValues.single().value_).isEqualTo("Rouge")
        assertThat(layoutProduct.customizations.single().instructions).isEqualTo(FRENCH_INSTRUCTIONS)
        assertThat(localizationDataAccessor.getTranslationsForLocalesRequests)
            .anySatisfy { assertThat(it.stringIds).contains(redValueStringId, instructionsStringId()) }
    }

    @Test
    fun `falls back to the broadened locale when the viewer's locale has none`() {
        val languageOnlyFrench = LocaleKey(country = null, language = Language.FRA)
        val locales = setOf(LocaleKey.ENGLISH, languageOnlyFrench, LocaleKey.GERMAN)
        settingsMutator.writeSingleValue(LocalizationSetting.PENDING_LOCALES, locales)
        settingsMutator.writeSingleValue(LocalizationSetting.SUPPORTED_LOCALES, locales)
        val languageOnlyFrenchRetailer = retailerUserTesterFactory.create(language = Language.FRA)
        languageOnlyFrenchRetailer.localeKey = languageOnlyFrench
        seedTranslation(instructionsStringId(), LocaleKey.FRENCH, FRENCH_INSTRUCTIONS)

        val instructions = produce(languageOnlyFrenchRetailer).customizations.single().instructions

        assertThat(instructions).isEqualTo(FRENCH_INSTRUCTIONS)
        assertThat(localizationDataAccessor.getTranslationsForLocalesRequests)
            .anySatisfy { request ->
                assertThat(request.stringIds).contains(instructionsStringId())
                assertThat(request.locales).contains(languageOnlyFrench, LocaleKey.FRENCH)
            }
    }

    @Test
    fun `falls back to the english translation when the viewer's locale has none`() {
        seedTranslation(instructionsStringId(), LocaleKey.ENGLISH, "Enter the initials here")

        assertThat(produce(retailerUser).customizations.single().instructions).isEqualTo("Enter the initials here")
    }

    @Test
    fun `keeps the source instructions when no translation exists`() {
        assertThat(produce(retailerUser).customizations.single().instructions).isEqualTo(SOURCE_INSTRUCTIONS)
    }

    private fun produce(user: RetailerUserTester): LayoutProduct = user.inSession {
        producer.produces(
            productToken = product.token,
            sessionData = FakeRetailerSessionData(retailerToken = user.token),
        ).product
    }

    private fun publishColorVariationMap(redValueId: LocalizableStringIdentifier) {
        eventBus.simulatePublish(
            ProductVariationMapEvent(
                productToken = product.token,
                brandToken = brand.token,
                version = 1L,
                entries = listOf(
                    ProductVariationMapEvent.Entry(
                        name = COLOR,
                        type = ProductVariationType.COLOR,
                        values = listOf(
                            ProductVariationMapEvent.Value(
                                value = RED,
                                orderIndex = 0,
                                valueLocalizableStringId = redValueId,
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

    private fun instructionsStringId(): LocalizableStringId {
        return LocalizableStringId(
            product.token.id,
            LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS,
            instructionsId.value,
        )
    }

    private fun fieldNameStringId(): LocalizableStringId {
        return LocalizableStringId(
            product.token.id,
            LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME,
            fieldNameId.value,
        )
    }

    private fun seedTranslation(stringId: LocalizableStringId, locale: LocaleKey, text: String) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = stringId,
            sourceText = "source",
            sourceLocale = LocaleKey.ITALIAN,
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
}
