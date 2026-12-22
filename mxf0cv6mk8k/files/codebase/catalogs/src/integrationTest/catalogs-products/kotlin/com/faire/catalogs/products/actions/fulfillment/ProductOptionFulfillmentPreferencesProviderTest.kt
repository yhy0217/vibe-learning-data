package com.faire.catalogs.products.actions.fulfillment

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesProvider
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.product.ProductBuilder
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_OOS_PREFERENCES_260611
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_BARCODE = "Barcode-1"
private const val SECOND_BARCODE = "Barcode-2"

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionFulfillmentPreferencesProviderTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var preferencesService: ProductOptionFulfillmentPreferencesService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var provider: ProductOptionFulfillmentPreferencesProvider

    @Test
    fun `returns the same preferences as the service for every requested option, keyed by option token`() {
        val brand = enrolledBrand()
        val firstOption = seedOptionWithBarcode(brand, FIRST_BARCODE)
        val secondOption = seedOptionWithBarcode(brand, SECOND_BARCODE)

        val preferences = provider.getFulfillmentPreferencesByOptionToken(listOf(firstOption, secondOption))

        assertThat(preferences.keys).containsExactlyInAnyOrder(firstOption, secondOption)
        with(preferences.getValue(firstOption)) {
            assertThat(fulfillmentBarcodes).containsExactly(FIRST_BARCODE)
        }
        with(preferences.getValue(secondOption)) {
            assertThat(fulfillmentBarcodes).containsExactly(SECOND_BARCODE)
        }
        assertThat(preferences.mapKeys { it.key.id })
            .isEqualTo(preferencesService.getFulfillmentPreferences(listOf(firstOption, secondOption)))
    }

    @Test
    fun `options with no stored preferences are absent rather than defaulted`() {
        val brand = enrolledBrand()
        val withPreferences = seedOptionWithBarcode(brand, FIRST_BARCODE)
        val withoutPreferences = seedOption(brand)

        val preferences = provider.getFulfillmentPreferencesByOptionToken(listOf(withPreferences, withoutPreferences))

        assertThat(preferences.keys).containsExactly(withPreferences)
    }

    @Test
    fun `unknown option tokens are absent`() {
        val unknownOptionToken = Token.generate<PRODUCT_OPTION>()
        assertThat(provider.getFulfillmentPreferencesByOptionToken(listOf(unknownOptionToken))).isEmpty()
    }

    @Test
    fun `an empty request returns no preferences`() {
        assertThat(provider.getFulfillmentPreferencesByOptionToken(listOf())).isEmpty()
    }

    private fun enrolledBrand(): BrandEvent {
        val brand = serviceEventFixture.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        settingsMutator.writeSingleValue(ENABLE_FBF_OOS_PREFERENCES_260611, true, brand.token.id)
        return brand
    }

    private fun seedOption(brand: BrandEvent): Token<PRODUCT_OPTION> {
        return productBuilderProvider.get().build(brand).options.single().token!!.toToken()
    }

    private fun seedOptionWithBarcode(brand: BrandEvent, barcode: String): Token<PRODUCT_OPTION> {
        val optionToken = seedOption(brand)
        preferencesService.updateFulfillmentPreferences(
            brandToken = brand.token,
            updates = listOf(
                FulfillmentPreferencesUpdate(
                    productOptionToken = optionToken.id,
                    fulfillmentBarcodes = listOf(barcode),
                    updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                        .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                        .build(),
                ),
            ),
        )
        return optionToken
    }
}
