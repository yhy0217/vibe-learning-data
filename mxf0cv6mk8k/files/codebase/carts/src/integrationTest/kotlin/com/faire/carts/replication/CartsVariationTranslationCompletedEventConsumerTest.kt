package com.faire.carts.replication

import com.faire.carts.CartSetting
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.CartProductLoader
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.SettingsMutator
import com.faire.translator.TranslationCompletedEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

/**
 * The style name is cached, so every test here changes what a read would compose -- the pre-composed row, or the
 * translation the composed cache reads -- **without** publishing a product option event, and then checks whether a
 * read still serves the pre-change value. A stale read proves the entry was still cached; a fresh read proves this
 * consumer dropped it.
 *
 * Which of the two display caches a read hits is decided per request by
 * [CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820], so the cases below cover both sides of that switch.
 *
 * Events go through [TestSetupHelper.publish] rather than calling the consumer directly, so these also cover the
 * stream dispatching to this consumer alongside [ProductTranslationCompletedEventConsumer], which is registered on the
 * same stream.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsVariationTranslationCompletedEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `a completed variation value translation drops the composed style name`() {
        val stringId = newStringId()
        val option = createOption(stringId = stringId, styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red"))

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")

        setStyleName(option, LocaleKey.ENGLISH, "rouge")
        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")

        publishValueTranslation(stringId, LocaleKey.ENGLISH)

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("rouge")
    }

    @Test
    fun `every option carrying the translated value is dropped`() {
        val stringId = newStringId()
        val first = createOption(stringId = stringId, styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red"))
        val second = createOption(stringId = stringId, styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red"))

        assertThat(styleName(first, LocaleKey.ENGLISH)).isEqualTo("red")
        assertThat(styleName(second, LocaleKey.ENGLISH)).isEqualTo("red")

        setStyleName(first, LocaleKey.ENGLISH, "rouge")
        setStyleName(second, LocaleKey.ENGLISH, "rouge")

        publishValueTranslation(stringId, LocaleKey.ENGLISH)

        assertThat(styleName(first, LocaleKey.ENGLISH)).isEqualTo("rouge")
        assertThat(styleName(second, LocaleKey.ENGLISH)).isEqualTo("rouge")
    }

    @Test
    fun `only the translated locale is dropped`() {
        val stringId = newStringId()
        val option = createOption(
            stringId = stringId,
            styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red", LocaleKey.FRENCH to "red-fr"),
        )

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
        assertThat(styleName(option, LocaleKey.FRENCH)).isEqualTo("red-fr")

        setStyleName(option, LocaleKey.ENGLISH, "rouge")
        setStyleName(option, LocaleKey.FRENCH, "rouge-fr")

        publishValueTranslation(stringId, LocaleKey.FRENCH)

        assertThat(styleName(option, LocaleKey.FRENCH)).isEqualTo("rouge-fr")
        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
    }

    @Test
    fun `a batch spanning two locales drops each locale`() {
        val stringId = newStringId()
        val option = createOption(
            stringId = stringId,
            styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red", LocaleKey.FRENCH to "red-fr"),
        )

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
        assertThat(styleName(option, LocaleKey.FRENCH)).isEqualTo("red-fr")

        setStyleName(option, LocaleKey.ENGLISH, "rouge")
        setStyleName(option, LocaleKey.FRENCH, "rouge-fr")

        testSetupHelper.publishBatch(
            valueTranslation(stringId, LocaleKey.ENGLISH),
            valueTranslation(stringId, LocaleKey.FRENCH),
        )

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("rouge")
        assertThat(styleName(option, LocaleKey.FRENCH)).isEqualTo("rouge-fr")
    }

    /**
     * Entry names feed ordering only, and ordering runs on source text, so translating one cannot change a composed
     * value and must not cost a reader a cache miss.
     */
    @Test
    fun `an entry name translation drops nothing`() {
        val stringId = newStringId()
        val option = createOption(stringId = stringId, styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red"))

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
        setStyleName(option, LocaleKey.ENGLISH, "rouge")

        testSetupHelper.publish(
            valueTranslation(stringId, LocaleKey.ENGLISH)
                .copy(field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRIES__NAME),
        )

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
    }

    @Test
    fun `a string id matching no replicated variation drops nothing`() {
        val option = createOption(
            stringId = newStringId(),
            styleNamesByLocale = mapOf(LocaleKey.ENGLISH to "red"),
        )

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
        setStyleName(option, LocaleKey.ENGLISH, "rouge")

        publishValueTranslation(newStringId(), LocaleKey.ENGLISH)

        assertThat(styleName(option, LocaleKey.ENGLISH)).isEqualTo("red")
    }

    /**
     * An opted-in session reads the composed cache, whose value is the already-composed style name rather than the
     * translation it was composed from, so a translation landing in Dynamo does not reach it on its own.
     */
    @Test
    fun `a completed variation value translation drops the composed style name for an opted-in session`() {
        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val productToken = Token.generate<PRODUCT>()
        val stringId = newStringId()
        val option = createOption(
            productToken = productToken,
            stringId = stringId,
            styleNamesByLocale = mapOf(LocaleKey.FRENCH to "Legacy Rouge"),
        )
        seedVariationTranslation(productToken, stringId, LocaleKey.FRENCH, "Rouge")

        assertThat(composedStyleName(option, LocaleKey.FRENCH)).isEqualTo("Rouge")

        seedVariationTranslation(productToken, stringId, LocaleKey.FRENCH, "Rouge Vif")
        assertThat(composedStyleName(option, LocaleKey.FRENCH)).isEqualTo("Rouge")

        publishValueTranslation(stringId, LocaleKey.FRENCH)

        assertThat(composedStyleName(option, LocaleKey.FRENCH)).isEqualTo("Rouge Vif")
    }

    @Test
    fun `only the translated locale is dropped from the composed cache`() {
        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val productToken = Token.generate<PRODUCT>()
        val stringId = newStringId()
        val option = createOption(
            productToken = productToken,
            stringId = stringId,
            styleNamesByLocale = mapOf(LocaleKey.FRENCH to "Legacy Rouge", LocaleKey.GERMAN to "Legacy Rot"),
        )
        seedVariationTranslation(productToken, stringId, LocaleKey.FRENCH, "Rouge")
        seedVariationTranslation(productToken, stringId, LocaleKey.GERMAN, "Rot")

        assertThat(composedStyleName(option, LocaleKey.FRENCH)).isEqualTo("Rouge")
        assertThat(composedStyleName(option, LocaleKey.GERMAN)).isEqualTo("Rot")

        seedVariationTranslation(productToken, stringId, LocaleKey.FRENCH, "Rouge Vif")
        seedVariationTranslation(productToken, stringId, LocaleKey.GERMAN, "Hellrot")

        publishValueTranslation(stringId, LocaleKey.FRENCH)

        assertThat(composedStyleName(option, LocaleKey.FRENCH)).isEqualTo("Rouge Vif")
        assertThat(composedStyleName(option, LocaleKey.GERMAN)).isEqualTo("Rot")
    }

    private fun newStringId(): LocalizableStringIdentifier = LocalizableStringIdentifier(UUID.randomUUID())

    /**
     * Creates a product option whose single replicated variation carries [stringId] as its value's string id, alongside
     * a pre-composed row per locale in [styleNamesByLocale].
     */
    private fun createOption(
        stringId: LocalizableStringIdentifier,
        styleNamesByLocale: Map<LocaleKey, String>,
        productToken: Token<PRODUCT> = Token.generate(),
    ): Token<PRODUCT_OPTION> {
        testSetupHelper.publishProduct(productToken)

        val option = testSetupHelper.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = styleNamesByLocale.mapValues { (_, styleName) ->
                VariationFields(styleName = styleName, styleGroupName = "Small")
            },
        )

        testSetupHelper.updateProductOption(option.token) { event ->
            event.copy(
                productVariations = listOf(
                    ProductOptionEvent.ProductVariation(
                        name = "Colour",
                        value = "Red",
                        valueLocalizableStringId = stringId,
                    ),
                ),
            )
        }

        return option.token
    }

    private fun styleName(productOptionToken: Token<PRODUCT_OPTION>, localeKey: LocaleKey): String? {
        return cartProductLoader
            .loadCartProductOptionsForUpdate(listOf(productOptionToken), localeKey)
            .getValue(productOptionToken)
            .styleName
    }

    /** Reads through the composed cache, which only a session opted in to the setting above serves from. */
    private fun composedStyleName(productOptionToken: Token<PRODUCT_OPTION>, localeKey: LocaleKey): String? {
        return retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOptionToken), localeKey)
                .getValue(productOptionToken)
                .styleName
        }
    }

    /**
     * Writes the translation the composed value is built from. Publishing a product option event would invalidate the
     * cache itself, which is the behaviour under test.
     */
    private fun seedVariationTranslation(
        productToken: Token<PRODUCT>,
        stringId: LocalizableStringIdentifier,
        localeKey: LocaleKey,
        text: String,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(
                rootEntityId = productToken.id,
                field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
                stringId = stringId.value,
            ),
            sourceText = "Red",
            sourceLocale = LocaleKey.ENGLISH,
            translation = Translation(
                text = text,
                source = TranslationSource.FAKE,
                locale = localeKey,
                state = TRANSLATED,
                createdAt = clock.currentInstant(),
                updatedAt = clock.currentInstant(),
            ),
        )
    }

    /**
     * Rewrites the pre-composed row directly. Publishing a product option event would invalidate the cache itself,
     * which is the behaviour under test.
     */
    private fun setStyleName(
        productOptionToken: Token<PRODUCT_OPTION>,
        localeKey: LocaleKey,
        styleName: String,
    ) {
        transactor.callPrimary { session ->
            val row = session
                .createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { variationFields ->
                    addEq(variationFields.cid.productOptionToken, productOptionToken)
                    addEq(variationFields.cid.localeId, localeKey)
                }
                .uniqueResult()!!

            row.sync(VariationFields(styleName = styleName, styleGroupName = row.styleGroupName))
        }
    }

    private fun publishValueTranslation(stringId: LocalizableStringIdentifier, localeKey: LocaleKey) {
        testSetupHelper.publish(valueTranslation(stringId, localeKey))
    }

    private fun valueTranslation(
        stringId: LocalizableStringIdentifier,
        localeKey: LocaleKey,
    ): TranslationCompletedEvent {
        return TranslationCompletedEvent(
            rootEntityId = Token.generate<PRODUCT>().id,
            field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
            locale = localeKey,
            translatedText = "translated",
            version = 1L,
            localizableStringId = stringId,
        )
    }
}
