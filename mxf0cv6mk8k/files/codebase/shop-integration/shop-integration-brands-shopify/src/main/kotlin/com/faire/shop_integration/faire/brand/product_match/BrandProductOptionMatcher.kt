package com.faire.shop_integration.faire.brand.product_match

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandMatchRequest.BrandMatch
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.order_match.ConvertMatchedBrandOrdersJob
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch.Factory.MatchSourceData
import com.faire.shop_integration.faire.brand.product_match.SkuMatchReconciliationResolver.Decision
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater.InventoryPushType.PRODUCT_MATCH
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.match.MatchedPair
import com.faire.shop_integration.match.RunAutomaticSkuMatcherJob
import com.faire.shop_integration.match.SkuProductMatcher
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.TrackInventoryUpdatedAtWriter
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJob
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)

// Batch size when bulk-updating matches
private const val UPDATE_BATCH_SIZE = 100
private const val REPLACE_MATCHES_BATCH_SIZE = 1000

@Singleton
internal class BrandProductOptionMatcher @Inject internal constructor(
    private val transactor: Transactor,
    private val brandProductOptionMatchFactory: DbBrandProductOptionMatch.Factory,
    private val linkScoping: BrandLinkScoping,
    private val skuProductMatcher: SkuProductMatcher,
    private val jobPublisher: JobPublisher,
    private val brandProductContentSyncPublisher: BrandProductContentSyncPublisher,
    private val clock: Clock,
) {

    fun createMatchesForAllOptionsWithoutThem(session: WriteSession) {
        val dbBrandLink = session.load(linkScoping.brandLinkId)
        val dbFaireBrandProductOptions = BrandProductOptionMatchQueries.listProductOptionsMissingMatches(
            session = session,
            brandToken = linkScoping.faireBrandToken,
            brandLinkId = linkScoping.brandLinkId,
        )
        for (dbFaireBrandProductOption in dbFaireBrandProductOptions) {
            brandProductOptionMatchFactory.create(
                session = session,
                brandLink = dbBrandLink,
                dbFaireBrandProductOption = dbFaireBrandProductOption,
            )
        }
    }

    fun createMatchRowsForOptionsIfMissing(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbFaireBrandProductOptions: List<DbFaireBrandProductOption>,
    ) {
        val dbOptionsByToken = dbFaireBrandProductOptions.associateBy { it.token }
        val missingTokens = BrandProductOptionMatchQueries.findFaireOptionTokensMissingMatches(
            session = session,
            brandLinkId = dbBrandLink.id,
            faireOptionTokens = dbOptionsByToken.keys,
        )

        for (token in missingTokens) {
            brandProductOptionMatchFactory.create(
                session = session,
                brandLink = dbBrandLink,
                dbFaireBrandProductOption = dbOptionsByToken.getValue(token),
            )
        }
    }

    fun updateMatchesForDeletedOptions(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbFaireBrandProductOptions: List<DbFaireBrandProductOption>,
    ) {
        for (option in dbFaireBrandProductOptions) {
            if (option.lifecycle_state2 == Product.LifecycleState.SOFT_DELETED) {
                maybeMarkMatchAsFaireDeleted(
                    session = session,
                    faireOptionToken = option.token,
                    brandLinkId = dbBrandLink.id,
                )
            }
        }
    }

    /**
     * Matches all unmatched product options for a pos link and brand link pair asynchronously.
     */
    fun runAutomaticProductMatchingAsync(brandLinkToken: Token<RETAILER_POS_BRAND_LINK>) {
        jobPublisher.publish(RunAutomaticSkuMatcherJob(brandLinkToken))
    }

    @Trace
    fun runAutomaticSkuMatcher(
        brandLinkId: Id<DbBrandLink>,
        createdOptionSkus: Collection<String>,
        deletedOptionSkus: Collection<String>,
        updatedOptionSkusBefore: Collection<String>,
        updatedOptionSkusAfter: Collection<String>,
    ) {
        val skusToMatch = skuProductMatcher.collectImpactedSkus(
            createdOptionSkus = createdOptionSkus,
            deletedOptionSkus = deletedOptionSkus,
            updatedOptionSkusBefore = updatedOptionSkusBefore,
            updatedOptionSkusAfter = updatedOptionSkusAfter,
        )

        runAutomaticSkuMatcher(brandLinkId, skusToMatch)
    }

    /**
     * Run SKU matching for brand link.
     *
     * @param brandLinkId the brand link id to run SKU matching for.
     * @param skusToMatch set of SKUs to match, when empty, SKU matching will run for all SKUs from the given brand link.
     */
    fun runAutomaticSkuMatcher(brandLinkId: Id<DbBrandLink>, skusToMatch: Set<String> = setOf()) {
        val uniqueMatches = transactor.callPrimaryReadOnly { session ->
            skuProductMatcher.findAllMatchedSkus(
                session = session,
                brandLinkId = brandLinkId,
                skusToMatch = skusToMatch,
            )
        }

        uniqueMatches.chunked(REPLACE_MATCHES_BATCH_SIZE) { chunk ->
            transactor.callPrimary { session ->
                replaceAllFaireBrandOptionMatches(
                    session = session,
                    brandLinkId = brandLinkId,
                    uniqueMatches = chunk,
                )
            }
        }
    }

    @Trace
    private fun replaceAllFaireBrandOptionMatches(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        uniqueMatches: List<MatchedPair>,
    ) {
        val existingMatches = BrandProductOptionMatchQueries.getByFaireOptionTokensAndMatchedStatuses(
            session = session,
            brandLinkId = brandLinkId,
            faireOptionTokens = uniqueMatches.mapToSet { it.faireOptionToken },
            matchStatuses = setOf(MatchStatus.MATCHED, MatchStatus.UNMATCHED, MatchStatus.IGNORED),
        )

        val existingMatchesByFaireOptionToken = existingMatches.associateBy { it.faireProductOptionToken }

        val uniqueMatchesByFaireOptionToken = uniqueMatches.associateBy { it.faireOptionToken }
        val newMatchesToCreate = mutableListOf<Token<PRODUCT_OPTION>>()
        val matchedPosProductIdsToOptionIds = mutableMapOf<Id<DbPosProduct>, MutableSet<Id<DbPosProductOption>>>()

        for (uniqueMatch in uniqueMatches) {
            val existingMatch = existingMatchesByFaireOptionToken[uniqueMatch.faireOptionToken]
            val decision = SkuMatchReconciliationResolver.resolve(
                existingMatchStatus = existingMatch?.match_status,
                existingPosOptionId = existingMatch?.pos_product_option?.id,
                newPosOptionId = uniqueMatch.posOptionId,
            )
            when (decision) {
                Decision.Create -> newMatchesToCreate.add(uniqueMatch.faireOptionToken)
                Decision.SkipIgnored -> continue
                Decision.MatchUnmatched -> {
                    val dbPosProductOption = session.load(uniqueMatch.posOptionId)
                    matchAutomaticallyBySkuMatcher(session, existingMatch!!, dbPosProductOption)
                    // Create new set with key if it doesn't already exist, otherwise add to existing set
                    matchedPosProductIdsToOptionIds.getOrPut(dbPosProductOption.product.id) { mutableSetOf() }
                        .add(uniqueMatch.posOptionId)
                }

                Decision.SkipConflict ->
                    logger.info {
                        "Automatic algorithm found new link for existing match, skipping to avoid breaking existing match. " +
                            "[match=${existingMatch!!.id}]" +
                            "[productOptionToken=${existingMatch.faire_product_option.token}]" +
                            "[existingPosOptionId=${existingMatch.pos_product_option?.id}]" +
                            "[newPosOptionId=${uniqueMatch.posOptionId}]"
                    }

                Decision.NoOp -> {}
            }
        }

        val dbBrandLink = session.load(brandLinkId)
        val dbFaireBrandProductOptions = FaireBrandProductOptionQueries.findAllByTokens(session, newMatchesToCreate)

        val dbProductOptionMatchByFaireOptionToken = BrandProductOptionMatchQueries.findByFaireOptionTokens(
            session = session,
            brandLinkId = brandLinkId,
            faireOptionTokens = newMatchesToCreate,
        ).associateBy { it.faireProductOptionToken }

        for (dbFaireBrandProductOption in dbFaireBrandProductOptions) {
            val dbOptionMatch = dbProductOptionMatchByFaireOptionToken.getOrElse(dbFaireBrandProductOption.token) {
                brandProductOptionMatchFactory.create(
                    session = session,
                    brandLink = dbBrandLink,
                    dbFaireBrandProductOption = dbFaireBrandProductOption,
                )
            }
            val dbPosProductOptionId = uniqueMatchesByFaireOptionToken.getValue(dbFaireBrandProductOption.token).posOptionId
            val dbPosProductOption = session.load(dbPosProductOptionId)
            matchAutomaticallyBySkuMatcher(
                session = session,
                existingMatch = dbOptionMatch,
                dbPosProductOption = dbPosProductOption,
            )
            // Create new set with key if it doesn't already exist, otherwise add to existing set
            matchedPosProductIdsToOptionIds.getOrPut(dbPosProductOption.product.id) { mutableSetOf() }
                .add(dbPosProductOptionId)
        }

        publishSyncJobsAfterProductMatching(
            session = session,
            dbBrandLink = dbBrandLink,
            posProductIdsToOptionIds = matchedPosProductIdsToOptionIds,
        )
    }

    private fun matchAutomaticallyBySkuMatcher(
        session: WriteSession,
        existingMatch: DbBrandProductOptionMatch,
        dbPosProductOption: DbPosProductOption,
    ) {
        existingMatch.pos_product_option = dbPosProductOption
        existingMatch.match_source = BrandMatchSource.AUTOMATIC_BY_SKU
        TrackInventoryUpdatedAtWriter.bumpForNewMatchIfUntracked(session, dbPosProductOption, clock)
        session.save(existingMatch)
    }

    fun matchAllManually(matches: List<BrandMatch>) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(linkScoping.brandLinkId)

            val dbFaireOptionsByToken = FaireBrandProductOptionQueries.findAllByTokens(
                session = session,
                tokens = matches.map { it.faire_option_token!!.toToken() },
            ).associateBy { it.token }
            val dbOptionMatchesByFaireOptionToken = BrandProductOptionMatchQueries.findByFaireOptionTokens(
                session = session,
                brandLinkId = dbBrandLink.id,
                faireOptionTokens = dbFaireOptionsByToken.keys.toList(),
            ).associateBy { it.faireProductOptionToken }

            val dbMatchedPosOptions = matches.mapNotNull { match ->
                val dbFaireOption = dbFaireOptionsByToken.getValue(match.faire_option_token!!.toToken())
                updateMatchManually(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    dbFaireOption = dbFaireOption,
                    dbExistingOptionMatch = dbOptionMatchesByFaireOptionToken[dbFaireOption.token],
                    externalPosOptionId = match.pos_option_external_id,
                    manualMatchStatus = match.match_status!!,
                ).pos_product_option
            }

            for (match in matches.filter { it.match_status == ManualMatchStatus.MATCHED }) {
                verifyNotMatchedToOtherFaireProduct(
                    session = session,
                    dbBrandLink = dbBrandLink,
                    dbFaireOption = dbFaireOptionsByToken.getValue(match.faire_option_token!!.toToken()),
                    externalPosOptionId = match.pos_option_external_id!!,
                )
            }

            val matchedFaireProductOptionTokens = matches
                .asSequence()
                .filter { it.match_status == ManualMatchStatus.MATCHED }
                .map { it.faire_option_token!!.toToken<PRODUCT_OPTION>() }
                .toList()

            publishJobsAfterManualMatching(
                session = session,
                dbBrandLink = dbBrandLink,
                matchedFaireOptionTokens = matchedFaireProductOptionTokens,
                dbMatchedPosOptions = dbMatchedPosOptions,
            )
        }
    }

    internal fun publishJobsAfterManualMatching(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        matchedFaireOptionTokens: List<Token<PRODUCT_OPTION>>,
        dbMatchedPosOptions: List<DbPosProductOption>,
    ) {
        jobPublisher.publish(ConvertMatchedBrandOrdersJob(dbBrandLink.token, matchedFaireOptionTokens))
        publishSyncJobsAfterProductMatching(
            session = session,
            dbBrandLink = dbBrandLink,
            posProductIdsToOptionIds = dbMatchedPosOptions
                .groupBy({ it.product.id }, { it.id })
                .mapValues { (_, posOptionIds) -> posOptionIds.toSet() },
        )
    }

    fun createOrUpdateMatches(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbOptionPairs: List<Pair<DbFaireBrandProductOption, DbPosProductOption>>,
        matchSourceData: MatchSourceData,
    ) {
        val dbOptionMatchesByFaireOptionToken = BrandProductOptionMatchQueries.findByFaireOptionTokens(
            session = session,
            brandLinkId = dbBrandLink.id,
            faireOptionTokens = dbOptionPairs.map { it.first.token },
        ).associateBy { it.faireProductOptionToken }

        for ((dbFaireOption, dbPosOption) in dbOptionPairs) {
            val dbExistingOptionMatch = dbOptionMatchesByFaireOptionToken[dbFaireOption.token]
            val matchedToNewPosOption = upsertMatch(
                session = session,
                dbBrandLink = dbBrandLink,
                dbFaireOption = dbFaireOption,
                dbPosOption = dbPosOption,
                dbExistingOptionMatch = dbExistingOptionMatch,
                matchSourceData = matchSourceData,
            )
            if (matchedToNewPosOption) {
                TrackInventoryUpdatedAtWriter.bumpForNewMatchIfUntracked(session, dbPosOption, clock)
            }
        }
    }

    private fun upsertMatch(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbFaireOption: DbFaireBrandProductOption,
        dbPosOption: DbPosProductOption,
        dbExistingOptionMatch: DbBrandProductOptionMatch?,
        matchSourceData: MatchSourceData,
    ): Boolean {
        if (dbExistingOptionMatch == null) {
            brandProductOptionMatchFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                dbFaireBrandProductOption = dbFaireOption,
                dbPosProductOption = dbPosOption,
                matchSourceData = matchSourceData,
            )
            return true
        }

        val matchedToNewPosOption = dbExistingOptionMatch.pos_product_option?.id != dbPosOption.id
        dbExistingOptionMatch.pos_product_option = dbPosOption
        dbExistingOptionMatch.match_source = matchSourceData.source
        if (matchSourceData is MatchSourceData.CatalogImport) {
            dbExistingOptionMatch.brandCatalogImport = matchSourceData.dbBrandCatalogImport
        }
        return matchedToNewPosOption
    }

    internal fun updateMatchManually(
        session: WriteSession,
        externalPosOptionId: String?,
        dbFaireOption: DbFaireBrandProductOption,
        dbExistingOptionMatch: DbBrandProductOptionMatch?,
        dbBrandLink: DbBrandLink,
        manualMatchStatus: ManualMatchStatus,
    ): DbBrandProductOptionMatch {
        val dbOptionMatch = dbExistingOptionMatch
            ?: brandProductOptionMatchFactory.create(
                session = session,
                brandLink = dbBrandLink,
                dbFaireBrandProductOption = dbFaireOption,
            )

        when (manualMatchStatus) {
            ManualMatchStatus.IGNORED -> {
                dbOptionMatch.pos_product_option = null
                dbOptionMatch.ignoreMatch()
            }

            ManualMatchStatus.UNMATCHED -> {
                dbOptionMatch.pos_product_option = null
                dbOptionMatch.unIgnoreMatch()
            }

            ManualMatchStatus.MATCHED -> {
                if (externalPosOptionId == null) throw BadRequestException("Cannot match with a null pos_option_external_id")
                val dbPosOption = PosProductOptionQueries.singleByExternalId(
                    session,
                    dbBrandLink.pos_link.id,
                    externalPosOptionId,
                )
                dbOptionMatch.pos_product_option = dbPosOption
                dbOptionMatch.unIgnoreMatch()
                TrackInventoryUpdatedAtWriter.bumpForNewMatchIfUntracked(session, dbPosOption, clock)
            }
        }

        dbOptionMatch.match_source = BrandMatchSource.MANUAL
        session.save(dbOptionMatch)
        return dbOptionMatch
    }

    internal fun verifyNotMatchedToOtherFaireProduct(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        dbFaireOption: DbFaireBrandProductOption,
        externalPosOptionId: String,
    ) {
        val dbConflictingFaireOption = BrandProductOptionMatchQueries
            .findAllMatchedByPosOptionExternalId(session, dbBrandLink.id, listOf(externalPosOptionId))
            .map { it.faire_product_option }
            .firstOrNull { it.productToken != dbFaireOption.productToken }
            ?: return
        throw ApiException.badRequest(
            message = "Shopify variant $externalPosOptionId is already linked to option " +
                "\"${dbConflictingFaireOption.name}\" of Faire product " +
                "\"${dbConflictingFaireOption.product.name}\". " +
                "Unlink it from that product before linking it to this one.",
            fieldName = "pos_option_external_id",
            entityToken = dbConflictingFaireOption.productToken,
        )
    }

    fun maybeMarkMatchAsFaireDeleted(
        session: WriteSession,
        faireOptionToken: Token<PRODUCT_OPTION>,
        brandLinkId: Id<DbBrandLink> = linkScoping.brandLinkId,
    ) {
        val existingMatch = BrandProductOptionMatchQueries.singleOrNullByFaireOptionToken(
            session,
            brandLinkId,
            faireOptionToken,
        ) ?: return
        existingMatch.recomputeMatchStatus()
        session.save(existingMatch)
    }

    fun unlinkAllMatches(): Long {
        val existingMatchIds = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findIdsByMatchStatus(
                session,
                linkScoping.brandLinkId,
                MatchStatus.MATCHED,
            )
        }

        var updatedCount = 0L
        for (matchIdChunk in existingMatchIds.chunked(UPDATE_BATCH_SIZE)) {
            transactor.callPrimary { session ->
                for (matchId in matchIdChunk) {
                    val dbMatch = session.load(matchId)
                    dbMatch.pos_product_option = null
                }
            }
            updatedCount += matchIdChunk.size
        }

        logger.info { "Unlinked $updatedCount product option matches." }
        return updatedCount
    }

    internal fun publishSyncJobsAfterProductMatching(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        posProductIdsToOptionIds: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
    ) {
        if (posProductIdsToOptionIds.isEmpty()) return

        publishPushInventoryJob(session, dbBrandLink.token, posProductIdsToOptionIds.values.flatten())
        publishProductsPriceSyncJob(session, dbBrandLink.pos_link.token, posProductIdsToOptionIds)
        brandProductContentSyncPublisher.publishPushAllContentJobs(
            session = session,
            dbBrandLink = dbBrandLink,
            posProductIds = posProductIdsToOptionIds.keys,
        )
    }

    private fun publishPushInventoryJob(
        session: WriteSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posOptionIds: List<Id<DbPosProductOption>>,
    ) {
        val job = PushFaireBrandInventoryForPosOptionsJob(
            identifierToken = brandLinkToken,
            posProductOptionIds = posOptionIds,
            triggeredBy = PRODUCT_MATCH,
        )
        jobPublisher.publish(job)
    }

    private fun publishProductsPriceSyncJob(
        session: WriteSession,
        posLinkToken: Token<RETAILER_POS_LINK>,
        posProductIdsToOptionIds: Map<Id<DbPosProduct>, Set<Id<DbPosProductOption>>>,
    ) {
        for ((posProductId, posProductOptionId) in posProductIdsToOptionIds) {
            jobPublisher.publish(
                PosProductOptionPriceChangedEventJob(
                    identifierToken = posLinkToken,
                    productId = posProductId,
                    optionIds = posProductOptionId,
                ),
            )
        }
    }
}
