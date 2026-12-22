package com.faire.shop_integration.faire.brand

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import com.faire.shop_integration.syncpos.shopify.inventory.ShopifyInventoryLevelPullForPosOptionsJob
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

/**
 * POS sync listener that reacts to a product option's `track_inventory` flag changing. Untracking
 * (true -> false) just pushes null. Re-tracking (false -> true) pulls the option's live Shopify
 * quantity first, since local inventory data can't be trusted for an option that was untracked.
 */
@Singleton
internal class BrandTrackInventoryChangedPosSyncEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val posLinkScoping: PosLinkScoping,
    private val settings: Settings,
) : PosSyncEventListener {

    @Trace
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        val trackInventoryTransitions = collectTrackInventoryTransitions(posProductChangeSet)
        if (trackInventoryTransitions.newlyUntrackedOptionIds.isEmpty() &&
            trackInventoryTransitions.newlyTrackedOptionIds.isEmpty()
        ) {
            return
        }

        posLinkScoping.inTokenScopedContext(posLinkToken, true) {
            transactor.callReplicaReadOnly { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                    ?: return@callReplicaReadOnly

                val isUntrackedInventoryHandlingEnabled = settings.get(
                    dbBrandLink.faire_brand.token,
                    ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619,
                )
                if (!isUntrackedInventoryHandlingEnabled) {
                    return@callReplicaReadOnly
                }

                if (trackInventoryTransitions.newlyUntrackedOptionIds.isNotEmpty()) {
                    publishInventoryPushForUntrackedOptions(
                        brandToken = dbBrandLink.faire_brand.token,
                        brandLinkToken = dbBrandLink.token,
                        optionIds = trackInventoryTransitions.newlyUntrackedOptionIds,
                    )
                }
                if (trackInventoryTransitions.newlyTrackedOptionIds.isNotEmpty()) {
                    publishInventoryPullAndPushForNewlyTrackedOptions(
                        brandToken = dbBrandLink.faire_brand.token,
                        posLinkToken = posLinkToken,
                        optionIds = trackInventoryTransitions.newlyTrackedOptionIds,
                    )
                }
            }
        }
    }

    private fun collectTrackInventoryTransitions(posProductChangeSet: ChangeSet): TrackInventoryTransitions {
        val optionsCollectionChange = posProductChangeSet[DbPosProduct::options] as? PropertyChange.Collection<Id<DbPosProductOption>>
            ?: return TrackInventoryTransitions(setOf(), setOf())

        val newlyUntrackedOptionIds = mutableSetOf<Id<DbPosProductOption>>()
        val newlyTrackedOptionIds = mutableSetOf<Id<DbPosProductOption>>()

        for ((optionId, optionChangeSet) in optionsCollectionChange.updated) {
            // Must cast to Scalar<Boolean?>, not Scalar<Boolean>: track_inventory is nullable, and the
            // non-null cast would unbox a null oldValue/newValue and throw.
            val trackInventoryChange = optionChangeSet[DbPosProductOption::track_inventory] as? PropertyChange.Scalar<Boolean?>
                ?: continue
            when {
                trackInventoryChange.oldValue == true && trackInventoryChange.newValue == false ->
                    newlyUntrackedOptionIds.add(optionId)
                trackInventoryChange.oldValue == false && trackInventoryChange.newValue == true ->
                    newlyTrackedOptionIds.add(optionId)
            }
        }

        return TrackInventoryTransitions(newlyUntrackedOptionIds, newlyTrackedOptionIds)
    }

    private fun publishInventoryPushForUntrackedOptions(
        brandToken: Token<BRAND>,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        optionIds: Set<Id<DbPosProductOption>>,
    ) {
        logger.filteredInfo(brandToken) {
            "Publishing product option inventory push for newly-untracked options for brand $brandToken"
        }
        jobPublisher.publish(
            PushFaireBrandInventoryForPosOptionsJob(
                identifierToken = brandLinkToken,
                posProductOptionIds = optionIds.toList(),
                triggeredBy = INVENTORY_UPDATE_EVENT_FOR_SINGLE_PRODUCT_OPTION,
            ),
        )
    }

    private fun publishInventoryPullAndPushForNewlyTrackedOptions(
        brandToken: Token<BRAND>,
        posLinkToken: Token<RETAILER_POS_LINK>,
        optionIds: Set<Id<DbPosProductOption>>,
    ) {
        logger.filteredInfo(brandToken) {
            "Publishing live inventory level pull for newly-tracked options for brand $brandToken"
        }
        jobPublisher.publish(
            ShopifyInventoryLevelPullForPosOptionsJob(
                identifierToken = posLinkToken,
                posProductOptionIds = optionIds.toList(),
            ),
        )
    }

    private data class TrackInventoryTransitions(
        val newlyUntrackedOptionIds: Set<Id<DbPosProductOption>>,
        val newlyTrackedOptionIds: Set<Id<DbPosProductOption>>,
    )
}
