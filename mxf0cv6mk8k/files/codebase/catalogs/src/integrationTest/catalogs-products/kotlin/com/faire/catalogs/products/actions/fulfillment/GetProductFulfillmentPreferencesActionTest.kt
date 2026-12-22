package com.faire.catalogs.products.actions.fulfillment

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.getProductFulfillmentPreferences
import com.faire.catalogs.products.updateProductFulfillmentPreferences
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.product.ProductBuilder
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior.STOP_SELLING
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.UpdateProductFulfillmentPreferencesRequest.FulfillmentPreferencesUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class GetProductFulfillmentPreferencesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `round-trips fulfillment preferences stored in the DB`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get().build(brand)
        val productOptionToken = product.options.first().token!!

        brandUser.updateProductFulfillmentPreferences(
            brandToken = brand.token,
            request = UpdateProductFulfillmentPreferencesRequest(
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = productOptionToken,
                        fulfillmentBarcodes = listOf("Barcode_123"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            ),
        )

        val response = brandUser.getProductFulfillmentPreferences(
            brandToken = brand.token,
            request = GetProductFulfillmentPreferencesRequest(
                productOptionTokens = listOf(productOptionToken),
            ),
        )

        assertThat(response.fulfillmentPreferencesByOptionToken).containsExactlyEntriesOf(
            mapOf(
                productOptionToken to FulfillmentPreferences(
                    productOptionToken = productOptionToken,
                    fulfillmentBarcodes = listOf("Barcode_123"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
            ),
        )
    }
}
