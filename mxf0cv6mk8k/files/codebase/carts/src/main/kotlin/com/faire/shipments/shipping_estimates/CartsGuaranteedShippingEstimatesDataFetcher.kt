package com.faire.shipments.shipping_estimates

import com.faire.carts.persistence.BrandShippingPackageQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullValues
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandShippingPackage
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.ProductOption
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.cost_prediction.GuaranteedShippingCostEstimator
import com.faire.shipments.cost_prediction.GuaranteedShippingEstimatesDataFetcher
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.cost_prediction.WeightsAndDimensionsLoader
import com.faire.shipments.data.WeightAndDimensions
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class CartsGuaranteedShippingEstimatesDataFetcher @Inject internal constructor(
    private val brandShippingZoneFetcher: BrandShippingZoneFetcher,
    private val weightsAndDimensionsLoader: WeightsAndDimensionsLoader,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : GuaranteedShippingEstimatesDataFetcher {
    override fun loadBrandShippingPackages(
        brandTokens: Collection<Token<BRAND>>,
    ): Map<Token<BRAND>, List<BrandShippingPackage>> {
        return transactor.callReplicaReadOnly { session ->
            BrandShippingPackageQueries.getPackagesForBrands(session, brandTokens)
                .mapNotNullValues { (_, packages) ->
                    packages.map { wireAdapter.toWire(it) }
                }
        }
    }

    override fun loadShippingWeightsAndDimensions(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        productOptionsByToken: Map<Token<PRODUCT_OPTION>, ProductOption>,
    ): Map<Token<PRODUCT_OPTION>, WeightAndDimensions> {
        return weightsAndDimensionsLoader.loadShippingWeightsAndDimensions(productOptionTokens, productOptionsByToken)
    }

    override fun fetchBrandShippingZones(
        brandTokens: Set<Token<BRAND>>,
        shippingAddress: ShippingCostEstimateAddress,
    ): Map<Token<BRAND>, BrandShippingZone> {
        return brandShippingZoneFetcher.fetchBrandShippingZones(brandTokens, shippingAddress)
    }

    override fun validateRequestAndGetShippingAddress(request: ShippingCostEstimateRequest): ShippingCostEstimateAddress? {
        return if (request.shippingEstimatePolicy in GuaranteedShippingCostEstimator.GUARANTEED_SHIPPING_ESTIMATE_POLICIES) {
            request.shippingAddress
        } else {
            null
        }
    }
}
