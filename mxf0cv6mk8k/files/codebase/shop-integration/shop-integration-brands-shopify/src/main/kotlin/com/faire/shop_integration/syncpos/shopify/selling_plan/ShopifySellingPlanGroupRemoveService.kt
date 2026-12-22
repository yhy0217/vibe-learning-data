package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_SELLING_PLAN_GROUP_PRODUCT_OPTION_WRITE_CHUNK_SIZE
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.listener.PosSyncEventNotifier
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifySellingPlanGroupRemoveService @Inject constructor(
    private val posLinkScoping: PosLinkScoping,
    private val settings: Settings,
    private val transactor: Transactor,
    private val persistor: ShopifySellingPlanGroupPersistor,
    private val posSyncEventNotifier: PosSyncEventNotifier,
) {
    fun removeSellingPlanGroup(sellingPlanGroupExternalId: ExternalSellingPlanGroupId) {
        val sellingPlanGroupId = transactor.callPrimary { session ->
            val dbSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                externalId = sellingPlanGroupExternalId,
            )
            if (dbSellingPlanGroup == null) {
                persistor.createDeletedSellingPlanGroupPlaceholder(
                    session = session,
                    dbPosLink = session.load(posLinkScoping.posLinkId),
                    externalId = sellingPlanGroupExternalId,
                )
                return@callPrimary null
            }
            persistor.markSellingPlanGroupDeleted(session, dbSellingPlanGroup)
            dbSellingPlanGroup.id
        } ?: return

        val removalBatchSize = settings.get(SHOPIFY_SELLING_PLAN_GROUP_PRODUCT_OPTION_WRITE_CHUNK_SIZE)
        do {
            val removedOptionIdsByProductId = transactor.callPrimary { session ->
                val optionIdsToRemoveByProductId = ShopifySellingPlanGroupProductOptionQueries.findProductAndOptionIdsBySellingPlanGroupId(
                    session = session,
                    sellingPlanGroupId = sellingPlanGroupId,
                    maxResults = removalBatchSize,
                )
                    .groupBy(keySelector = { it.productId }, valueTransform = { it.productOptionId })
                    .mapValues { (_, optionIds) -> optionIds.toSet() }
                val optionIdsToRemove = optionIdsToRemoveByProductId.values.flatten().toSet()
                if (optionIdsToRemove.isNotEmpty()) {
                    persistor.removeProductOptionsFromSellingPlanGroup(
                        session = session,
                        dbSellingPlanGroup = session.load(sellingPlanGroupId),
                        productOptionIds = optionIdsToRemove,
                    )
                }
                optionIdsToRemoveByProductId
            }
            val removedSellingPlanGroupProductOptionCount = removedOptionIdsByProductId.values.sumOf { optionIds -> optionIds.size }
            if (removedSellingPlanGroupProductOptionCount > 0) {
                posSyncEventNotifier.fireSellingPlansUpdated(posLinkScoping.posLinkToken, removedOptionIdsByProductId.keys)
            }
        } while (removedSellingPlanGroupProductOptionCount == removalBatchSize)
    }
}
