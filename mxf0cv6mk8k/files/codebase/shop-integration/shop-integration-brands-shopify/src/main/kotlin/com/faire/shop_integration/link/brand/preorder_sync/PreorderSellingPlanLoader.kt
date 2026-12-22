package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.mapToSet
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderSellingPlan
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanCategory
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanQueries

internal object PreorderSellingPlanLoader {
    /**
     * The undeleted preorder plans of each option's undeleted selling plan groups. Options in no undeleted group are left
     * out.
     */
    fun loadSellingPlansByOptionId(
        session: ReadSession,
        posProductOptionIds: Set<Id<DbPosProductOption>>,
    ): Map<Id<DbPosProductOption>, List<PreorderSellingPlan>> {
        val groupIdsByOptionId = ShopifySellingPlanGroupProductOptionQueries
            .findUndeletedGroupIdsByPosProductOptionIds(session, posProductOptionIds)
        val preorderPlansByGroupId = ShopifySellingPlanQueries
            .findUndeletedNamesAndFulfillmentsInCategoryByGroupIds(
                session = session,
                groupIds = groupIdsByOptionId.mapToSet { (_, groupId) -> groupId },
                category = ShopifySellingPlanCategory.PRE_ORDER,
            )
            .groupBy(
                keySelector = { it.sellingPlanGroupId },
                valueTransform = { plan ->
                    PreorderSellingPlan(
                        name = plan.name,
                        fulfillmentTrigger = plan.fulfillmentTrigger,
                        fulfillmentExactTime = plan.fulfillmentExactTime,
                    )
                },
            )
        return groupIdsByOptionId
            .groupBy(keySelector = { (optionId, _) -> optionId }, valueTransform = { (_, groupId) -> groupId })
            .mapValues { (_, groupIds) ->
                groupIds.flatMap { groupId -> preorderPlansByGroupId[groupId].orEmpty() }
            }
    }
}
