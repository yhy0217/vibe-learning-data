package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.isBadRequest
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
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class UpdateProductFulfillmentPreferencesActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `inserts, updates, and returns preferences across multiple options`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val option1Token = product.options[0].token!!
        val option2Token = product.options[1].token!!

        assertThat(
            brandUser.getProductFulfillmentPreferences(
                brandToken = brand.token,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(option1Token, option2Token),
                ),
            ).fulfillmentPreferencesByOptionToken,
        ).isEmpty()

        brandUser.updateProductFulfillmentPreferences(
            brandToken = brand.token,
            request = UpdateProductFulfillmentPreferencesRequest(
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = option1Token,
                        fulfillmentBarcodes = listOf("Barcode_001"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                    FulfillmentPreferencesUpdate(
                        productOptionToken = option2Token,
                        fulfillmentBarcodes = listOf("Barcode_002"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            ),
        )

        assertThat(
            brandUser.getProductFulfillmentPreferences(
                brandToken = brand.token,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(option1Token, option2Token),
                ),
            ).fulfillmentPreferencesByOptionToken,
        ).isEqualTo(
            mapOf(
                option1Token to FulfillmentPreferences(
                    productOptionToken = option1Token,
                    fulfillmentBarcodes = listOf("Barcode_001"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
                option2Token to FulfillmentPreferences(
                    productOptionToken = option2Token,
                    fulfillmentBarcodes = listOf("Barcode_002"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
            ),
        )

        brandUser.updateProductFulfillmentPreferences(
            brandToken = brand.token,
            request = UpdateProductFulfillmentPreferencesRequest(
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = option1Token,
                        fulfillmentBarcodes = listOf("Barcode_003"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            ),
        )

        assertThat(
            brandUser.getProductFulfillmentPreferences(
                brandToken = brand.token,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(option1Token, option2Token),
                ),
            ).fulfillmentPreferencesByOptionToken,
        ).isEqualTo(
            mapOf(
                option1Token to FulfillmentPreferences(
                    productOptionToken = option1Token,
                    fulfillmentBarcodes = listOf("Barcode_003"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
                option2Token to FulfillmentPreferences(
                    productOptionToken = option2Token,
                    fulfillmentBarcodes = listOf("Barcode_002"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
            ),
        )

        brandUser.updateProductFulfillmentPreferences(
            brandToken = brand.token,
            request = UpdateProductFulfillmentPreferencesRequest(
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = option1Token,
                        fulfillmentBarcodes = listOf(),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            ),
        )

        assertThat(
            brandUser.getProductFulfillmentPreferences(
                brandToken = brand.token,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(option1Token, option2Token),
                ),
            ).fulfillmentPreferencesByOptionToken,
        ).isEqualTo(
            mapOf(
                option1Token to FulfillmentPreferences(
                    productOptionToken = option1Token,
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
                option2Token to FulfillmentPreferences(
                    productOptionToken = option2Token,
                    fulfillmentBarcodes = listOf("Barcode_002"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
            ),
        )
    }

    @Test
    fun `rejects assigning a fulfillment barcode already used by another option of the same brand`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val option1Token = product.options[0].token!!
        val option2Token = product.options[1].token!!

        brandUser.updateProductFulfillmentPreferences(
            brandToken = brand.token,
            request = UpdateProductFulfillmentPreferencesRequest(
                updates = listOf(
                    FulfillmentPreferencesUpdate(
                        productOptionToken = option1Token,
                        fulfillmentBarcodes = listOf("Shared_Barcode"),
                        updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                            .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                            .build(),
                    ),
                ),
            ),
        )

        assertThatThrownBy {
            brandUser.updateProductFulfillmentPreferences(
                brandToken = brand.token,
                request = UpdateProductFulfillmentPreferencesRequest(
                    updates = listOf(
                        FulfillmentPreferencesUpdate(
                            productOptionToken = option2Token,
                            fulfillmentBarcodes = listOf("Shared_Barcode"),
                            updateMask = FieldMaskBuilder<FulfillmentPreferencesUpdate>()
                                .add(FulfillmentPreferencesUpdate::fulfillmentBarcodes)
                                .build(),
                        ),
                    ),
                ),
            )
        }.isBadRequest("Fulfillment barcode Shared_Barcode is already used—every option must have a unique barcode.")

        assertThat(
            brandUser.getProductFulfillmentPreferences(
                brandToken = brand.token,
                request = GetProductFulfillmentPreferencesRequest(
                    productOptionTokens = listOf(option1Token, option2Token),
                ),
            ).fulfillmentPreferencesByOptionToken,
        ).isEqualTo(
            mapOf(
                option1Token to FulfillmentPreferences(
                    productOptionToken = option1Token,
                    fulfillmentBarcodes = listOf("Shared_Barcode"),
                    fulfilledByFaireOutOfStockBehavior = STOP_SELLING,
                ),
            ),
        )
    }
}
