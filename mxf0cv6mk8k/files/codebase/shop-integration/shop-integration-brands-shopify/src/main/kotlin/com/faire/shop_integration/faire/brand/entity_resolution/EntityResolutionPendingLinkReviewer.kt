package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Confirm
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Deny
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionPendingLinkDecision.Edit
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.sync.variant_import.TriggerBrandPosProductOptionImportJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionPendingLinkReviewer @Inject constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val jobPublisher: JobPublisher,
) {
    fun applyDecisions(decisions: List<EntityResolutionPendingLinkDecision>) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(linkScoping.brandLinkId)
            val dbPendingLinksByToken = loadPendingLinks(session, dbBrandLink, decisions)
            val editTokens = decisions.filterIsInstance<Edit>().map { it.faireProductOptionToken }
            val dbOptionMatchesByToken = BrandProductOptionMatchQueries
                .findByFaireOptionTokens(session, dbBrandLink.id, editTokens)
                .associateBy { it.faireProductOptionToken }

            val decisionsToApply = decisions.filter { decision ->
                val dbPendingLink = dbPendingLinksByToken.getValue(decision.faireProductOptionToken)
                val linkedVariantId = dbOptionMatchesByToken[decision.faireProductOptionToken]
                    ?.takeIf { it.isMatched() }
                    ?.pos_product_option
                    ?.external_id
                needsChange(decision, dbPendingLink.status, dbPendingLink.shopifyVariantId, linkedVariantId)
            }
            val editsToApply = decisionsToApply.filterIsInstance<Edit>()
            verifyEditedVariantsHaveNoPendingLinks(
                session = session,
                dbBrandLink = dbBrandLink,
                editsToApply = editsToApply,
                deniedTokens = decisions.filterIsInstance<Deny>().mapToSet { it.faireProductOptionToken },
            )

            val dbFaireOptionsByToken = FaireBrandProductOptionQueries
                .findAllByTokens(session, decisionsToApply.filterNot { it is Deny }.map { it.faireProductOptionToken })
                .associateBy { it.token }
            val dbConfirmedPosOptions = confirm(
                session = session,
                dbBrandLink = dbBrandLink,
                dbPendingLinks = decisionsToApply
                    .filterIsInstance<Confirm>()
                    .map { dbPendingLinksByToken.getValue(it.faireProductOptionToken) },
                dbFaireOptionsByToken = dbFaireOptionsByToken,
            )
            val dbEditedPosOptions = editsToApply.mapNotNull { edit ->
                edit(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    edit = edit,
                    dbPendingLink = dbPendingLinksByToken.getValue(edit.faireProductOptionToken),
                    dbFaireOption = dbFaireOptionsByToken.getValue(edit.faireProductOptionToken),
                    dbOptionMatch = dbOptionMatchesByToken[edit.faireProductOptionToken],
                )
            }
            val confirmedFinalLinks = decisionsToApply.filterIsInstance<Confirm>().map {
                it.faireProductOptionToken to dbPendingLinksByToken.getValue(it.faireProductOptionToken).shopifyVariantId
            }
            val editedFinalLinks = editsToApply.map { it.faireProductOptionToken to it.editedShopifyVariantId }
            for ((faireOptionToken, shopifyVariantId) in confirmedFinalLinks + editedFinalLinks) {
                brandProductOptionMatcher.verifyNotMatchedToOtherFaireProduct(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    dbFaireOption = dbFaireOptionsByToken.getValue(faireOptionToken),
                    externalPosOptionId = shopifyVariantId.toString(),
                )
            }
            val dbLinkedPosOptions = dbConfirmedPosOptions + dbEditedPosOptions
            val dbDeniedPendingLinks = decisionsToApply
                .filterIsInstance<Deny>()
                .map { dbPendingLinksByToken.getValue(it.faireProductOptionToken) }
            for (dbDeniedPendingLink in dbDeniedPendingLinks) {
                setStatus(session, dbDeniedPendingLink, BrandEntityResolutionPendingLinkStatus.DENIED)
            }

            val linkedFaireOptionTokens = decisionsToApply.filterNot { it is Deny }.map { it.faireProductOptionToken }
            if (linkedFaireOptionTokens.isNotEmpty()) {
                brandProductOptionMatcher.publishJobsAfterManualMatching(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    matchedFaireOptionTokens = linkedFaireOptionTokens,
                    dbMatchedPosOptions = dbLinkedPosOptions,
                )
            }
            val dbEditedPendingLinks = editsToApply.map { dbPendingLinksByToken.getValue(it.faireProductOptionToken) }
            publishImportsForReleasedVariants(
                session = session,
                dbBrandLink = dbBrandLink,
                releasedShopifyVariantIds = (dbDeniedPendingLinks + dbEditedPendingLinks).map { it.shopifyVariantId },
                linkedPosProductIds = dbLinkedPosOptions.mapToSet { it.product.id },
            )
        }
    }

    private fun loadPendingLinks(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        decisions: List<EntityResolutionPendingLinkDecision>,
    ): Map<Token<PRODUCT_OPTION>, DbBrandEntityResolutionPendingLink> {
        val tokens = decisions.map { it.faireProductOptionToken }
        val dbPendingLinksByToken = BrandEntityResolutionPendingLinkQueries
            .findByBrandLinkAndFaireProductOptionTokens(session, dbBrandLink.id, tokens)
            .associateBy { it.faireProductOptionToken }
        val missingTokens = tokens - dbPendingLinksByToken.keys
        if (missingTokens.isNotEmpty()) {
            throw badRequest("No pending link found for Faire options $missingTokens")
        }
        return dbPendingLinksByToken
    }

    private fun needsChange(
        decision: EntityResolutionPendingLinkDecision,
        status: BrandEntityResolutionPendingLinkStatus,
        proposedShopifyVariantId: Long,
        linkedShopifyVariantId: String?,
    ): Boolean {
        if (decision is Edit && decision.editedShopifyVariantId == proposedShopifyVariantId) {
            throw badRequest(
                "EDIT must pick a Shopify variant other than the proposed one; use CONFIRM [token=${decision.faireProductOptionToken}]",
            )
        }
        if (status == BrandEntityResolutionPendingLinkStatus.PENDING) return true

        val isRepeat = when (decision) {
            is Confirm -> status == BrandEntityResolutionPendingLinkStatus.CONFIRMED
            is Deny -> status == BrandEntityResolutionPendingLinkStatus.DENIED
            is Edit ->
                status == BrandEntityResolutionPendingLinkStatus.EDITED &&
                    linkedShopifyVariantId == decision.editedShopifyVariantId.toString()
        }
        if (!isRepeat) {
            throw badRequest("The pending link for Faire option ${decision.faireProductOptionToken} is already $status")
        }
        return false
    }

    private fun verifyEditedVariantsHaveNoPendingLinks(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        editsToApply: List<Edit>,
        deniedTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        val blockingVariantIds = BrandEntityResolutionPendingLinkQueries
            .findPendingByBrandLinkAndShopifyVariantIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                shopifyVariantIds = editsToApply.map { it.editedShopifyVariantId },
            )
            .filterNot { it.faireProductOptionToken in deniedTokens }
            .mapToSet { it.shopifyVariantId }
        if (blockingVariantIds.isNotEmpty()) {
            throw badRequest(
                "Edited Shopify variants $blockingVariantIds have pending links of their own; deny them in the same request",
            )
        }
    }

    private fun confirm(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbPendingLinks: List<DbBrandEntityResolutionPendingLink>,
        dbFaireOptionsByToken: Map<Token<PRODUCT_OPTION>, DbFaireBrandProductOption>,
    ): List<DbPosProductOption> {
        if (dbPendingLinks.isEmpty()) return listOf()

        val posLinkId = dbBrandLink.pos_link.id
        val dbPosOptionsByExternalId = PosProductOptionQueries
            .findByExternalIds(session, posLinkId, dbPendingLinks.map { it.shopifyVariantId.toString() })
        val dbOptionPairs = dbPendingLinks.map { dbPendingLink ->
            val externalId = dbPendingLink.shopifyVariantId.toString()
            val dbPosOption = dbPosOptionsByExternalId[externalId]
                ?: throw EntityNotFoundException("Could not find external product option $externalId for $posLinkId")
            dbFaireOptionsByToken.getValue(dbPendingLink.faireProductOptionToken) to dbPosOption
        }
        unIgnoreMatches(session, dbBrandLink, dbPendingLinks.map { it.faireProductOptionToken })
        brandProductOptionMatcher.createOrUpdateMatches(
            session = session,
            dbBrandLink = dbBrandLink,
            dbOptionPairs = dbOptionPairs,
            matchSourceData = MatchSourceData.Simple(source = AUTOMATIC_BY_ENTITY_RESOLUTION_2),
        )
        for (dbPendingLink in dbPendingLinks) {
            setStatus(session, dbPendingLink, BrandEntityResolutionPendingLinkStatus.CONFIRMED)
        }
        return dbOptionPairs.map { (_, dbPosOption) -> dbPosOption }
    }

    private fun unIgnoreMatches(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        faireOptionTokens: List<Token<PRODUCT_OPTION>>,
    ) {
        val dbIgnoredMatches = BrandProductOptionMatchQueries
            .findByFaireOptionTokens(session, dbBrandLink.id, faireOptionTokens)
            .filter { it.match_status == MatchStatus.IGNORED }
        for (dbIgnoredMatch in dbIgnoredMatches) {
            dbIgnoredMatch.unIgnoreMatch()
            session.update(dbIgnoredMatch)
        }
    }

    private fun edit(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        edit: Edit,
        dbPendingLink: DbBrandEntityResolutionPendingLink,
        dbFaireOption: DbFaireBrandProductOption,
        dbOptionMatch: DbBrandProductOptionMatch?,
    ): DbPosProductOption? {
        val dbUpdatedOptionMatch = brandProductOptionMatcher.updateMatchManually(
            session = session,
            externalPosOptionId = edit.editedShopifyVariantId.toString(),
            dbFaireOption = dbFaireOption,
            dbExistingOptionMatch = dbOptionMatch,
            dbBrandLink = dbBrandLink,
            manualMatchStatus = ManualMatchStatus.MATCHED,
        )
        setStatus(session, dbPendingLink, BrandEntityResolutionPendingLinkStatus.EDITED)
        return dbUpdatedOptionMatch.pos_product_option
    }

    private fun setStatus(
        session: WriteSession,
        dbPendingLink: DbBrandEntityResolutionPendingLink,
        status: BrandEntityResolutionPendingLinkStatus,
    ) {
        dbPendingLink.status = status
        session.update(dbPendingLink)
    }

    private fun publishImportsForReleasedVariants(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        releasedShopifyVariantIds: List<Long>,
        linkedPosProductIds: Set<Id<DbPosProduct>>,
    ) {
        if (releasedShopifyVariantIds.isEmpty()) return

        val dbReleasedPosProducts = PosProductOptionQueries
            .findByExternalIds(session, dbBrandLink.pos_link.id, releasedShopifyVariantIds.map { it.toString() })
            .values
            .asSequence()
            .filterNot { it.deleted || it.product.id in linkedPosProductIds }
            .map { it.product }
            .distinctBy { it.id }
        for (dbPosProduct in dbReleasedPosProducts) {
            val job = when {
                BrandProductOptionMatchQueries.getMatchedFaireBrandProductTokens(session, dbBrandLink.id, dbPosProduct.id).isNotEmpty() ->
                    TriggerBrandPosProductOptionImportJob(posProductId = dbPosProduct.id, brandLinkToken = dbBrandLink.token)

                hasPendingLinks(session, dbBrandLink, dbPosProduct) -> continue

                else -> CreateFaireBrandProductJob(brandLinkToken = dbBrandLink.token, posProductId = dbPosProduct.id)
            }
            jobPublisher.publish(job)
        }
    }

    private fun hasPendingLinks(session: WriteSession, dbBrandLink: DbBrandLink, dbPosProduct: DbPosProduct): Boolean {
        return BrandEntityResolutionPendingLinkQueries
            .findPendingShopifyVariantIds(
                session = session,
                brandLinkId = dbBrandLink.id,
                shopifyVariantIds = dbPosProduct.undeletedOptions.map { it.external_id.toLong() },
            )
            .isNotEmpty()
    }
}
