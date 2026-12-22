package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShopifyProductResourceFeedbackService @Inject constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) {
    fun updateFeedbackForFaireBrandProductUpdate(
        brandToken: Token<BRAND>,
        faireBrandProductToken: Token<PRODUCT>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@callPrimaryReadOnly

            if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
                return@callPrimaryReadOnly
            }

            val dbFaireBrandProduct = FaireBrandProductQueries.findByToken(session, faireBrandProductToken)
            val posLinkAndProductIdPairs = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session,
                dbBrandLink.id,
                dbFaireBrandProduct.options.map { it.token },
            )
                .asSequence()
                .filter { it.pos_product_option != null }
                .filter { it.match_status == MatchStatus.MATCHED }
                .map { it.pos_product_option!!.product }
                .mapToSet { it.pos_link.token to it.id }

            for ((posLinkToken, posProductId) in posLinkAndProductIdPairs) {
                jobPublisher.publish(
                    TriggerPostShopifyProductResourceFeedbackJob(
                        posLinkToken = posLinkToken,
                        posProductId = posProductId,
                    ),
                )
            }
        }
    }
}
