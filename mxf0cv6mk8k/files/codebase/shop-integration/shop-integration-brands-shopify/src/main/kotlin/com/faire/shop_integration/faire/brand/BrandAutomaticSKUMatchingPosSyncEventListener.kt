package com.faire.shop_integration.faire.brand

import com.faire.changetracking.ChangeSet
import com.faire.changetracking.CollectionChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class BrandAutomaticSKUMatchingPosSyncEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
) : PosSyncEventListener {
    @Trace
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        @Suppress("UNCHECKED_CAST")
        val optionsChanges = posProductChangeSet[DbPosProduct::options] as CollectionChangeSet<Id<DbPosProductOption>>?
            ?: return // no need to run SKU matching if no options have been changed

        val brandLinkId = fetchActiveBrandLinkIdWithAutoSKUMatchingEnabled(posLinkToken) ?: return
        val addedAndDeletedSKUs = getAddedAndDeletedSKUs(optionsChanges)
        val updatedSKUs = getUpdatedSKUs(optionsChanges)

        // if no SKUs were changed, no need to run the matcher
        if (addedAndDeletedSKUs.isEmpty && updatedSKUs.isEmpty) {
            return
        }

        brandProductOptionMatcher.runAutomaticSkuMatcher(
            brandLinkId = brandLinkId,
            createdOptionSkus = addedAndDeletedSKUs.added,
            deletedOptionSkus = addedAndDeletedSKUs.deleted,
            updatedOptionSkusBefore = updatedSKUs.before,
            updatedOptionSkusAfter = updatedSKUs.after,
        )
    }

    @Trace
    private fun fetchActiveBrandLinkIdWithAutoSKUMatchingEnabled(
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): Id<DbBrandLink>? {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                ?: return@callPrimaryReadOnly null

            if (!dbBrandLink.automaticProductMatching) {
                return@callPrimaryReadOnly null
            }

            dbBrandLink.id
        }
    }

    @Trace
    private fun getAddedAndDeletedSKUs(
        optionsChanges: CollectionChangeSet<Id<DbPosProductOption>>,
    ): AddedAndDeletedSKUs {
        return transactor.callPrimaryReadOnly { session ->
            // Using session.load to leverage the entity cache to avoid hitting the database unnecessarily. Because this
            // listener runs synchronously, all the options have already been loaded in the current session.
            AddedAndDeletedSKUs(
                added =
                optionsChanges.added.mapNotNullToSet { session.load(it).sku } + getUndeletedSKUs(session, optionsChanges),
                deleted = optionsChanges.removed.mapNotNullToSet { session.load(it).sku },
            )
        }
    }

    private fun getUpdatedSKUs(
        optionsChanges: CollectionChangeSet<Id<DbPosProductOption>>,
    ): UpdatedSKUs {
        val updatedSKUsBefore = mutableSetOf<String>()
        val updatedSKUsAfter = mutableSetOf<String>()

        for (skuChange in optionsChanges.updated.values.mapNotNull { it[DbPosProductOption::sku] }) {
            if (skuChange.oldValue != null) {
                updatedSKUsBefore.add(skuChange.oldValue!!)
            }

            if (skuChange.newValue != null) {
                updatedSKUsAfter.add(skuChange.newValue!!)
            }
        }

        return UpdatedSKUs(
            before = updatedSKUsBefore,
            after = updatedSKUsAfter,
        )
    }

    private fun getUndeletedSKUs(
        session: ReadSession,
        optionsChanges: CollectionChangeSet<Id<DbPosProductOption>>,
    ): Set<String> {
        return optionsChanges.updated
            .asSequence()
            .filter { it.value[DbPosProductOption::deleted]?.newValue == false }
            .mapNotNullToSet { session.load(it.key).sku }
    }

    private data class AddedAndDeletedSKUs(
        val added: Set<String>,
        val deleted: Set<String>,
    ) {
        val isEmpty = added.isEmpty() && deleted.isEmpty()
    }

    private data class UpdatedSKUs(
        val before: Set<String>,
        val after: Set<String>,
    ) {
        val isEmpty = before.isEmpty() && after.isEmpty()
    }
}
