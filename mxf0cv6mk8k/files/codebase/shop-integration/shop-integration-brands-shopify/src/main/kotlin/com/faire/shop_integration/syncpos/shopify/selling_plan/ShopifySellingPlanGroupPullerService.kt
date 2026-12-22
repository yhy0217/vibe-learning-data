package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_SELLING_PLAN_GROUP_PRODUCT_OPTION_WRITE_CHUNK_SIZE
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventNotifier
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupProductOptionDiffCalculator.SellingPlanGroupProductOptionDiffChunk
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifySellingPlanGroupPullerService @Inject constructor(
    private val posLinkScoping: PosLinkScoping,
    private val settings: Settings,
    private val transactor: Transactor,
    private val fetcher: ShopifySellingPlanGroupFetcher,
    private val persistor: ShopifySellingPlanGroupPersistor,
    private val removeService: ShopifySellingPlanGroupRemoveService,
    private val posSyncEventNotifier: PosSyncEventNotifier,
) {
    fun pullSellingPlanGroup(groupExternalId: ExternalSellingPlanGroupId): ShopifySellingPlanGroupPullResult {
        val sellingPlanGroupVersionBeforeFetch = transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupQueries.singleOrNullByExternalId(session, posLinkScoping.posLinkId, groupExternalId)?.version
        }
        val fetchedSellingPlanGroup = fetcher.fetchGroupWithProductAndVariantIds(groupExternalId)
        if (fetchedSellingPlanGroup == null) {
            removeService.removeSellingPlanGroup(groupExternalId)
            return ShopifySellingPlanGroupPullResult.DONE
        }

        val savedSellingPlanGroup = transactor.callPrimary { session ->
            val dbExistingSellingPlanGroup = ShopifySellingPlanGroupQueries.singleOrNullByExternalId(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                externalId = groupExternalId,
            )
            if (dbExistingSellingPlanGroup?.version != sellingPlanGroupVersionBeforeFetch) return@callPrimary null
            persistor.saveSellingPlanGroups(
                session = session,
                dbPosLink = session.load(posLinkScoping.posLinkId),
                groups = listOf(fetchedSellingPlanGroup.data),
                skipDeletedSellingPlanGroups = false,
            ).single()
        } ?: return ShopifySellingPlanGroupPullResult.DEFERRED
        val sellingPlanGroupId = savedSellingPlanGroup.sellingPlanGroupId
        val writeChunkSize = settings.get(SHOPIFY_SELLING_PLAN_GROUP_PRODUCT_OPTION_WRITE_CHUNK_SIZE)
        var expectedVersion = savedSellingPlanGroup.versionAfterCommit

        val (existingOptionIdsByProductId, sellingPlanGroupProductOptionDiffChunks) = transactor.callPrimaryReadOnly { session ->
            val existingOptionIdsByProductId =
                ShopifySellingPlanGroupProductOptionQueries.findProductAndOptionIdsBySellingPlanGroupId(session, sellingPlanGroupId)
                    .groupBy(keySelector = { it.productId }, valueTransform = { it.productOptionId })
                    .mapValues { (_, optionIds) -> optionIds.toSet() }
            val optionIdsFromFetchedVariants = PosProductOptionQueries.findProductAndOptionIdsByOptionExternalIds(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                externalOptionIds = fetchedSellingPlanGroup.variantExternalIds,
            )
            val optionIdsFromFetchedProducts = PosProductOptionQueries.findProductAndOptionIdsByProductExternalIds(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                externalProductIds = fetchedSellingPlanGroup.productExternalIds,
            )
            val targetOptionIdsByProductId = (optionIdsFromFetchedVariants + optionIdsFromFetchedProducts)
                .groupBy(keySelector = { it.posProductId }, valueTransform = { it.posProductOptionId })
                .mapValues { (_, optionIds) -> optionIds.toSet() }
            val sellingPlanGroupProductOptionDiffChunks = ShopifySellingPlanGroupProductOptionDiffCalculator.calculateDiffChunkedByProduct(
                existingOptionIdsByProductId = existingOptionIdsByProductId,
                targetOptionIdsByProductId = targetOptionIdsByProductId,
                maxChangesPerChunk = writeChunkSize,
            )
            existingOptionIdsByProductId to sellingPlanGroupProductOptionDiffChunks
        }
        val existingProductIdsToNotify =
            if (savedSellingPlanGroup.groupOrPlansChanged) existingOptionIdsByProductId.keys else setOf()
        notifySellingPlanUpdateForExistingProductsNotInDiff(
            productOptionDiffChunks = sellingPlanGroupProductOptionDiffChunks,
            existingProductIdsToNotify = existingProductIdsToNotify,
        )

        for (productOptionDiffs in sellingPlanGroupProductOptionDiffChunks) {
            val versionAfterCommit = transactor.callPrimary { session ->
                val dbSellingPlanGroup = session.load(sellingPlanGroupId)
                if (dbSellingPlanGroup.version != expectedVersion) return@callPrimary null
                persistor.addProductOptionsToSellingPlanGroup(
                    session = session,
                    dbSellingPlanGroup = dbSellingPlanGroup,
                    productOptionIds = productOptionDiffs.productOptionIdsToAddByProductId.values.flatten().toSet(),
                )
                persistor.removeProductOptionsFromSellingPlanGroup(
                    session = session,
                    dbSellingPlanGroup = dbSellingPlanGroup,
                    productOptionIds = productOptionDiffs.productOptionIdsToRemoveByProductId.values.flatten().toSet(),
                )
                session.flush()
                dbSellingPlanGroup.version + 1
            } ?: return ShopifySellingPlanGroupPullResult.DEFERRED
            expectedVersion = versionAfterCommit
            posSyncEventNotifier.fireSellingPlansUpdated(
                posLinkToken = posLinkScoping.posLinkToken,
                posProductIds = productIdsWithChangedOptions(productOptionDiffs),
            )
        }
        return ShopifySellingPlanGroupPullResult.DONE
    }

    /**
     * Products already on the selling plan group are not in the diff, but still need a notification because the
     * selling plan group itself may have changed.
     */
    private fun notifySellingPlanUpdateForExistingProductsNotInDiff(
        productOptionDiffChunks: List<SellingPlanGroupProductOptionDiffChunk>,
        existingProductIdsToNotify: Set<Id<DbPosProduct>>,
    ) {
        val productIdsWithChangedOptions = productOptionDiffChunks.flatMapTo(mutableSetOf()) { productOptionDiffs ->
            productIdsWithChangedOptions(productOptionDiffs)
        }
        posSyncEventNotifier.fireSellingPlansUpdated(
            posLinkToken = posLinkScoping.posLinkToken,
            posProductIds = existingProductIdsToNotify - productIdsWithChangedOptions,
        )
    }

    private fun productIdsWithChangedOptions(productOptionDiffs: SellingPlanGroupProductOptionDiffChunk): Set<Id<DbPosProduct>> {
        return productOptionDiffs.productOptionIdsToAddByProductId.keys + productOptionDiffs.productOptionIdsToRemoveByProductId.keys
    }
}

internal enum class ShopifySellingPlanGroupPullResult {
    DONE,
    DEFERRED,
}
