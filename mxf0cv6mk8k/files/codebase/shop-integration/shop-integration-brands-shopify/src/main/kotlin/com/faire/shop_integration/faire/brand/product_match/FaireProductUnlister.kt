package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PER_VARIANT_FAIRE_OPTION_UNLISTING_260729
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.shopify.webhook.UnlistFaireProductJob
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)

@Singleton
internal class FaireProductUnlister @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) {
    fun resolveForUnlistedPosProduct(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductExternalId: String,
    ): FaireUnlistTargets {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
            if (dbBrandLink == null) {
                logger.info { "No active brand link found for pos link $posLinkToken" }
                return@callReplicaReadOnly FaireUnlistTargets.EMPTY
            }

            val posProductOptionIds = PosProductOptionQueries.findIdsByProductExternalId(
                session = session,
                posLinkId = dbBrandLink.pos_link.id,
                productExternalId = posProductExternalId,
            )
            if (posProductOptionIds.isEmpty()) return@callReplicaReadOnly FaireUnlistTargets.EMPTY

            val matches = BrandProductOptionMatchQueries.getByPosOptionIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                posOptionIds = posProductOptionIds,
                matchStatuses = setOf(MatchStatus.MATCHED),
            )

            FaireUnlistTargetResolver.resolveUnlistTargets(
                session = session,
                brandLinkId = dbBrandLink.id,
                deletedPosOptionIds = posProductOptionIds.toSet(),
                matchesForDeletedPosOptions = matches,
            )
        }
    }

    fun resolveForDeletedPosProductOptions(
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductOptionIds: Collection<Id<DbPosProductOption>>,
    ): FaireUnlistTargets {
        if (posProductOptionIds.isEmpty()) return FaireUnlistTargets.EMPTY

        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                ?: return@callReplicaReadOnly FaireUnlistTargets.EMPTY

            val matches = BrandProductOptionMatchQueries.findByPosOptionIdsAndDeleted(
                session = session,
                brandLinkId = dbBrandLink.id,
                posOptionIds = posProductOptionIds,
                onlyIncludeDeleted = true,
                excludedMatchStatuses = setOf(MatchStatus.IGNORED),
            )

            FaireUnlistTargetResolver.resolveUnlistTargets(
                session = session,
                brandLinkId = dbBrandLink.id,
                deletedPosOptionIds = matches.mapNotNullToSet { it.pos_product_option?.id },
                matchesForDeletedPosOptions = matches,
            )
        }
    }

    fun publishUnlistJobs(targets: FaireUnlistTargets) {
        jobPublisher.publishInBatch(targets.productTokens.map { UnlistFaireProductJob(it) })

        val unlistingEnabledByBrand = settings.batchRead(
            identifiers = targets.optionTargets.mapToSet { it.brandToken },
            setting = ENABLE_SHOPIFY_PER_VARIANT_FAIRE_OPTION_UNLISTING_260729,
        )
        val (enabledTargets, disabledTargets) = targets.optionTargets.partition {
            unlistingEnabledByBrand[it.brandToken] == true
        }
        for (target in disabledTargets) {
            logger.info {
                "Skipping unlist of ${target.optionTokens.size} option(s) on product ${target.productToken} " +
                    "for brand ${target.brandToken}: per-variant option unlisting is disabled"
            }
        }

        jobPublisher.publishInBatch(
            enabledTargets.map {
                UnlistFaireProductOptionsJob(
                    identifierToken = it.productToken,
                    brandToken = it.brandToken,
                    productOptionTokens = it.optionTokens,
                )
            },
        )
    }
}
