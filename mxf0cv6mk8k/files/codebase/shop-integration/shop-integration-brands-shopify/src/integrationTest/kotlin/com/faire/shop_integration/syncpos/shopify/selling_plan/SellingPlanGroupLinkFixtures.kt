package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SellingPlanGroupLinkFixtures @Inject constructor(
    private val persistor: ShopifySellingPlanGroupPersistor,
) {
    fun createGroup(
        session: WriteSession,
        dbPosLink: DbPosLink,
        externalId: String,
        dbTemplateSellingPlanGroup: DbShopifySellingPlanGroup,
    ): DbShopifySellingPlanGroup {
        val sellingPlanGroupSaveSummary = persistor.saveSellingPlanGroups(
            session = session,
            dbPosLink = dbPosLink,
            groups = listOf(
                SellingPlanGroupData(
                    externalId = ExternalSellingPlanGroupId(externalId),
                    name = dbTemplateSellingPlanGroup.name,
                    merchantCode = dbTemplateSellingPlanGroup.merchantCode,
                    appId = dbTemplateSellingPlanGroup.appId,
                    plans = listOf(),
                ),
            ),
            skipDeletedSellingPlanGroups = false,
        ).single()
        return session.load(sellingPlanGroupSaveSummary.sellingPlanGroupId)
    }
}
