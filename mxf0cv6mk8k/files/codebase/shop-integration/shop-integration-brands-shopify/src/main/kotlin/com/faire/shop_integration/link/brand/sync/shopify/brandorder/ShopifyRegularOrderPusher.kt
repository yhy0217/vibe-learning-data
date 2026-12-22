package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.shopify.ShopifyOrder
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.shopify.ShopifyDbPosOrderPersistor
import com.faire.shop_integration.syncpos.shopify.ShopifyOrderData
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

// TODO(mgulbronson): Rename to ShopifyBrandOrderPusher when genericizing ShopifyOrderPusher
@Singleton
internal class ShopifyRegularOrderPusher @Inject internal constructor(
    private val shopifyClient: ShopifyClient,
    private val shopifyDbPosOrderPersistor: ShopifyDbPosOrderPersistor,
) : ShopifyOrderPusher<ShopifyOrder, DbPosOrder>() {
    override fun pushOrderToShopify(
        posCredentials: PosCredentials,
        orderToCreate: ShopifyOrder,
    ): ShopifyOrderData.Regular {
        val createdShopifyOrder = shopifyClient.createOrder(
            posCredentials,
            orderToCreate,
        ).order!!
        return ShopifyOrderData.Regular(
            order = createdShopifyOrder,
            customerId = createdShopifyOrder.customer!!.id,
        )
    }

    override fun populateCustomerInfo(
        shopifyOrder: ShopifyOrder,
        shopifyCustomerInfo: ShopifyCustomerInfo,
        linkingData: LinkingData,
    ): ShopifyOrder {
        val shopifyCustomer = fetchShopifyCustomerDataAndBuildShopifyCustomerToSync(
            linkingData = linkingData,
            shopifyCustomerInfo = shopifyCustomerInfo,
            faireCustomerAsShopifyCustomer = shopifyOrder.customer!!,
        )

        return shopifyOrder.copy(customer = shopifyCustomer)
    }

    override fun createDbOrderEntity(
        session: WriteSession,
        posLinkId: Id<DbPosLink>,
        order: ShopifyOrder,
    ): DbPosOrder {
        return shopifyDbPosOrderPersistor.createShopifyOrder(session, posLinkId, order)
    }

    override fun setMatchCreatePersisted(
        session: WriteSession,
        dbOrderMatch: DbFaireBrandOrderMatch,
        dbOrderEntity: DbPosOrder,
    ) {
        val dbPosOrder = dbOrderEntity
        dbOrderMatch.syncStateManager.posOrderCreatePersisted(dbPosOrder)
    }
}
