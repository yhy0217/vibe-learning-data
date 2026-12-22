package com.faire.test.shop_integration.brands_shopify

import com.faire.persistence.WriteSession
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlan
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroup
import com.faire.shop_integration.syncpos.shopify.selling_plan.DbShopifySellingPlanGroupProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanCategory
import jakarta.inject.Inject

internal class PreorderSellingPlanSeeder @Inject internal constructor(
    private val sellingPlanGroupFactory: DbShopifySellingPlanGroup.Factory,
    private val sellingPlanFactory: DbShopifySellingPlan.Factory,
    private val sellingPlanGroupProductOptionFactory: DbShopifySellingPlanGroupProductOption.Factory,
) {
    fun seed(session: WriteSession, dbPosLink: DbPosLink, dbPosOptions: Collection<DbPosProductOption>) {
        val dbGroup = sellingPlanGroupFactory.create(
            session = session,
            dbPosLink = dbPosLink,
            externalId = "preorder-group",
            name = "Pre-order",
            merchantCode = "preorder-group",
            appId = null,
        )
        sellingPlanFactory.create(
            session = session,
            dbPosLink = dbPosLink,
            dbSellingPlanGroup = dbGroup,
            externalId = "preorder-plan",
            name = "Pre-order",
            category = ShopifySellingPlanCategory.PRE_ORDER,
            fulfillmentTrigger = null,
            fulfillmentExactTime = null,
        )
        for (dbPosOption in dbPosOptions) {
            sellingPlanGroupProductOptionFactory.create(session, dbGroup, dbPosOption)
        }
    }
}
