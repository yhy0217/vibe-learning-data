package com.faire.shipments

import com.faire.carts.persistence.BrandShippingPackageQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapNotNullValues
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandShippingPackage
import com.faire.proto.data.ProductOption
import com.faire.shipments.cost_prediction.GuaranteedShippingCostEstimator
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class CartsGuaranteedShippingCostEstimatorDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : GuaranteedShippingCostEstimator.DataLoader {
    override fun loadBrandShippingPackages(
        brandTokens: Collection<Token<TokenType.BRAND>>,
    ): Map<Token<TokenType.BRAND>, List<BrandShippingPackage>> {
        return transactor.callReplicaReadOnly { session ->
            BrandShippingPackageQueries.getPackagesForBrands(session, brandTokens)
                .mapNotNullValues { (_, packages) ->
                    packages.map { wireAdapter.toWire(it) }
                }
        }
    }

    override fun getProductOptionsByTokens(
        productTokensByOptionToken: Map<Token<TokenType.PRODUCT_OPTION>, Token<TokenType.PRODUCT>>,
    ): Map<Token<TokenType.PRODUCT_OPTION>, ProductOption> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByTokens(session, productTokensByOptionToken.keys)
                .map { it.toProductOptionForShippingCostEstimate(wireAdapter) }
        }.associateBy { it.token }
            .mapValues { it.value.toProductOptionProto() }
    }
}
