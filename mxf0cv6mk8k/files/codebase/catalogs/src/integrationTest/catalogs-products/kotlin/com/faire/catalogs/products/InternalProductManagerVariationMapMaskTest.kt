package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.actions.shop_integration.updateProductPrices
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalUpdateProductOptionPricesRequest.InternalProductOptionPricesUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.ProductUpdate
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalProductOption
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val UPDATED_WHOLESALE_PRICE_CENTS = 5_00L
private const val UPDATED_RETAIL_PRICE_CENTS = 10_00L
private const val PRICE_CURRENCY = "USD"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class InternalProductManagerVariationMapMaskTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var internalProductManager: InternalProductManager

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `shop-integration options-only price update does not fail variationMap mask validation`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val productOptionToken = product.options.single().token!!
        val updatedPrices = listOf(
            InternalProductOption.Price(
                wholesalePrice = moneyOf(UPDATED_WHOLESALE_PRICE_CENTS, currencyCode = PRICE_CURRENCY),
                retailPrice = moneyOf(UPDATED_RETAIL_PRICE_CENTS, currencyCode = PRICE_CURRENCY),
            ),
        )

        val updatedProduct = catalogsRPCServiceClient.updateProductPrices(
            productToken = productToken,
            optionPrices = mapOf(
                productOptionToken to InternalProductOptionPricesUpdate(prices = updatedPrices),
            ),
        )

        val updatedPrice = updatedProduct.options.single().prices.single()
        with(updatedPrice) {
            assertThat(wholesalePrice).isEqualTo(updatedPrices.single().wholesalePrice)
            assertThat(retailPrice).isEqualTo(updatedPrices.single().retailPrice)
        }
    }

    @Test
    fun `internal update rejects variationMap without option variations masks`() {
        val product = productBuilderProvider.get()
            .addVariations("size", "S")
            .build(brand)
        val optionToUpdate = product.options.single().toBrandProductOptionUpdate(
            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                .add(BrandProductOptionUpdate::prices, BrandProductOptionUpdate::lifecycleState)
                .build(),
        )

        val variationMapWithAddedValue = product.variationMap!!.copy(
            entries = product.variationMap!!.entries.map { entry ->
                entry.copy(
                    values = listOf("S", "M"),
                    entryValues = listOf("S", "M").map { ProductVariationMap.Entry.Value(value_ = it) },
                )
            },
        )

        transactor.callPrimary { session ->
            assertThatThrownBy {
                internalProductManager.updateProductInSessionInternal(
                    session = session,
                    updateProductRequest = ProductUpdate(
                        product = product.toBrandProductUpdate().copy(
                            variationMap = variationMapWithAddedValue,
                            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                                .add(BrandProductUpdate::variationMap)
                                .add(BrandProductUpdate::options)
                                .build(),
                        ),
                        optionsToUpdate = listOf(optionToUpdate),
                    ),
                    source = ProductCreationSource.UNKNOWN,
                )
            }.isBadRequest("Cannot update variationMap without updating variations for all options")
        }
    }
}
