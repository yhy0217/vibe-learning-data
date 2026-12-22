package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.get
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPosProductMatchRecomputer @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val brandProductContentSyncPublisher: BrandProductContentSyncPublisher,
) {
    fun recomputeMatchStatusesForPosProduct(posLinkToken: Token<RETAILER_POS_LINK>, posProductId: Id<DbPosProduct>) {
        transactor.callPrimary { session ->
            val dbPosProduct = session.get(posProductId) ?: return@callPrimary
            val posProductOptionIds = dbPosProduct.options.mapToSet { it.id }

            recomputeMatchStatusesForPosProductOptions(
                posLinkToken = posLinkToken,
                posProductOptionIds = posProductOptionIds,
            )
        }
    }

    fun recomputeMatchStatusesForPosProductOptions(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductOptionIds: Collection<Id<DbPosProductOption>>,
    ) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(
                session,
                posLinkToken,
            ) ?: return@callPrimary

            val dbOptionMatches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                posOptionIds = posProductOptionIds,
            )

            val productIdToOptions: MutableMap<Id<DbPosProduct>, Set<Id<DbPosProductOption>>> = mutableMapOf()

            for (dbOptionMatch in dbOptionMatches) {
                val matchStatusChanged = dbOptionMatch.recomputeMatchStatus()
                if (matchStatusChanged) {
                    if (dbOptionMatch.match_status == MatchStatus.MATCHED) {
                        val dbPosProductOption = dbOptionMatch.pos_product_option!!
                        productIdToOptions[dbPosProductOption.product.id] =
                            productIdToOptions.getOrElse(dbPosProductOption.product.id) { setOf() } + dbPosProductOption.id
                    }
                    session.update(dbOptionMatch)
                }
            }

            for ((productId, optionIds) in productIdToOptions) {
                jobPublisher.publish(
                    PosProductOptionPriceChangedEventJob(
                        identifierToken = posLinkToken,
                        productId = productId,
                        optionIds = optionIds,
                    ),
                )
                jobPublisher.publish(
                    PushFaireBrandInventoryForPosOptionsJob(
                        identifierToken = dbBrandLink.token,
                        posProductOptionIds = optionIds.toList(),
                        triggeredBy = PRODUCT_MATCH,
                    ),
                )
            }

            brandProductContentSyncPublisher.publishPushAllContentJobs(
                session = session,
                dbBrandLink = dbBrandLink,
                posProductIds = productIdToOptions.keys,
            )
        }
    }
}
