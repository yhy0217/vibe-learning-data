package com.faire.shop_integration.link.brand.preorder_sync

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
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_DATE_UPDATES_261215
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PREORDERS)
internal class BrandPreorderClassificationSyncEventListener @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val posLinkScoping: PosLinkScoping,
    private val shopifyPreorderClassificationService: ShopifyPreorderClassificationService,
    private val settings: Settings,
) : PosSyncEventListener {

    @Trace
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        val changedSignalSources = findChangedSignalSources(posProductChangeSet)
        if (changedSignalSources.isEmpty()) {
            return
        }
        publishRefreshForPreorderFieldChange(posLinkToken, changedSignalSources, setOf(posProductId))
    }

    @Trace
    override fun onSellingPlansUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductIds: Set<Id<DbPosProduct>>,
    ) {
        if (posProductIds.isEmpty()) {
            return
        }
        publishRefreshForPreorderFieldChange(posLinkToken, setOf(PreorderSignalSource.PREORDER_APP), posProductIds)
    }

    private fun publishRefreshForPreorderFieldChange(
        posLinkToken: Token<RETAILER_POS_LINK>,
        changedSignalSources: Set<PreorderSignalSource>,
        posProductIds: Set<Id<DbPosProduct>>,
    ) {
        posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            transactor.callPrimaryReadOnly { session ->
                val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                    ?: return@callPrimaryReadOnly

                val selectedSignalSources = shopifyPreorderClassificationService.findSelectedSignalSources(session, dbBrandLink)
                val isPreorderSyncOn = selectedSignalSources.isNotEmpty()

                val canChangePreorderClassification = changedSignalSources.any { it in selectedSignalSources }
                val canChangePreorderDates =
                    settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_PREORDER_DATE_UPDATES_261215) &&
                        changedSignalSources.any { it.canContainPreorderDates }

                if (!isPreorderSyncOn || !(canChangePreorderClassification || canChangePreorderDates)) {
                    return@callPrimaryReadOnly
                }

                jobPublisher.publishInBatch(
                    posProductIds.map { posProductId ->
                        RefreshPosProductPreorderStatusJob(
                            brandLinkToken = dbBrandLink.token,
                            posProductId = posProductId,
                            pushDatesForPreordersAlreadyOnFaire = canChangePreorderDates,
                        )
                    },
                )
            }
        }
    }

    private fun findChangedSignalSources(posProductChangeSet: ChangeSet): Set<PreorderSignalSource> {
        return findChangedProductSignalSources(posProductChangeSet) + findChangedVariantNameSignalSources(posProductChangeSet)
    }

    private fun findChangedProductSignalSources(posProductChangeSet: ChangeSet): Set<PreorderSignalSource> {
        return buildSet {
            if (posProductChangeSet.containsProperty(DbPosProduct::name)) {
                add(PreorderSignalSource.TITLE)
            }
            if (posProductChangeSet.containsProperty(DbPosProduct::description)) {
                add(PreorderSignalSource.DESCRIPTION)
            }
            if (posProductChangeSet.containsProperty(DbPosProduct::tags_v2)) {
                add(PreorderSignalSource.TAGS)
            }
            if (posProductChangeSet.containsProperty(DbShopifyPosProductTemplateSuffix::templateSuffix)) {
                add(PreorderSignalSource.THEME_TEMPLATE)
            }
        }
    }

    private fun findChangedVariantNameSignalSources(posProductChangeSet: ChangeSet): Set<PreorderSignalSource> {
        val optionsCollectionChange = posProductChangeSet[DbPosProduct::options] as? PropertyChange.Collection<Id<DbPosProductOption>>
            ?: return setOf()
        val variantNameChanged = optionsCollectionChange.updated.values.any { optionChangeSet ->
            optionChangeSet.containsProperty(DbPosProductOption::name)
        }
        return if (variantNameChanged) setOf(PreorderSignalSource.TITLE) else setOf()
    }
}
