package com.faire.shipments

import com.faire.carts.BrandCartItemsHashService
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CartShippingCostEstimateQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.carts.proto.GetCartShippingCostEstimateResponse.ShippingCostEstimateResults
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingCostResult
import com.faire.shipments.CartsCalculateShippingCostEstimationMetric.Labels.IS_DEFERRED
import com.faire.shipments.cost.BrandAndShippingWindow
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShippingCostEstimateFetcher @Inject constructor(
    private val transactor: Transactor,
    private val brandCartItemsHashService: BrandCartItemsHashService,
) {
    fun getShippingCostEstimateResults(
        cartToken: Token<TokenType.CART>,
        brandTokens: Collection<Token<TokenType.BRAND>>,
    ): List<ShippingCostEstimateResults> {
        if (brandTokens.isEmpty()) return listOf()

        return transactor.callPrimaryReadOnly { session ->
            val dbCartShippingCostEstimates = CartShippingCostEstimateQueries.getEstimatesForBrandsInCart(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
            )

            val lightCartItems = CartQueries.findAllItemsWithPositiveQuantityForBrandsLight(
                session = session,
                cartToken = cartToken,
                brandTokens = brandTokens,
            )

            // Fetch expected shipping windows for the referenced product options via a separate lightweight query.
            val productOptionTokens = lightCartItems.mapToSet { it.productOptionToken }
            val optionOrderabilityData =
                ProductOptionQueries.getOrderabilityByTokens(session, productOptionTokens)
                    .associateBy({ it.productOptionToken }, { it.getExpectedShippingWindow() })

            val cartItemsForHashing = lightCartItems.map { info ->
                info.toCartItemForShippingCostEstimation(
                    shippingWindow = optionOrderabilityData[info.productOptionToken],
                )
            }

            val cartItemsHashByBrandAndShippingWindow = brandCartItemsHashService.getBrandCartItemsHashPerShippingWindow(
                cartItems = cartItemsForHashing,
            )

            dbCartShippingCostEstimates.asSequence()
                .map { dbEstimate ->
                    val brandAndShippingWindow = BrandAndShippingWindow(dbEstimate.brandToken, dbEstimate.shippingWindow)
                    val cartItemsHashMatch =
                        cartItemsHashByBrandAndShippingWindow[brandAndShippingWindow] == dbEstimate.cartItemsHash

                    // Record the metric for whether the cart items hash matches the estimate, meaning the estimate is deferred
                    // when there is a mismatch.
                    CartsCalculateShippingCostEstimationMetric.record(1, IS_DEFERRED withValue cartItemsHashMatch)

                    if (!cartItemsHashMatch) {
                        ShippingCostEstimateResults(
                            brandToken = dbEstimate.brandToken.id,
                            shippingWindow = dbEstimate.shippingWindow?.toProto(),
                            shippingCostResult = ShippingCostResult(
                                estimatedCost = ShippingCostEstimate(
                                    brandToken = dbEstimate.brandToken.id,
                                    isDeferred = true,
                                ),
                            ),
                        )
                    } else {
                        ShippingCostEstimateResults(
                            brandToken = dbEstimate.brandToken.id,
                            shippingWindow = dbEstimate.shippingWindow?.toProto(),
                            shippingCostResult = ShippingCostResult(
                                estimatedCost = ShippingCostEstimate(
                                    expectedCost = dbEstimate.estimatedShippingCost,
                                    source = dbEstimate.estimatePolicy,
                                    brandToken = dbEstimate.brandToken.id,
                                ),
                                freeShippingInformation = dbEstimate.freeShippingReason?.let { reason ->
                                    FreeShippingInformation(reason = reason)
                                },
                            ),
                        )
                    }
                }.toList()
        }
    }
}
