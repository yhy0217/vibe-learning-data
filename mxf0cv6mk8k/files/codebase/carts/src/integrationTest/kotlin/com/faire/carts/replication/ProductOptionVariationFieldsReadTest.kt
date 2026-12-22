package com.faire.carts.replication

import com.faire.carts.CartSetting
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.CartProductLoader
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.localization.persistence.DynamoDbLocalizationDataAccessor
import com.faire.core.localization.persistence.LocalizationDataAccessor
import com.faire.core.localization.persistence.LocalizationDataWriter
import com.faire.core.localization.persistence.Translation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringId
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.localization.TranslationSource
import com.faire.proto.data.ProductVariationType
import com.faire.settings.SettingsMutator
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ProductOptionVariationFieldsReadTest {
    @MiskTestModule
    val module = ReusableModules.override(TestCartsAppModule()).with(ProductOptionVariationFieldsReadTestOverrideModule)

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartProductLoader: CartProductLoader

    @Inject
    private lateinit var localizationDataWriter: LocalizationDataWriter

    @Inject
    private lateinit var faultyLocalizationDataAccessor: FaultyLocalizationDataAccessor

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
    fun `no session reads the pre-composed cache, so jobs and backfills stay on that path`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
            legacyFields = mapOf(LocaleKey.FRENCH to VariationFields(styleName = "Legacy Rouge", styleGroupName = "")),
        )
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Dynamo Rouge")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = cartProductLoader
            .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
            .getValue(productOption.token)
        assertThat(result.styleName).isEqualTo("Legacy Rouge")
    }

    @Test
    fun `an opted-out session reads the pre-composed row byte-identical to the pre-existing behavior`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
            legacyFields = mapOf(LocaleKey.FRENCH to VariationFields(styleName = "Legacy Rouge", styleGroupName = "")),
        )
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Dynamo Rouge")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, false)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isEqualTo("Legacy Rouge")
    }

    @Test
    fun `all id-bearing values resolvable in Dynamo compose styleName, and the SIZE value lands in styleGroupName`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        val sizeStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
            ProductOptionEvent.ProductVariation(
                name = "Size",
                value = "Small",
                type = ProductVariationType.SIZE,
                valueLocalizableStringId = sizeStringId,
            ),
        )
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Rouge")
        seedVariationTranslation(productToken, sizeStringId, "Small", LocaleKey.FRENCH, "Petit")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isEqualTo("Rouge")
        assertThat(result.styleGroupName).isEqualTo("Petit")
    }

    @Test
    fun `one of two id-bearing values missing from Dynamo keeps its source text and ignores the legacy row`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        val sizeStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
            ProductOptionEvent.ProductVariation(
                name = "Size",
                value = "Small",
                type = ProductVariationType.SIZE,
                valueLocalizableStringId = sizeStringId,
            ),
            legacyFields = mapOf(
                LocaleKey.FRENCH to VariationFields(styleName = "Legacy Rouge", styleGroupName = "Legacy Petit"),
            ),
        )
        // Only Color resolves in Dynamo; Size does not.
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Rouge")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isEqualTo("Rouge")
        assertThat(result.styleGroupName).isEqualTo("Small")
    }

    @Test
    fun `an option with no variation rows at all has no style fields even when a legacy row exists`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        // No product_option_variations rows are published for this option at all.
        publishVariations(
            productOption.token,
            legacyFields = mapOf(LocaleKey.FRENCH to VariationFields(styleName = "Legacy Rouge", styleGroupName = "")),
        )

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isNull()
    }

    /**
     * Variation rows arriving do not invalidate the display cache, so a second read that still has no style name
     * was served from the cached entry rather than from the rows now in the database.
     */
    @Test
    fun `an option with no variation rows is cached as having no style fields`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val resultWithoutVariations = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(resultWithoutVariations.styleName).isNull()

        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = LocalizableStringIdentifier.generate(),
            ),
        )

        val resultAfterVariationsArrive = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(resultAfterVariationsArrive.styleName).isNull()
    }

    @Test
    fun `values missing from Dynamo with no legacy row falls back to source-text composition`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
        )
        // No Dynamo translation is seeded and no legacy row exists for this option/locale.

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isEqualTo("Red")
    }

    @Test
    fun `a null valueLocalizableStringId keeps its source text beside translated values and ignores the legacy row`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
            ProductOptionEvent.ProductVariation(
                name = "Material",
                value = "Cotton",
                type = ProductVariationType.CUSTOM,
                valueLocalizableStringId = null,
            ),
            legacyFields = mapOf(
                LocaleKey.FRENCH to VariationFields(styleName = "Legacy Rouge Coton", styleGroupName = ""),
            ),
        )
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Rouge")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isEqualTo("Rouge, Cotton")
    }

    @Test
    fun `Dynamo and legacy both resolved but disagreeing serves Dynamo`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
            legacyFields = mapOf(LocaleKey.FRENCH to VariationFields(styleName = "Legacy Rouge", styleGroupName = "")),
        )
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Dynamo Rouge")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        val result = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(result.styleName).isEqualTo("Dynamo Rouge")
    }

    @Test
    fun `a Dynamo read failure leaves the key out of the result so it is not cached`() {
        val productToken = Token.generate<PRODUCT>()
        testSetupHelper.publishProduct(productToken)
        val productOption = testSetupHelper.createProductOption(productToken)

        val colorStringId = LocalizableStringIdentifier.generate()
        publishVariations(
            productOption.token,
            ProductOptionEvent.ProductVariation(
                name = "Color",
                value = "Red",
                type = ProductVariationType.COLOR,
                valueLocalizableStringId = colorStringId,
            ),
        )
        seedVariationTranslation(productToken, colorStringId, "Red", LocaleKey.FRENCH, "Rouge")

        settingsMutator.writeSingleValue(CartSetting.ENABLE_VARIATION_BASED_OPTION_STYLES_260820, true)

        faultyLocalizationDataAccessor.poisonedRootEntityIds.add(productToken.id)
        val resultDuringOutage = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(resultDuringOutage.styleName).isNull()

        // The failed key was never cached, so a retry with Dynamo healthy resolves correctly.
        faultyLocalizationDataAccessor.poisonedRootEntityIds.clear()
        val resultAfterRecovery = retailerUserTester.inSession {
            cartProductLoader
                .loadCartProductOptionsForRetrieval(listOf(productOption.token), LocaleKey.FRENCH)
                .getValue(productOption.token)
        }
        assertThat(resultAfterRecovery.styleName).isEqualTo("Rouge")
    }

    private fun publishVariations(
        productOptionToken: Token<PRODUCT_OPTION>,
        vararg variations: ProductOptionEvent.ProductVariation,
        legacyFields: Map<LocaleKey, VariationFields> = mapOf(),
    ) {
        testSetupHelper.updateProductOption(productOptionToken) { event ->
            event.copy(
                productVariations = variations.toList(),
                variationFieldsByLocale = legacyFields,
            )
        }
    }

    private fun seedVariationTranslation(
        productToken: Token<PRODUCT>,
        stringId: LocalizableStringIdentifier,
        sourceText: String,
        locale: LocaleKey,
        text: String,
    ) {
        localizationDataWriter.createOrUpdateTranslation(
            stringId = LocalizableStringId(
                rootEntityId = productToken.id,
                field = LocalizableField.PRODUCT_VARIATION_MAP_ENTRY_VALUES__VALUE,
                stringId = stringId.value,
            ),
            sourceText = sourceText,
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
}

/**
 * Delegates to the real accessor, with a switch that makes the multi-entity read throw so tests can cover
 * the Dynamo-outage path in [com.faire.carts.v2.CartsCartProductLoader].
 */
@Singleton
private class FaultyLocalizationDataAccessor @Inject constructor(
    private val delegate: DynamoDbLocalizationDataAccessor,
) : LocalizationDataAccessor by delegate {
    val poisonedRootEntityIds: MutableSet<String> = mutableSetOf()

    override fun getTranslationMaps(
        rootEntityIds: Set<String>,
        locale: LocaleKey,
    ): Map<String, Map<LocalizableStringId, Translation>> {
        check(rootEntityIds.none { it in poisonedRootEntityIds }) {
            "Simulated Dynamo failure for $rootEntityIds"
        }
        return delegate.getTranslationMaps(rootEntityIds, locale)
    }
}

private object ProductOptionVariationFieldsReadTestOverrideModule : KAbstractModule() {
    override fun configure() {
        bind<LocalizationDataAccessor>().to<FaultyLocalizationDataAccessor>()
    }
}
