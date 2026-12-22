package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_ENTITY_RESOLUTION_HIGHLY_LIKELY_MATCH_MIN_SCORE
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_ENTITY_RESOLUTION_POTENTIAL_MATCH_MIN_SCORE
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_ENTITY_RESOLUTION_2
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionMatchClassifier.Candidate
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionMatchClassifier.Outcome
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionMatchClassifier.VariantState
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportJob
import com.faire.shop_integration.faire.brand.sync.variant_import.TriggerBrandPosProductOptionImportJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val UNUSABLE_LIFECYCLE_STATES = setOf(
    Product.LifecycleState.DRAFT,
    Product.LifecycleState.SOFT_DELETED,
)
private val CLAIMING_MATCH_STATUSES = setOf(MatchStatus.MATCHED, MatchStatus.IGNORED)

/**
 * Applies the matches from one entity resolution run to the brand's catalog.
 *
 * The run proposes, for each Shopify variant, the Faire option it most likely already exists as. Applying those
 * proposals here, rather than in the catalog import, lets us link existing Faire options before the importer runs, so it
 * does not create duplicates of products the brand already sells on Faire.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionMatchOutcomeApplier @Inject constructor(
    private val settings: Settings,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    private val pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory,
    private val jobPublisher: JobPublisher,
) {
    /**
     * Classifies each match by its confidence score and the catalog's current state, then acts on it.
     *
     * - Highly likely matches are linked now.
     * - Potential matches are saved as pending links, for the brand to confirm or deny.
     * - Everything else is left unlinked, and an import is published so it is created on Faire.
     *
     * The caller passes whole products only, because conflicts over a Faire option and the per-product counts are
     * resolved within one call.
     *
     * @return how many variants ended up in each outcome, which the caller adds to the request's progress.
     */
    fun applyEntityResolutionMatches(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbRequest: DbBrandEntityResolutionRequest,
        matches: List<BrandEntityResolutionMatch>,
    ): MatchOutcomeCounts {
        if (matches.isEmpty()) return MatchOutcomeCounts()

        val catalogState = loadCatalogStateForMatches(session, dbBrandLink, dbRequest, matches)
        val candidates = matches.map { catalogState.toCandidate(it) }
        val outcomes = EntityResolutionMatchClassifier.classify(
            candidates = candidates,
            potentialMatchMinScore = settings.get(SHOPIFY_ENTITY_RESOLUTION_POTENTIAL_MATCH_MIN_SCORE),
            highlyLikelyMatchMinScore = settings.get(SHOPIFY_ENTITY_RESOLUTION_HIGHLY_LIKELY_MATCH_MIN_SCORE),
        )
        val matchesByOutcome = matches.groupBy { outcomes.getValue(it.runItemKey) }
        linkHighlyLikelyMatches(session, dbBrandLink, catalogState, matchesByOutcome[Outcome.LINK].orEmpty())
        for (pendingMatch in matchesByOutcome[Outcome.PENDING].orEmpty()) {
            upsertPendingLink(session, dbBrandLink, dbRequest, catalogState, pendingMatch)
        }
        publishImportsForUnlinkedVariants(session, dbBrandLink, catalogState, matches, outcomes)
        session.addPostCommitTask { recordVariantsNotFound(candidates) }
        return countOutcomes(matches, outcomes)
    }

    /**
     * Publishes one import per product for its variants that found no match. Those variants have no Faire option yet,
     * so they must be created on Faire. The applier picks the import because only it knows which Faire product, if
     * any, the product's pending links point at.
     */
    private fun publishImportsForUnlinkedVariants(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        catalogState: CatalogStateForMatches,
        matches: List<BrandEntityResolutionMatch>,
        outcomes: Map<String, Outcome>,
    ) {
        for (productMatches in matches.groupBy { it.shopifyProductId }.values) {
            val matchesByOutcome = productMatches.groupBy { outcomes.getValue(it.runItemKey) }
            publishImportForProduct(
                session = session,
                dbBrandLink = dbBrandLink,
                catalogState = catalogState,
                noMatchMatches = matchesByOutcome[Outcome.NO_MATCH].orEmpty(),
                pendingMatches = matchesByOutcome[Outcome.PENDING].orEmpty(),
                hasNewLinks = matchesByOutcome.containsKey(Outcome.LINK),
                hasExistingLinks = matchesByOutcome.containsKey(Outcome.VARIANT_ALREADY_LINKED),
            )
        }
    }

    /**
     * Picks the import that creates a product's unmatched variants in the right place:
     *
     * - New links already publish the variant import through the post-match sync jobs, so nothing more is needed.
     * - A product with existing links gets a variant import trigger, which adds the variants to the linked Faire product.
     * - When enough pending links point at one Faire product ([EntityResolutionImportTargetResolver]), the variants are
     *   imported into that product, so confirming the links later does not split the product across two Faire products.
     * - Otherwise the whole product is created on Faire.
     */
    private fun publishImportForProduct(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        catalogState: CatalogStateForMatches,
        noMatchMatches: List<BrandEntityResolutionMatch>,
        pendingMatches: List<BrandEntityResolutionMatch>,
        hasNewLinks: Boolean,
        hasExistingLinks: Boolean,
    ) {
        if (noMatchMatches.isEmpty() || hasNewLinks) return

        val posProductId = catalogState.dbPosOptionsByShopifyVariantId
            .getValue(noMatchMatches.first().shopifyVariantExternalId)
            .product.id
        if (hasExistingLinks) {
            jobPublisher.publish(
                TriggerBrandPosProductOptionImportJob(posProductId = posProductId, brandLinkToken = dbBrandLink.token),
            )
            return
        }
        val targetFaireProductToken = EntityResolutionImportTargetResolver.resolve(
            pendingMatches.map { match ->
                EntityResolutionImportTargetResolver.PendingVariant(
                    faireProductToken = catalogState.dbFaireOptionsByToken.getValue(match.faireOptionToken).productToken,
                    confidenceScore = match.confidenceScore,
                )
            },
        )
        val job = if (targetFaireProductToken != null) {
            BrandPosProductOptionImportJob(
                posProductId = posProductId,
                brandLinkToken = dbBrandLink.token,
                targetFaireProductToken = targetFaireProductToken,
            )
        } else {
            CreateFaireBrandProductJob(brandLinkToken = dbBrandLink.token, posProductId = posProductId)
        }
        jobPublisher.publish(job)
    }

    /**
     * Links each Shopify variant to its matched Faire option, with the entity resolution match source.
     *
     * A link supersedes any pending link for the same Faire option, so that pending link is deleted. The sync jobs that
     * normally follow a manual match are published too, so linked variants start syncing inventory and prices.
     */
    private fun linkHighlyLikelyMatches(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        catalogState: CatalogStateForMatches,
        linkMatches: List<BrandEntityResolutionMatch>,
    ) {
        if (linkMatches.isEmpty()) return

        val dbOptionPairs = linkMatches.map { match ->
            catalogState.dbFaireOptionsByToken.getValue(match.faireOptionToken) to
                catalogState.dbPosOptionsByShopifyVariantId.getValue(match.shopifyVariantExternalId)
        }
        brandProductOptionMatcher.createOrUpdateMatches(
            session = session,
            dbBrandLink = dbBrandLink,
            dbOptionPairs = dbOptionPairs,
            matchSourceData = MatchSourceData.Simple(source = AUTOMATIC_BY_ENTITY_RESOLUTION_2),
        )
        for (match in linkMatches) {
            val dbPendingLink = catalogState.dbPendingLinksByFaireOptionToken[match.faireOptionToken] ?: continue
            if (dbPendingLink.status == BrandEntityResolutionPendingLinkStatus.PENDING) {
                session.delete(dbPendingLink)
            }
        }
        brandProductOptionMatcher.publishSyncJobsAfterProductMatching(
            session = session,
            dbBrandLink = dbBrandLink,
            posProductIdsToOptionIds = dbOptionPairs
                .map { (_, dbPosOption) -> dbPosOption }
                .groupBy({ it.product.id }, { it.id })
                .mapValues { (_, posOptionIds) -> posOptionIds.toSet() },
        )
    }

    /**
     * Counts each product's matches by outcome. The request keeps these totals so the brand can see how a run went.
     */
    private fun countOutcomes(matches: List<BrandEntityResolutionMatch>, outcomes: Map<String, Outcome>): MatchOutcomeCounts {
        return matches
            .groupBy { it.shopifyProductId }
            .values
            .map { productMatches ->
                val outcomeCounts = productMatches.groupingBy { outcomes.getValue(it.runItemKey) }.eachCount()
                MatchOutcomeCounts(
                    productCount = 1,
                    itemCount = productMatches.size,
                    matchedOptionCount = outcomeCounts[Outcome.LINK] ?: 0,
                    pendingOptionCount = outcomeCounts[Outcome.PENDING] ?: 0,
                    importedOptionCount = outcomeCounts[Outcome.NO_MATCH] ?: 0,
                    failedOptionCount = outcomeCounts[Outcome.VARIANT_NOT_FOUND] ?: 0,
                )
            }
            .fold(MatchOutcomeCounts()) { total, productCounts -> total + productCounts }
    }

    /**
     * Saves a potential match as a pending link, which keeps importers from creating the variant until the brand
     * decides. A Faire option has at most one pending link, so a newer run overwrites the row an earlier run left,
     * including its brand link if the brand has moved to another store.
     */
    private fun upsertPendingLink(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbRequest: DbBrandEntityResolutionRequest,
        catalogState: CatalogStateForMatches,
        match: BrandEntityResolutionMatch,
    ) {
        val dbExistingPendingLink = catalogState.dbPendingLinksByFaireOptionToken[match.faireOptionToken]
        if (dbExistingPendingLink == null) {
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                faireProductOptionToken = match.faireOptionToken,
                requestToken = dbRequest.token,
                shopifyVariantId = match.shopifyVariantExternalId,
                confidenceScore = match.confidenceScore,
            )
            return
        }

        dbExistingPendingLink.brandLink = dbBrandLink
        dbExistingPendingLink.requestToken = dbRequest.token
        dbExistingPendingLink.shopifyVariantId = match.shopifyVariantExternalId
        dbExistingPendingLink.confidenceScore = match.confidenceScore
        dbExistingPendingLink.status = BrandEntityResolutionPendingLinkStatus.PENDING
        session.update(dbExistingPendingLink)
    }

    /**
     * Loads, in a few bulk queries, everything needed to classify the matches: the Shopify and Faire options they name,
     * the variants in the request, existing matches on either side, and pending links. Loading it up front keeps the
     * per-match checks free of queries.
     */
    private fun loadCatalogStateForMatches(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbRequest: DbBrandEntityResolutionRequest,
        matches: List<BrandEntityResolutionMatch>,
    ): CatalogStateForMatches {
        val shopifyVariantIds = matches.mapToSet { it.shopifyVariantExternalId }
        val faireOptionTokens = matches.mapToSet { it.faireOptionToken }

        val dbPosOptionsByShopifyVariantId = PosProductOptionQueries
            .findByExternalIds(session, dbBrandLink.pos_link.id, shopifyVariantIds.map { it.toString() })
            .values
            .filterNot { it.deleted }
            .associateBy { it.external_id.toLong() }
        val dbFaireOptionsByToken = FaireBrandProductOptionQueries
            .findByTokens(session, faireOptionTokens)
            .associateBy { it.token }

        return CatalogStateForMatches(
            brandToken = dbBrandLink.faire_brand.token,
            requestToken = dbRequest.token,
            dbPosOptionsByShopifyVariantId = dbPosOptionsByShopifyVariantId,
            requestShopifyVariantIds = BrandEntityResolutionRequestOptionQueries.findShopifyVariantIdsByRequestToken(
                session = session,
                requestToken = dbRequest.token,
                shopifyVariantIds = shopifyVariantIds,
            ),
            linkedPosOptionIds = BrandProductOptionMatchQueries
                .getByPosOptionIds(
                    session = session,
                    brandLinkId = dbBrandLink.id,
                    posOptionIds = dbPosOptionsByShopifyVariantId.values.map { it.id },
                    matchStatuses = setOf(MatchStatus.MATCHED),
                )
                .mapNotNullTo(mutableSetOf()) { it.pos_product_option?.id },
            dbFaireOptionsByToken = dbFaireOptionsByToken,
            matchedFaireOptionTokens = BrandProductOptionMatchQueries
                .getByFaireOptionTokensAndMatchedStatuses(session, dbBrandLink.id, faireOptionTokens, CLAIMING_MATCH_STATUSES)
                .mapToSet { it.faireProductOptionToken },
            dbPendingLinksByFaireOptionToken = BrandEntityResolutionPendingLinkQueries
                .findByFaireProductOptionTokens(session, faireOptionTokens)
                .associateBy { it.faireProductOptionToken },
        )
    }

    /**
     * Counts matches whose Shopify variant could not be found, by reason. A rising count points to the run and the
     * catalog drifting apart, for example variants deleted after the request was created.
     */
    private fun recordVariantsNotFound(candidates: List<Candidate>) {
        for (candidate in candidates) {
            val reason = when (candidate.variantState) {
                VariantState.NOT_ON_POS_LINK -> EntityResolutionVariantNotFoundMetric.Reason.NOT_ON_POS_LINK
                VariantState.NOT_IN_REQUEST -> EntityResolutionVariantNotFoundMetric.Reason.NOT_IN_REQUEST
                VariantState.AVAILABLE, VariantState.ALREADY_LINKED -> continue
            }
            EntityResolutionVariantNotFoundMetric.increment(
                EntityResolutionVariantNotFoundMetric.Labels.REASON withValue reason,
            )
        }
    }

    /**
     * The catalog state that [loadCatalogStateForMatches] loaded for one set of matches. It turns each match into the
     * classifier's [Candidate].
     */
    private data class CatalogStateForMatches(
        val brandToken: Token<BRAND>,
        val requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        val dbPosOptionsByShopifyVariantId: Map<Long, DbPosProductOption>,
        val requestShopifyVariantIds: Set<Long>,
        val linkedPosOptionIds: Set<Id<DbPosProductOption>>,
        val dbFaireOptionsByToken: Map<Token<PRODUCT_OPTION>, DbFaireBrandProductOption>,
        val matchedFaireOptionTokens: Set<Token<PRODUCT_OPTION>>,
        val dbPendingLinksByFaireOptionToken: Map<Token<PRODUCT_OPTION>, DbBrandEntityResolutionPendingLink>,
    ) {
        fun toCandidate(item: BrandEntityResolutionMatch): Candidate {
            return Candidate(
                runItemKey = item.runItemKey,
                faireOptionToken = item.faireOptionToken,
                confidenceScore = item.confidenceScore,
                variantState = variantStateOf(item),
                isFaireOptionAvailable = isFaireOptionAvailable(item),
            )
        }

        private fun variantStateOf(item: BrandEntityResolutionMatch): VariantState {
            val dbPosOption = dbPosOptionsByShopifyVariantId[item.shopifyVariantExternalId]
            return when {
                dbPosOption == null -> VariantState.NOT_ON_POS_LINK
                item.shopifyVariantExternalId !in requestShopifyVariantIds -> VariantState.NOT_IN_REQUEST
                dbPosOption.id in linkedPosOptionIds -> VariantState.ALREADY_LINKED
                else -> VariantState.AVAILABLE
            }
        }

        /**
         * A Faire option is available while it can still take this match. Draft or deleted options and products are
         * not, nor are another brand's options, options already matched or ignored, or options this request already
         * suggested for another variant.
         */
        private fun isFaireOptionAvailable(item: BrandEntityResolutionMatch): Boolean {
            val dbFaireOption = dbFaireOptionsByToken[item.faireOptionToken] ?: return false
            val dbPendingLink = dbPendingLinksByFaireOptionToken[item.faireOptionToken]
            val isClaimedByThisRequest = dbPendingLink?.requestToken == requestToken &&
                dbPendingLink.status == BrandEntityResolutionPendingLinkStatus.PENDING
            return dbFaireOption.lifecycle_state2 !in UNUSABLE_LIFECYCLE_STATES &&
                dbFaireOption.product.lifecycle_state2 !in UNUSABLE_LIFECYCLE_STATES &&
                dbFaireOption.product.brand_token == brandToken &&
                item.faireOptionToken !in matchedFaireOptionTokens &&
                !isClaimedByThisRequest
        }
    }

    /** How many of a run's variants ended up in each outcome, added to the request's progress. */
    data class MatchOutcomeCounts(
        val productCount: Int = 0,
        val itemCount: Int = 0,
        val matchedOptionCount: Int = 0,
        val pendingOptionCount: Int = 0,
        val importedOptionCount: Int = 0,
        val failedOptionCount: Int = 0,
    ) {
        operator fun plus(other: MatchOutcomeCounts): MatchOutcomeCounts {
            return MatchOutcomeCounts(
                productCount = productCount + other.productCount,
                itemCount = itemCount + other.itemCount,
                matchedOptionCount = matchedOptionCount + other.matchedOptionCount,
                pendingOptionCount = pendingOptionCount + other.pendingOptionCount,
                importedOptionCount = importedOptionCount + other.importedOptionCount,
                failedOptionCount = failedOptionCount + other.failedOptionCount,
            )
        }
    }
}
