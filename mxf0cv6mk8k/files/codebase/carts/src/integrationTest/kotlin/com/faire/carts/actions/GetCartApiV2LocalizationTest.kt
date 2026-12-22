package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation.Companion.LOCALE_OVERRIDE_HEADER_NAME
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.carts.CartV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.ProductVariationType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2LocalizationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    @RunJobs
    fun `open sizing products fall back to english when missing translations`() {
        val retailer = retailerUserTesterFactory.create()
        val brand = brandBuilderProvider.get().build()

        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1L,
            perStyleMinOrderQuantity = 12L,
        )

        val productOptions = listOf("small", "large").map { createProductOption(product.token, it) }

        retailer.updateCart(
            productOptions.map { productOption ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 12,
                )
            },
        )

        with(retailer.getCart().getSingleCartItem()) {
            assertThat(styleName).isNull()
            assertThat(styleGroupName).contains("(12) small")
            assertThat(styleGroupName).contains("(12) large")
        }

        with(fetchTranslatedCart(retailer, LocaleKey.FRENCH).getSingleCartItem()) {
            assertThat(styleName).isNull()
            assertThat(styleGroupName).contains("(12) fr_small")
            assertThat(styleGroupName).contains("(12) fr_large")
        }

        with(fetchTranslatedCart(retailer, LocaleKey.ITALIAN).getSingleCartItem()) {
            assertThat(styleName).isNull()
            assertThat(styleGroupName).contains("(12) small")
            assertThat(styleGroupName).contains("(12) large")
        }
    }

    private fun createProductOption(
        productToken: Token<PRODUCT>,
        styleGroupName: String,
    ): ProductOptionEvent {
        val variationFieldsByLocale = mapOf(
            LocaleKey.ENGLISH to VariationFields(
                styleName = "",
                styleGroupName = styleGroupName,
            ),
            LocaleKey.FRENCH to VariationFields(
                styleName = "",
                styleGroupName = "fr_$styleGroupName",
            ),
        )

        val sizeStringId = LocalizableStringIdentifier(UUID.randomUUID())
        testSetupHelper.seedVariationValueTranslation(
            productToken = productToken,
            valueLocalizableStringId = sizeStringId,
            sourceText = styleGroupName,
            localeKey = LocaleKey.FRENCH,
            text = "fr_$styleGroupName",
        )

        return testSetupHelper.createProductOption(
            productToken = productToken,
            variationFieldsByLocale = variationFieldsByLocale,
            productVariations = listOf(
                ProductOptionEvent.ProductVariation(
                    name = "size",
                    value = styleGroupName,
                    type = ProductVariationType.SIZE,
                    valueLocalizableStringId = sizeStringId,
                ),
            ),
        )
    }

    private fun fetchTranslatedCart(retailer: RetailerUserTester, localeKey: LocaleKey): CartV2 {
        val headers = mapOf(LOCALE_OVERRIDE_HEADER_NAME to localeKey.toUrlSubfolder(withCountry = false))
        return actionScopedRequestInformationProvider.withRequestInformationOverride(headers = headers) { retailer.getCart() }
    }
}
