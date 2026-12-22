package com.faire.product_promo_messages

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.shipments.LayoutBrandShippingZoneFetcher
import com.faire.layout.toRetailerProto
import com.faire.persistence.Transactor
import com.faire.product_detail_page.LayoutBrandToBrandConverter.toBrandProto
import com.faire.product_detail_page.ProductPageRetailerFetcher
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Endpoint
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the inputs `/product-promo-messages` needs and hands them to [ProductPromoMessagesResponseAssembler],
 * which owns every decision made from them.
 *
 * The product, brand and retailer share one replica transaction. Only a missing retailer is retried on primary.
 * The monolith reaches the same three through `owningBrandCache`, `wireCache` and `accountDataProviderFactory`.
 */
@Singleton
internal class ProductPromoMessagesResponseFetcher @Inject constructor(
    private val productPromoMessagesResponseAssembler: ProductPromoMessagesResponseAssembler,
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val retailerFetcher: ProductPageRetailerFetcher,
    private val brandShippingZoneFetcher: LayoutBrandShippingZoneFetcher,
) {
    fun fetch(productToken: Token<PRODUCT>, optionToken: Token<PRODUCT_OPTION>?): ProductPromoMessagesResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken

        val resolved = transactor.callReplicaReadOnly { session ->
            val product = ProductsQueries.findByToken(session, productToken)
            val dbBrand = BrandQueries.findByToken(session, product.brandToken)

            ResolvedInputs(
                brandToken = product.brandToken,
                brand = wireAdapter.toWire(dbBrand).toBrandProto(
                    shipsFromAddress = AddressQueries.findAddressProtoOrNull(session, dbBrand.shipsFromAddressToken),
                ),
                retailer = retailerToken?.let { retailerFetcher.findOrNull(session, it) },
                productMadeInCountry = product.madeInCountry,
            )
        }

        val retailer = resolved.retailer ?: retailerToken?.let {
            retailerFetcher.retryOnPrimary(it, Endpoint.PRODUCT_PROMO_MESSAGES)
        }
        return brandShippingZoneFetcher.withMemoizedShippingZones {
            productPromoMessagesResponseAssembler.assemble(
                productToken = productToken,
                optionToken = optionToken,
                sessionData = sessionData,
                retailer = retailer?.toRetailerProto(),
                brandToken = resolved.brandToken,
                brand = resolved.brand,
                productMadeInCountry = resolved.productMadeInCountry,
            )
        }
    }

    private data class ResolvedInputs(
        val brandToken: Token<BRAND>,
        val brand: Brand,
        val retailer: LayoutRetailer?,
        val productMadeInCountry: Country?,
    )
}
