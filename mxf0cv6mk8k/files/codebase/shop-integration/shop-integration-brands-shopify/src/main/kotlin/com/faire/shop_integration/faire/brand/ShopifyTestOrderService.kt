package com.faire.shop_integration.faire.brand

import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.PushShopifyTestOrderResponse
import com.faire.shop_integration.converters.FaireToShopifyBrandOrderConverter
import com.faire.shop_integration.faire.util.ShopifyUtil
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifyTestOrderService @Inject internal constructor(
    private val shopifyClient: ShopifyClient,
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val posLinkScoping: PosLinkScoping,
    private val clock: Clock,
    private val faireToShopifyBrandOrderConverter: FaireToShopifyBrandOrderConverter,
) {

    fun pushTestOrder(): PushShopifyTestOrderResponse {
        val (linkingData, shopifyOrder) = transactor.callPrimaryReadOnly { session ->
            val linkingData = session.load(brandLinkScoping.posLinkId).toLinkingData()
            val shopifyOrder = faireToShopifyBrandOrderConverter.toTestShopifyOrder(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
            )

            linkingData to shopifyOrder
        }

        val externalId = posLinkScoping.inTokenScopedContext(brandLinkScoping.posLinkToken, true) {
            val response = shopifyClient.createOrder(linkingData.toPosCredentials(), shopifyOrder)

            response.order!!.id
        }
        return PushShopifyTestOrderResponse(
            test_order_pushed_at = clock.currentTimeMillis(),
            order_url = ShopifyUtil.makeOrderUrl(linkingData.merchantId, externalId.toString()),
        )
    }
}
