package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.api.common.toValidatedToken
import com.faire.backfila.client.BackfillConfig
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.common.NeverNotify
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.persistence.load
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataQueries
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataResetter
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOptionTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
@NeverNotify
internal class UnlinkShopifyVariantImportMetadataBackfill @Inject constructor(
    private val transactor: Transactor,
) : YawnParameterizedBackfill<DbPosProductOption, UnlinkShopifyVariantImportMetadataBackfill.Params>() {

    data class Params(
        @Description("The RETAILER_POS_BRAND_LINK token of the Shopify Sales Channel brand link that owns the variants.")
        val brandLinkToken: String,
        @Description(
            "Comma-separated list of Shopify variant ids (pos_product_options.external_id) to unlink from variant " +
                "import metadata.",
        )
        val posProductOptionExternalIds: String,
    )

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosProductOption, *> {
        val brandLinkToken = config.parameters.brandLinkToken.toValidatedToken<RETAILER_POS_BRAND_LINK>()
        val posLinkId = BrandLinkQueries.findByToken(session, brandLinkToken).pos_link.id
        val externalIds = config.parameters.posProductOptionExternalIds
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        require(externalIds.isNotEmpty()) { "posProductOptionExternalIds resolved to an empty list" }

        return session.createYawnCriteria(DbPosProductOptionTable) { options ->
            addEq(options.pos_link_id, posLinkId)
            addIn(options.external_id, externalIds)
        }
    }

    override fun runBatch(keys: List<Id<DbPosProductOption>>, config: BackfillConfig<Params>) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            val brandLinkToken = config.parameters.brandLinkToken.toValidatedToken<RETAILER_POS_BRAND_LINK>()
            val brandLinkId = transactor.callPrimaryReadOnly { session ->
                BrandLinkQueries.findByToken(session, brandLinkToken).id
            }
            for (posProductOptionId in keys) {
                processPosProductOption(brandLinkId, posProductOptionId, config.dryRun)
            }
        }
    }

    private fun processPosProductOption(
        brandLinkId: Id<DbBrandLink>,
        posProductOptionId: Id<DbPosProductOption>,
        dryRun: Boolean,
    ) {
        val state = transactor.callPrimaryReadOnly { session ->
            readState(session, brandLinkId, posProductOptionId)
        }
        val context: Map<String, Any> = mapOf(
            "posProductOptionId" to posProductOptionId,
            "externalId" to state.externalId,
            "dryRun" to dryRun,
            "deleted" to state.deleted,
            "hasMatchedMatch" to state.hasMatchedMatch,
            "importMetadataPaused" to (state.importMetadataPaused?.toString() ?: "missing"),
        )

        val skipReason = when {
            state.deleted -> "POS product option is deleted"
            state.hasMatchedMatch -> "POS product option is matched to a live Faire product option"
            state.importMetadataPaused != true -> "Import metadata is already unlinked or missing"
            else -> null
        }
        if (skipReason != null) {
            logger.info("Skipping POS product option: $skipReason", context)
            return
        }

        if (dryRun) {
            logger.info("[dry-run] would unlink POS product option from variant import metadata", context)
            return
        }

        val result = transactor.callPrimary { session ->
            BrandPosProductOptionImportMetadataResetter.resetToUnlinked(
                session = session,
                brandLinkId = brandLinkId,
                posProductOptionId = posProductOptionId,
                createIfMissing = false,
            )
        }
        logger.info(
            "Unlinked POS product option from variant import metadata",
            context + mapOf("result" to result.name),
        )
    }

    private fun readState(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductOptionId: Id<DbPosProductOption>,
    ): PosProductOptionState {
        val dbPosProductOption = session.load(posProductOptionId)
        val hasMatchedMatch = BrandProductOptionMatchQueries.getByPosOptionIds(
            session = session,
            brandLinkId = brandLinkId,
            posOptionIds = listOf(posProductOptionId),
            matchStatuses = listOf(MatchStatus.MATCHED),
        ).isNotEmpty()
        val importMetadataPaused = BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
            session = session,
            brandLinkId = brandLinkId,
            posProductOptionIds = listOf(posProductOptionId),
        )[posProductOptionId]?.wasMatchedAfterLastMadeAvailable

        return PosProductOptionState(
            externalId = dbPosProductOption.external_id,
            deleted = dbPosProductOption.deleted,
            hasMatchedMatch = hasMatchedMatch,
            importMetadataPaused = importMetadataPaused,
        )
    }

    private data class PosProductOptionState(
        val externalId: String,
        val deleted: Boolean,
        val hasMatchedMatch: Boolean,
        val importMetadataPaused: Boolean?,
    )
}
