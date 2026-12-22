package com.faire.shop_integration.faire.brand.sync.out_of_stock_policy

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class BrandOutOfStockPolicyChangedPosSyncEventListener @Inject internal constructor(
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
        if (!hasProductPolicyInputChanged(posProductChangeSet)) {
            return
        }

        posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = true) {
            transactor.callReplicaReadOnly { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                    ?: return@callReplicaReadOnly
                if (!dbBrandLink.outOfStockPolicySync ||
                    !settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918)
                ) {
                    return@callReplicaReadOnly
                }

                jobPublisher.publish(
                    FaireProductOutOfStockPolicyChangedJob(
                        brandLinkToken = dbBrandLink.token,
                        posProductId = posProductId,
                    ),
                )
            }
        }
    }

    private fun hasProductPolicyInputChanged(posProductChangeSet: ChangeSet): Boolean {
        val optionsCollectionChange = posProductChangeSet[DbPosProduct::options] as? PropertyChange.Collection<Id<DbPosProductOption>>
            ?: return false
        if (optionsCollectionChange.added.isNotEmpty() || optionsCollectionChange.removed.isNotEmpty()) {
            return true
        }
        return optionsCollectionChange.updated.values.any { optionChangeSet ->
            optionChangeSet.containsProperty(DbPosProductOption::sellsWhenOutOfStock) ||
                optionChangeSet.containsProperty(DbPosProductOption::deleted)
        }
    }
}
