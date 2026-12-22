package com.faire.carts.actions

import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric
import com.faire.carts.metrics.CartUpdateResponseShadowComparisonMetric.Result
import com.faire.carts.metrics.CartUpdateWriteTransactionReadsMetric
import com.faire.carts.metrics.CartUpdateWriteTransactionReadsMetric.Path
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class UpdateCartProducerGraphIntegrationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    fun `returns the same response as the current path for an update that changes and removes items`() {
        val brand = testSetupHelper.createBrand()
        val otherBrand = testSetupHelper.createBrand()
        val keptProduct = productBuilderProvider.get().build(brand)
        val removedProduct = productBuilderProvider.get().build(brand)
        val otherBrandProduct = productBuilderProvider.get().build(otherBrand)

        fun updateAndRemove(): UpdateCartResponseV2 {
            val retailerUser = retailerUserTesterFactory.create()
            retailerUser.addToCart(otherBrandProduct)
            val cartItemTokenByProduct = retailerUser.addToCart(keptProduct, removedProduct)
                .getAllCartItems()
                .associate { it.productToken to it.token }
            return retailerUser.updateCart(
                listOf(
                    CartItemForUpdate(token = cartItemTokenByProduct[keptProduct.token.id], quantity = 4L),
                    CartItemForUpdate(token = cartItemTokenByProduct[removedProduct.token.id], quantity = 0L),
                ),
            )
        }

        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, false)
        val currentPathResponse = updateAndRemove()
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, true)
        val graphResponse = updateAndRemove()

        assertThat(graphResponse.brandCarts.map { it.brandToken }).containsExactly(brand.token.id)
        assertThat(graphResponse.getAllCartItems().map { it.productToken to it.quantity })
            .containsExactly(keptProduct.token.id to 4L)
        assertThat(graphResponse.toComparableResponse()).isEqualTo(currentPathResponse.toComparableResponse())
    }

    @Test
    fun `the response shadow on the current path matches the cart fetch`() {
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, false)
        val brand = testSetupHelper.createBrand()
        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(productBuilderProvider.get().build(testSetupHelper.createBrand()))

        retailerUser.addToCart(productBuilderProvider.get().build(brand), productBuilderProvider.get().build(brand))

        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric)
            .withLabels(CartUpdateResponseShadowComparisonMetric.Labels.RESULT withValue Result.MATCH)
            .hasCountOf(2)
        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric)
            .withLabels(CartUpdateResponseShadowComparisonMetric.Labels.RESULT withValue Result.MISMATCH)
            .recordedNoMetrics()
    }

    @Test
    fun `does not shadow the response when the update runs through the producer graphs`() {
        retailerUserTesterFactory.create().addToCart(productBuilderProvider.get().build(testSetupHelper.createBrand()))

        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `does not shadow the response for retailers outside the auto-resolution skip treatment`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123, false)
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, false)

        retailerUserTesterFactory.create().addToCart(productBuilderProvider.get().build(testSetupHelper.createBrand()))

        MetricAssert.assertThatMetric(CartUpdateResponseShadowComparisonMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `times the reads inside the write transaction by path`() {
        val product = productBuilderProvider.get().build(testSetupHelper.createBrand())
        val retailerUser = retailerUserTesterFactory.create()

        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, false)
        retailerUser.updateCart(listOf(product.toCartItemForUpdate(quantity = 1L)))
        settingsMutator.writeSingleValue(ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124, true)
        retailerUser.updateCart(listOf(product.toCartItemForUpdate(quantity = 2L)))

        MetricAssert.assertThatMetric(CartUpdateWriteTransactionReadsMetric)
            .withLabels(CartUpdateWriteTransactionReadsMetric.Labels.PATH withValue Path.CURRENT)
            .hasCountOf(1L)
        MetricAssert.assertThatMetric(CartUpdateWriteTransactionReadsMetric)
            .withLabels(CartUpdateWriteTransactionReadsMetric.Labels.PATH withValue Path.PRODUCER_GRAPH)
            .hasCountOf(1L)
    }

    private fun UpdateCartResponseV2.toComparableResponse(): ComparableResponse = ComparableResponse(
        brandCarts = brandCarts.map { brandCart ->
            ComparableBrandCart(
                brandToken = brandCart.brandToken,
                quantityByProduct = brandCart.cartItems.values.associate { it.productToken to it.quantity },
                removedQuantityByProduct = brandCart.removedCartItems.values.associate { it.productToken to it.quantity },
            )
        },
        updatedBrands = updatedBrandData.map { brandData ->
            ComparableUpdatedBrand(
                brandToken = brandData.brandToken,
                amountAdded = brandData.amountAdded?.amountCents,
                updatedCartItemCount = brandData.updatedCartItemTokens.size,
                justReachedMinimum = brandData.justReachedMinimum,
            )
        },
    )

    private data class ComparableResponse(
        val brandCarts: List<ComparableBrandCart>,
        val updatedBrands: List<ComparableUpdatedBrand>,
    )

    private data class ComparableBrandCart(
        val brandToken: String?,
        val quantityByProduct: Map<String?, Long?>,
        val removedQuantityByProduct: Map<String?, Long?>,
    )

    private data class ComparableUpdatedBrand(
        val brandToken: String?,
        val amountAdded: Long?,
        val updatedCartItemCount: Int,
        val justReachedMinimum: Boolean?,
    )
}
