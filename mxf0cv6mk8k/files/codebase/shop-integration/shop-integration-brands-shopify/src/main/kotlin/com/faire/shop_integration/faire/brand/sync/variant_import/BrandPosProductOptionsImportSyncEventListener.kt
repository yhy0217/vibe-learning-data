package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.listener.PosSyncEventListener
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)

@Singleton
internal class BrandPosProductOptionsImportSyncEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,

    @Named("brandPosProductOptionImportEnableListeners")
    private val brandPosProductOptionImportEnableListeners: Boolean,
) : PosSyncEventListener {
    override fun onPosProductUpdated(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
    ) {
        if (!brandPosProductOptionImportEnableListeners) {
            logger.filteredInfo(posLinkToken) { "Brand pos product option import listeners are disabled" }
            return
        }

        if (posProductChangeSet[DbPosProduct::deleted]?.newValue == true) {
            logger.filteredInfo(posLinkToken) { "Ignoring deleted pos product $posProductId for pos product option" }
            return
        }

        if (!hasNewOrUpdatedProductOptions(posProductChangeSet)) {
            logger.filteredInfo(posLinkToken) { "Ignoring pos product $posProductId with no new or updated options" }
            return
        }

        transactor.callPrimaryReadOnly { session ->
            val dbPosProduct = session.load(posProductId)

            if (dbPosProduct.pos_link.posSource != SHOPIFY_SALES_CHANNEL_BRAND) {
                logger.filteredInfo(posLinkToken) {
                    "Ignoring pos product $posProductId for pos link ${dbPosProduct.pos_link_id} " +
                        "with source ${dbPosProduct.pos_link.posSource}"
                }
                return@callPrimaryReadOnly
            }

            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, dbPosProduct.pos_link_id)
            if (dbBrandLink == null) {
                logger.filteredInfo(posLinkToken) {
                    "Ignoring pos product $posProductId due to missing active brand link"
                }
                return@callPrimaryReadOnly
            }

            if (dbBrandLink.integrationOnboardingStage != PREFERENCES_SAVED) {
                logger.filteredInfo(posLinkToken) {
                    "Ignoring pos product $posProductId due to incomplete onboarding"
                }
                return@callPrimaryReadOnly
            }

            jobPublisher.publish(
                TriggerBrandPosProductOptionImportJob(
                    posProductId = posProductId,
                    brandLinkToken = dbBrandLink.token,
                ),
            )
        }
    }

    private fun hasNewOrUpdatedProductOptions(posProductChangeSet: ChangeSet): Boolean {
        val optionsChangeSet = posProductChangeSet[DbPosProduct::options] ?: return false
        return optionsChangeSet.added.isNotEmpty() || optionsChangeSet.updated.isNotEmpty()
    }
}
