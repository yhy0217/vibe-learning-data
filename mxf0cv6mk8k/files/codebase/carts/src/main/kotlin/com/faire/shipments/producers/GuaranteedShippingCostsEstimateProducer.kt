package com.faire.shipments.producers

import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.shipments.cost_prediction.GuaranteedShippingCostEstimator
import com.faire.shipments.cost_prediction.GuaranteedShippingEstimatesDataFetcher
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.cost_prediction.ShippingCostEstimateResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class GuaranteedShippingCostsEstimateProducer @Inject constructor(
    private val guaranteedShippingCostEstimator: GuaranteedShippingCostEstimator,
    private val guaranteedShippingEstimatesDataFetcher: GuaranteedShippingEstimatesDataFetcher,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        shippingCostEstimateRequest: ShippingCostEstimateRequest,
        cartProductOptions: Map<Token<TokenType.PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): ShippingCostEstimateResponse {
        return transactor.callPrimaryReadOnly {
            val shippingAddress = guaranteedShippingEstimatesDataFetcher.validateRequestAndGetShippingAddress(
                request = shippingCostEstimateRequest,
            )
                ?: return@callPrimaryReadOnly ShippingCostEstimateResponse()
            val brandTokens = shippingCostEstimateRequest.productOptionsInfoByBrandShippingWindow.keys.mapToSet { it.brandToken }

            val shippingZones = guaranteedShippingEstimatesDataFetcher.fetchBrandShippingZones(
                brandTokens = brandTokens,
                shippingAddress = shippingAddress,
            )
            if (shippingZones.isEmpty()) {
                return@callPrimaryReadOnly ShippingCostEstimateResponse()
            }

            val productOptionsByToken = cartProductOptions.mapValues { cartProductOption ->
                cartProductOption.value.toProductOptionForShippingCostEstimation().toProductOptionProto()
            }
            val productOptionTokens = productOptionsByToken.keys
            val packagesByBrand = guaranteedShippingEstimatesDataFetcher.loadBrandShippingPackages(shippingZones.keys)
            val weightsAndDimensions = guaranteedShippingEstimatesDataFetcher.loadShippingWeightsAndDimensions(
                productOptionTokens = productOptionTokens,
                productOptionsByToken = productOptionsByToken,
            )

            val shippingCostEstimateRequestWithFetchedField = shippingCostEstimateRequest.copy(
                shippingAddress = shippingAddress,
                packagesByBrand = packagesByBrand,
                shippingZones = shippingZones,
                weightsAndDimensions = weightsAndDimensions,
            )

            guaranteedShippingCostEstimator.estimateUsingDataFetcher(shippingCostEstimateRequestWithFetchedField)
        }
    }
}
