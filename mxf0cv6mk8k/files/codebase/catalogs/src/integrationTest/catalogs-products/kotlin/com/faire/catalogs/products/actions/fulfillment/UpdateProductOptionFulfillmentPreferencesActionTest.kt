package com.faire.catalogs.products.actions.fulfillment

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.catalogs.products.getProductOptionFulfillmentPreferences
import com.faire.catalogs.products.updateProductOptionFulfillmentPreferences
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior.STOP_SELLING
import com.faire.proto.products.fulfillment.UpdateProductOptionFulfillmentPreferencesRequest
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class UpdateProductOptionFulfillmentPreferencesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `inserts, updates, and clears fulfillment preferences for a single option`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        assertThat(
            brandUser.getProductOptionFulfillmentPreferences(
                brandToken = brand.token,
                optionToken = optionToken,
            ).fulfillmentPreferences,
        ).isNull()

        brandUser.updateProductOptionFulfillmentPreferences(
            brandToken = brand.token,
            optionToken = optionToken,
            request = UpdateProductOptionFulfillmentPreferencesRequest(
                fulfillmentBarcodes = listOf("Barcode_001"),
                updateMask = FieldMaskBuilder<UpdateProductOptionFulfillmentPreferencesRequest>()
                    .add(UpdateProductOptionFulfillmentPreferencesRequest::fulfillmentBarcodes)
                    .build(),
            ),
        )

        assertThat(
            brandUser.getProductOptionFulfillmentPreferences(
                brandToken = brand.token,
                optionToken = optionToken,
            ).fulfillmentPreferences,
        ).isEqualTo(
            FulfillmentPreferences(
                productOptionToken = optionToken.id,
                fulfillmentBarcodes = listOf("Barcode_001"),
                fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
            ),
        )

        brandUser.updateProductOptionFulfillmentPreferences(
            brandToken = brand.token,
            optionToken = optionToken,
            request = UpdateProductOptionFulfillmentPreferencesRequest(
                fulfillmentBarcodes = listOf("Barcode_002"),
                updateMask = FieldMaskBuilder<UpdateProductOptionFulfillmentPreferencesRequest>()
                    .add(UpdateProductOptionFulfillmentPreferencesRequest::fulfillmentBarcodes)
                    .build(),
            ),
        )

        assertThat(
            brandUser.getProductOptionFulfillmentPreferences(
                brandToken = brand.token,
                optionToken = optionToken,
            ).fulfillmentPreferences,
        ).isEqualTo(
            FulfillmentPreferences(
                productOptionToken = optionToken.id,
                fulfillmentBarcodes = listOf("Barcode_002"),
                fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
            ),
        )

        brandUser.updateProductOptionFulfillmentPreferences(
            brandToken = brand.token,
            optionToken = optionToken,
            request = UpdateProductOptionFulfillmentPreferencesRequest(
                fulfillmentBarcodes = listOf(),
                updateMask = FieldMaskBuilder<UpdateProductOptionFulfillmentPreferencesRequest>()
                    .add(UpdateProductOptionFulfillmentPreferencesRequest::fulfillmentBarcodes)
                    .build(),
            ),
        )

        assertThat(
            brandUser.getProductOptionFulfillmentPreferences(
                brandToken = brand.token,
                optionToken = optionToken,
            ).fulfillmentPreferences,
        ).isEqualTo(
            FulfillmentPreferences(
                productOptionToken = optionToken.id,
                fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
            ),
        )
    }

    @Test
    fun `updating the fulfillment barcode publishes a ProductOptionFulfillmentPreferencesEvent`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()

        eventBus.clearAllEvents()

        brandUser.updateProductOptionFulfillmentPreferences(
            brandToken = brand.token,
            optionToken = optionToken,
            request = UpdateProductOptionFulfillmentPreferencesRequest(
                fulfillmentBarcodes = listOf("Barcode_Event1"),
                updateMask = FieldMaskBuilder<UpdateProductOptionFulfillmentPreferencesRequest>()
                    .add(UpdateProductOptionFulfillmentPreferencesRequest::fulfillmentBarcodes)
                    .build(),
            ),
        )

        val insertEvent = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>().single()
        assertThat(insertEvent.productOptionToken).isEqualTo(optionToken)
        assertThat(insertEvent.productToken).isEqualTo(productToken)
        assertThat(insertEvent.brandToken).isEqualTo(brand.token)
        assertThat(insertEvent.fulfillmentBarcodes).containsExactly("Barcode_Event1")
        val originalVersion = insertEvent.version

        eventBus.clearAllEvents()
        clock.advance(1_000)

        brandUser.updateProductOptionFulfillmentPreferences(
            brandToken = brand.token,
            optionToken = optionToken,
            request = UpdateProductOptionFulfillmentPreferencesRequest(
                fulfillmentBarcodes = listOf("Barcode_Event2"),
                updateMask = FieldMaskBuilder<UpdateProductOptionFulfillmentPreferencesRequest>()
                    .add(UpdateProductOptionFulfillmentPreferencesRequest::fulfillmentBarcodes)
                    .build(),
            ),
        )

        val updateEvent = eventBus.takeEvents<ProductOptionFulfillmentPreferencesEvent>().single()
        assertThat(updateEvent.productOptionToken).isEqualTo(optionToken)
        assertThat(updateEvent.productToken).isEqualTo(productToken)
        assertThat(updateEvent.brandToken).isEqualTo(brand.token)
        assertThat(updateEvent.fulfillmentBarcodes).containsExactly("Barcode_Event2")
        assertThat(updateEvent.version).isGreaterThan(originalVersion)
    }
}
