package com.faire.shop_integration.backfill

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.get
import com.faire.persistence.load
import com.faire.product.ProductCreationSource
import com.faire.proto.products.DeleteProductRequest
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.backfill.CrossMatchRemediationBackfill.RemediationItemConfig
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentChangedJob
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportMetadataResetter
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImporter.ImportResult
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState.LINKED
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)

/**
 * Resolves and runs cross-match remediation items. Shared by [CrossMatchRemediationBackfill] (items
 * passed inline as a JSON array parameter) and [CrossMatchRemediationS3Backfill] (items read one
 * JSON object per line from S3).
 */
@Singleton
internal class CrossMatchRemediator @Inject constructor(
    private val transactor: Transactor,
    private val brandPosProductOptionImporter: BrandPosProductOptionImporter,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val jobPublisher: JobPublisher,
    private val brandLinkScoping: BrandLinkScoping,
) {
    /**
     * Processes each of [items]. A retriable failure is logged and deferred; that exception is
     * rethrown after every item has been attempted so Backfila retries the batch (safe, since every
     * remediation step re-checks current state and skips work already done). Any other exception
     * is rethrown immediately, stopping the backfill, since we can't guarantee the item wasn't left
     * partially remediated.
     */
    fun processItems(
        items: Collection<ResolvedRemediationItem>,
        dryRun: Boolean,
        commitDeletes: Boolean,
    ) {
        LoggingMdc.withLoggingContext(mapOf(LogMetadataKeys.TRANSACTION_CALLER_CLASS_NAME to this.javaClass.name)) {
            var retriableFailure: RetriableCrossMatchRemediationException? = null
            for (item in items) {
                try {
                    processItem(item = item, dryRun = dryRun, commitDeletes = commitDeletes)
                } catch (e: RetriableCrossMatchRemediationException) {
                    logger.warn(
                        throwable = e,
                        message = "Retriable failure processing remediation item; will retry the batch after finishing it",
                        metadata = mapOf("posProductId" to item.posProductId),
                    )
                    retriableFailure = retriableFailure ?: e
                }
            }
            retriableFailure?.let { throw it }
        }
    }

    /**
     * Runs the full remediation pipeline for a single item: preflight checks, cross-match
     * resolution, variant import, and (if requested) survivor verification and stale product
     * deletion. Aborts early and logs a warning at any failed step.
     */
    private fun processItem(
        item: ResolvedRemediationItem,
        dryRun: Boolean,
        commitDeletes: Boolean,
    ) {
        val context = buildLogContext(item, dryRun, commitDeletes)

        val preflight = transactor.callPrimaryReadOnly { session ->
            loadPreflightState(session, item)
        }
        if (preflight == null) {
            logger.warn("Aborting remediation item: failed preflight checks", context)
            return
        }

        val readyForImport = if (!preflight.isCrossMatched) {
            handleNotCrossMatched(item, preflight, dryRun, commitDeletes, context)
        } else {
            handleCrossMatched(item, preflight, dryRun, context)
        }
        if (!readyForImport) return

        if (!importVariants(item, dryRun, context)) return

        if (verifyPublishAndDeleteStaleProducts(item, preflight, dryRun, commitDeletes, context)) {
            logger.info("Completed remediation item", context)
        }
    }

    /** Builds the base metadata map attached to every log line emitted while processing [item]. */
    private fun buildLogContext(
        item: ResolvedRemediationItem,
        dryRun: Boolean,
        commitDeletes: Boolean,
    ): Map<String, Any> = mapOf(
        "posProductId" to item.posProductId,
        "survivorFaireProductToken" to item.survivorFaireProductToken,
        "brandLinkToken" to item.brandLinkToken,
        "posLinkToken" to item.posLinkToken,
        "dryRun" to dryRun,
        "commitDeletes" to commitDeletes,
        "deleteStaleProducts" to item.deleteStaleProducts,
    )

    /**
     * Handles the case where [preflight] shows the POS product is not currently cross-matched.
     * Requires every stale token to already be covered by a prior ignore or Faire-side delete
     * (falling back to deletes-only coverage when [commitDeletes] is true); otherwise the item
     * is skipped or aborted so unrelated stale tokens don't slip through.
     *
     * When [item] has explicit stale tokens, validates them. When stale tokens were omitted,
     * infers them as all currently matched products except the survivor.
     *
     * @return true if the item is ready to proceed to variant import.
     */
    private fun handleNotCrossMatched(
        item: ResolvedRemediationItem,
        preflight: PreflightState,
        dryRun: Boolean,
        commitDeletes: Boolean,
        context: Map<String, Any>,
    ): Boolean {
        if (preflight.matchedFaireProductTokens.isEmpty()) {
            logger.warn(
                "Aborting remediation item: not cross-matched and no Faire product is currently matched to this " +
                    "POS product; there is nothing to remediate",
                context,
            )
            return false
        }
        if (preflight.matchedFaireProductTokens != setOf(item.survivorFaireProductToken)) {
            logger.warn(
                "Aborting remediation item: not cross-matched, but the currently matched Faire product is not the supplied survivor",
                context + mapOf("actualMatchedFaireProductTokens" to preflight.matchedFaireProductTokens),
            )
            return false
        }

        val staleFaireProductTokens = item.staleFaireProductTokens
            ?: (preflight.matchedFaireProductTokens - item.survivorFaireProductToken)

        if (staleFaireProductTokens.isEmpty()) {
            logger.debug(
                {
                    "POS product is not cross-matched; no stale tokens to remediate. " +
                        "Skipping metadata reset to avoid affecting unrelated manual ignores. " +
                        "Proceeding to variant import and verification."
                },
                { context + mapOf("inferredStaleTokens" to (item.staleFaireProductTokens == null)) },
            )
            return true
        }

        val ignoredStaleTokens = transactor.callPrimaryReadOnly { session ->
            CrossMatchRemediationBackfillQueries.findIgnoredStaleProductTokensOnPosProduct(
                session = session,
                brandLinkId = preflight.brandLinkId,
                posProductId = item.posProductId,
                staleProductTokens = staleFaireProductTokens,
            )
        }
        val uncoveredStaleTokens = staleFaireProductTokens - ignoredStaleTokens

        val alreadyDeletedStaleTokens = transactor.callPrimaryReadOnly { session ->
            CrossMatchRemediationBackfillQueries.findDeletedFromFaireStaleProductTokensOnPosProduct(
                session = session,
                brandLinkId = preflight.brandLinkId,
                posProductId = item.posProductId,
                staleProductTokens = uncoveredStaleTokens,
            )
        }
        val trulyUncoveredStaleTokens = uncoveredStaleTokens - alreadyDeletedStaleTokens
        if (trulyUncoveredStaleTokens.isNotEmpty()) {
            if (!commitDeletes) {
                logger.info(
                    "Skipping remediation item: POS product is not cross-matched, no prior ignored matches " +
                        "for all stale tokens, and no deletes requested",
                    context + mapOf(
                        "matchedFaireProductCount" to preflight.matchedFaireProductTokens.size,
                        "uncoveredStaleTokens" to trulyUncoveredStaleTokens,
                    ),
                )
            } else {
                logger.warn(
                    "Aborting remediation item: not cross-matched and some stale tokens have no prior ignored " +
                        "matches; stale tokens may be unrelated to this POS product",
                    context + mapOf("uncoveredStaleTokens" to trulyUncoveredStaleTokens),
                )
            }
            return false
        }

        resetImportMetadataForIgnoredStaleMatches(item, preflight, staleFaireProductTokens, dryRun)
        logger.debug(
            {
                "POS product is not cross-matched; stale tokens already covered by prior ignores or deletions. " +
                    "Proceeding to variant import and verification."
            },
            {
                context + mapOf(
                    "inferredStaleTokens" to (item.staleFaireProductTokens == null),
                    "staleFaireProductTokens" to staleFaireProductTokens,
                    "ignoredStaleTokens" to ignoredStaleTokens,
                    "alreadyDeletedStaleTokens" to alreadyDeletedStaleTokens,
                )
            },
        )
        return true
    }

    /**
     * Handles the case where [preflight] shows the POS product is currently cross-matched.
     * When [item] has explicit stale tokens, verifies the input survivor/stale token set exactly
     * matches the actual matched set (minus tokens already covered by a prior ignore/delete).
     * When stale tokens were omitted, infers them as all currently matched products except the
     * survivor. Then ignores the stale matches (or simulates it for [dryRun]) and resets their
     * import metadata.
     *
     * @return true if the item is ready to proceed to variant import.
     */
    private fun handleCrossMatched(
        item: ResolvedRemediationItem,
        preflight: PreflightState,
        dryRun: Boolean,
        context: Map<String, Any>,
    ): Boolean {
        if (item.survivorFaireProductToken !in preflight.matchedFaireProductTokens) {
            logger.warn(
                "Aborting remediation item: survivor token is not among the currently matched Faire products",
                context + mapOf("actualMatchedFaireProductTokens" to preflight.matchedFaireProductTokens),
            )
            return false
        }

        val staleFaireProductTokens = item.staleFaireProductTokens
            ?: (preflight.matchedFaireProductTokens - item.survivorFaireProductToken)

        // A stale token is only truly "covered" by a prior ignore/delete once none of its
        // options are still actively MATCHED on this POS product; a stale product can have
        // multiple options, and one being ignored doesn't mean the token is fully resolved.
        val (staleMatchIds, stillActivelyMatchedStaleTokens) = transactor.callPrimaryReadOnly { session ->
            val staleMatches = CrossMatchRemediationBackfillQueries.findMatchedMatchesForStaleProductsOnPosProduct(
                session = session,
                brandLinkId = preflight.brandLinkId,
                posProductId = item.posProductId,
                staleProductTokens = staleFaireProductTokens,
            )
            staleMatches.map { it.id } to staleMatches.mapToSet { it.faire_product_option.productToken }
        }

        val coveredStaleTokens = transactor.callPrimaryReadOnly { session ->
            CrossMatchRemediationBackfillQueries.findIgnoredStaleProductTokensOnPosProduct(
                session = session,
                brandLinkId = preflight.brandLinkId,
                posProductId = item.posProductId,
                staleProductTokens = staleFaireProductTokens,
            ) + CrossMatchRemediationBackfillQueries.findDeletedFromFaireStaleProductTokensOnPosProduct(
                session = session,
                brandLinkId = preflight.brandLinkId,
                posProductId = item.posProductId,
                staleProductTokens = staleFaireProductTokens,
            )
        } - stillActivelyMatchedStaleTokens

        val actualMatchedProducts = preflight.matchedFaireProductTokens
        val inputMatchedProducts = (setOf(item.survivorFaireProductToken) + staleFaireProductTokens) - coveredStaleTokens
        if (actualMatchedProducts != inputMatchedProducts) {
            logger.warn(
                "Aborting remediation item: input matched set does not match actual cross-match set",
                context + mapOf(
                    "actualMatchedFaireProductTokens" to actualMatchedProducts,
                    "inputMatchedFaireProductTokens" to inputMatchedProducts,
                    "coveredStaleTokens" to coveredStaleTokens,
                    "inferredStaleTokens" to (item.staleFaireProductTokens == null),
                ),
            )
            return false
        }

        if (dryRun) {
            logger.debug(
                { "[dry-run] Would ignore stale matches and reset import metadata for affected POS options" },
                {
                    context + mapOf(
                        "inferredStaleTokens" to (item.staleFaireProductTokens == null),
                        "staleFaireProductTokens" to staleFaireProductTokens,
                        "matchIdsToIgnore" to staleMatchIds,
                        "matchCount" to staleMatchIds.size,
                    )
                },
            )
            val postIgnoreGuardCount = dryRunGuardCountAfterIgnoringStaleMatches(
                matchedFaireProductCount = preflight.matchedFaireProductTokens.size,
                staleFaireProductTokens = staleFaireProductTokens,
                coveredStaleTokens = coveredStaleTokens,
            )
            if (postIgnoreGuardCount != 1) {
                logger.warn(
                    "Aborting remediation item: guard count is not exactly one after ignoring stale matches",
                    context + mapOf("guardCount" to postIgnoreGuardCount),
                )
                return false
            }
        } else {
            val ignoredMatchCount = try {
                transactor.callPrimary { session ->
                    val count = ignoreStaleMatches(
                        session = session,
                        brandLinkId = preflight.brandLinkId,
                        posProductId = item.posProductId,
                        staleProductTokens = staleFaireProductTokens,
                    )
                    val guardCount = BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                        session = session,
                        posLinkToken = item.posLinkToken,
                        posProductId = item.posProductId,
                    ).size
                    if (guardCount != 1) throw GuardCountMismatchException(guardCount)
                    count
                }
            } catch (e: GuardCountMismatchException) {
                logger.warn(
                    "Aborting remediation item: guard count is not exactly one after ignoring stale matches",
                    context + mapOf("guardCount" to e.guardCount),
                )
                return false
            }
            logger.debug(
                { "Ignored stale cross-match rows" },
                {
                    context + mapOf(
                        "inferredStaleTokens" to (item.staleFaireProductTokens == null),
                        "staleFaireProductTokens" to staleFaireProductTokens,
                        "ignoredMatchCount" to ignoredMatchCount,
                    )
                },
            )
        }

        // Also resets metadata for stale tokens already covered by a prior ignore/delete
        // (not just the ones ignored above), so previously-remediated options aren't skipped
        // by importVariants.
        resetImportMetadataForIgnoredStaleMatches(item, preflight, staleFaireProductTokens, dryRun)

        return true
    }

    /**
     * Imports the POS product's options onto the survivor Faire product via
     * [BrandPosProductOptionImporter]. Retriable failures are rethrown so Backfila retries the
     * batch; non-retriable failures abort the item.
     *
     * @return true if the import succeeded (or would have, for [dryRun]).
     */
    private fun importVariants(
        item: ResolvedRemediationItem,
        dryRun: Boolean,
        context: Map<String, Any>,
    ): Boolean {
        val importResultPreview = if (dryRun) {
            "would call BrandPosProductOptionImporter.importPosProductOptions"
        } else {
            when (
                val importResult = brandLinkScoping.inTokenScopedContext(
                    contextToken = item.brandLinkToken,
                    useReplica = false,
                ) {
                    brandPosProductOptionImporter.importPosProductOptions(
                        brandLinkToken = item.brandLinkToken,
                        posProductId = item.posProductId,
                    )
                }
            ) {
                is ImportResult.Imported -> "Imported"
                is ImportResult.NotImported -> "NotImported(${importResult.reason})"
                is ImportResult.LockUnavailable -> throw RetriableCrossMatchRemediationException(
                    "Variant import lock unavailable for posProductId=${item.posProductId}: ${importResult.reason}",
                )
                is ImportResult.Failed -> {
                    if (importResult.retriable) {
                        throw RetriableCrossMatchRemediationException(
                            "Retriable variant import failure for posProductId=${item.posProductId}: ${importResult.reason}",
                        )
                    }
                    logger.warn(
                        "Aborting remediation item: non-retriable variant import failure",
                        context + mapOf("importFailureReason" to importResult.reason),
                    )
                    return false
                }
            }
        }
        logger.debug(
            { if (dryRun) "[dry-run] Would run variant import" else "Variant import completed" },
            { context + mapOf("importResult" to importResultPreview) },
        )

        return true
    }

    /**
     * Verifies the survivor now covers every live POS option on this POS product, publishes a
     * best-effort content-sync job for the survivor, and, if [commitDeletes] is true AND
     * [ResolvedRemediationItem.deleteStaleProducts] is true for [item], soft-deletes the stale
     * Faire products. [ResolvedRemediationItem.deleteStaleProducts] lets an ignore-stray item opt
     * out of deletion in a batch that also contains delete-dup items, since [commitDeletes] alone
     * applies to every item in the run. Aborts before publishing or deleting anything if
     * verification fails.
     *
     * Verification is skipped in [dryRun]: the stale-match ignore and variant import above are only
     * simulated (no DB writes), so a live-DB verification query would spuriously fail here even for
     * items a real run would successfully remediate. Dry run instead previews the subsequent steps
     * unconditionally, same as [importVariants] already does for the import step.
     *
     * @return true if verification passed or was skipped for [dryRun] (i.e. not aborted).
     */
    private fun verifyPublishAndDeleteStaleProducts(
        item: ResolvedRemediationItem,
        preflight: PreflightState,
        dryRun: Boolean,
        commitDeletes: Boolean,
        context: Map<String, Any>,
    ): Boolean {
        if (dryRun) {
            logger.debug {
                "[dry-run] Skipping post-import verification against live DB state (ignore/import above " +
                    "are simulated, not applied); would publish content sync job for survivor"
            }
        } else {
            val verification = transactor.callPrimaryReadOnly { session ->
                verifySurvivorCoverage(
                    session = session,
                    brandLinkId = preflight.brandLinkId,
                    posLinkId = preflight.posLinkId,
                    posProductId = item.posProductId,
                    posLinkToken = item.posLinkToken,
                    survivorProductToken = item.survivorFaireProductToken,
                )
            }
            if (!verification.passed) {
                logger.warn(
                    "Aborting remediation item: verification failed",
                    context + mapOf(
                        "livePosOptionIds" to verification.livePosOptionIds,
                        "matchedSurvivorPosOptionIds" to verification.matchedSurvivorPosOptionIds,
                        "guardCount" to verification.guardCount,
                    ),
                )
                return false
            }
            logger.debug { "Verification passed for remediation item" }
            publishContentSyncBestEffort(item, context)
        }

        if (!commitDeletes) {
            logger.debug { "Skipping stale product deletes: commitDeletes is false" }
            return true
        }

        if (!item.deleteStaleProducts) {
            logger.debug { "Skipping stale product deletes: item is ignore-only (deleteStaleProducts=false)" }
            return true
        }

        val staleFaireProductTokens = item.staleFaireProductTokens
            ?: (preflight.matchedFaireProductTokens - item.survivorFaireProductToken)

        if (dryRun) {
            logger.debug(
                { "[dry-run] Would soft-delete stale Faire products" },
                {
                    context + mapOf(
                        "inferredStaleTokens" to (item.staleFaireProductTokens == null),
                        "productsToDelete" to staleFaireProductTokens,
                    )
                },
            )
            return true
        }

        deleteStaleProducts(item, staleFaireProductTokens, context)
        return true
    }

    /**
     * Soft-deletes each of the given [staleFaireProductTokens], skipping any that still have an active
     * matched option on a different POS product so a product matched elsewhere is never deleted.
     */
    private fun deleteStaleProducts(
        item: ResolvedRemediationItem,
        staleFaireProductTokens: Set<Token<PRODUCT>>,
        context: Map<String, Any>,
    ) {
        val skippedTokens = transactor.callPrimaryReadOnly { session ->
            CrossMatchRemediationBackfillQueries.findFaireProductTokensWithActiveMatchedOptionsOutsidePosProduct(
                session = session,
                faireProductTokens = staleFaireProductTokens,
                excludingPosProductId = item.posProductId,
            )
        }
        val deletedTokens = mutableSetOf<Token<PRODUCT>>()
        for (staleProductToken in staleFaireProductTokens - skippedTokens) {
            catalogsServiceClient.deleteProduct(
                DeleteProductRequest(
                    productToken = staleProductToken.id,
                    changeSource = ProductCreationSource.SHOPIFY_INTEGRATION_BACKFILL_SOURCE.toProto(),
                ),
            )
            deletedTokens += staleProductToken
        }
        logger.debug(
            { "Soft-deleted stale Faire products" },
            { context + mapOf("deletedFaireProductTokens" to deletedTokens, "skippedFaireProductTokens" to skippedTokens) },
        )
    }

    /**
     * Loads and validates the current state needed before remediating [item]: the brand link must
     * be LINKED and own the POS product. Returns the currently matched Faire product tokens and
     * whether the POS product is cross-matched (matched to more than one Faire product).
     *
     * @return the preflight state, or null if a precondition failed and the item should be aborted.
     */
    private fun loadPreflightState(
        session: ReadSession,
        item: ResolvedRemediationItem,
    ): PreflightState? {
        val dbBrandLink = BrandLinkQueries.findByToken(session, item.brandLinkToken)
        if (dbBrandLink.linkState != LINKED) {
            logger.warn(
                "Aborting remediation item: brand link is not LINKED",
                mapOf(
                    "brandLinkToken" to item.brandLinkToken,
                    "linkState" to dbBrandLink.linkState,
                ),
            )
            return null
        }

        val dbPosProduct = session.load(item.posProductId)
        if (dbPosProduct.pos_link_id != dbBrandLink.pos_link.id) {
            logger.warn(
                "Aborting remediation item: POS product does not belong to brand link pos link",
                mapOf(
                    "posProductId" to item.posProductId,
                    "brandLinkToken" to item.brandLinkToken,
                    "posLinkId" to dbBrandLink.pos_link.id,
                    "posProductPosLinkId" to dbPosProduct.pos_link_id,
                ),
            )
            return null
        }

        val matchedFaireProductTokens = BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
            session = session,
            posLinkToken = item.posLinkToken,
            posProductId = item.posProductId,
        )

        return PreflightState(
            brandLinkId = dbBrandLink.id,
            posLinkId = dbBrandLink.pos_link.id,
            matchedFaireProductTokens = matchedFaireProductTokens,
            isCrossMatched = matchedFaireProductTokens.size > 1,
        )
    }

    /**
     * Ignores every currently MATCHED row between [staleProductTokens] and [posProductId], and
     * resets import metadata for each affected POS option so it can be re-imported onto the survivor.
     *
     * @return the number of matches ignored.
     */
    private fun ignoreStaleMatches(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        staleProductTokens: Set<Token<PRODUCT>>,
    ): Int {
        val staleMatches = CrossMatchRemediationBackfillQueries.findMatchedMatchesForStaleProductsOnPosProduct(
            session = session,
            brandLinkId = brandLinkId,
            posProductId = posProductId,
            staleProductTokens = staleProductTokens,
        )
        var ignoredMatchCount = 0
        for (match in staleMatches) {
            if (match.match_status != MatchStatus.MATCHED) {
                continue
            }
            val posProductOption = match.pos_product_option ?: continue
            match.ignoreMatch()
            session.update(match)
            BrandPosProductOptionImportMetadataResetter.resetToUnlinked(
                session = session,
                brandLinkId = brandLinkId,
                posProductOptionId = posProductOption.id,
                createIfMissing = true,
            )
            ignoredMatchCount++
        }
        return ignoredMatchCount
    }

    /**
     * Resets import metadata for every stale match already IGNORED or deleted from Faire on this
     * POS product, including ones covered before this run (not just ones ignored by this run), so
     * [importVariants] doesn't skip previously-remediated POS options. No-op for [dryRun].
     */
    private fun resetImportMetadataForIgnoredStaleMatches(
        item: ResolvedRemediationItem,
        preflight: PreflightState,
        staleFaireProductTokens: Set<Token<PRODUCT>>,
        dryRun: Boolean,
    ) {
        if (dryRun) return
        transactor.callPrimary { session ->
            val ignoredMatches = CrossMatchRemediationBackfillQueries.findIgnoredOrDeletedMatchesForStaleProductsOnPosProduct(
                session = session,
                brandLinkId = preflight.brandLinkId,
                posProductId = item.posProductId,
                staleProductTokens = staleFaireProductTokens,
            )
            for (match in ignoredMatches) {
                val posProductOption = match.pos_product_option ?: continue
                BrandPosProductOptionImportMetadataResetter.resetToUnlinked(
                    session = session,
                    brandLinkId = preflight.brandLinkId,
                    posProductOptionId = posProductOption.id,
                    createIfMissing = true,
                )
            }
        }
    }

    /**
     * Checks that the survivor's matched POS options exactly cover every live POS option on this
     * POS product, and that the survivor is the only Faire product matched to it. This is the
     * safety check that gates content-sync publishing and stale product deletion.
     */
    private fun verifySurvivorCoverage(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posLinkId: Id<DbPosLink>,
        posProductId: Id<DbPosProduct>,
        posLinkToken: Token<RETAILER_POS_LINK>,
        survivorProductToken: Token<PRODUCT>,
    ): VerificationResult {
        val livePosOptionIds = PosProductOptionQueries.findIdsByProductIds(
            session = session,
            posLinkId = posLinkId,
            productIds = setOf(posProductId),
        )[posProductId].orEmpty().toSet()
        val matchedSurvivorPosOptionIds = CrossMatchRemediationBackfillQueries
            .getMatchedPosOptionIdsForSurvivorOnPosProduct(
                session = session,
                brandLinkId = brandLinkId,
                posProductId = posProductId,
                survivorProductToken = survivorProductToken,
            )
        val guardCount = BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
            session = session,
            posLinkToken = posLinkToken,
            posProductId = posProductId,
        ).size

        return VerificationResult(
            passed = livePosOptionIds == matchedSurvivorPosOptionIds && guardCount == 1,
            livePosOptionIds = livePosOptionIds,
            matchedSurvivorPosOptionIds = matchedSurvivorPosOptionIds,
            guardCount = guardCount,
        )
    }

    /**
     * Publishes a [FaireProductContentChangedJob] to push all content for the survivor. Failures
     * are logged and swallowed since this is best-effort and shouldn't block deletion of stale products.
     */
    private fun publishContentSyncBestEffort(
        item: ResolvedRemediationItem,
        context: Map<String, Any>,
    ) {
        try {
            jobPublisher.publish(
                FaireProductContentChangedJob(
                    brandLinkToken = item.brandLinkToken,
                    posProductId = item.posProductId,
                    changeSet = null,
                    pushAllContent = true,
                ),
            )
            logger.debug { "Published content sync job for survivor" }
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to publish content sync job for survivor (best-effort)",
                metadata = context,
            )
        }
    }

    /**
     * Validates and resolves a single [RemediationItemConfig] into a [ResolvedRemediationItem],
     * using the run-level [posLinkToken] to look up the brand link, and looking up the POS product
     * by ID and/or external ID (cross-checking those too if both are supplied).
     */
    fun resolveItemConfig(
        session: ReadSession,
        runLevelPosLinkToken: String?,
        config: RemediationItemConfig,
    ): ResolvedRemediationItem {
        val survivorFaireProductToken = config.survivorToken.toValidatedToken<PRODUCT>()
        val staleFaireProductTokens = config.staleTokens?.mapToSet { it.toValidatedToken<PRODUCT>() }

        if (staleFaireProductTokens != null) {
            require(staleFaireProductTokens.isNotEmpty()) {
                "staleTokens must not be empty when provided for survivor $survivorFaireProductToken"
            }
            require(survivorFaireProductToken !in staleFaireProductTokens) {
                "survivorToken must not appear in staleTokens"
            }
        }

        val resolvedPosLinkToken = runLevelPosLinkToken?.toValidatedToken<RETAILER_POS_LINK>()
            ?: config.posLinkToken?.toValidatedToken<RETAILER_POS_LINK>()
            ?: config.brandLinkToken?.let { brandLinkToken ->
                BrandLinkQueries.findByToken(session, brandLinkToken.toValidatedToken()).pos_link.token
            }
            ?: error(
                "Each remediation item must include posLinkToken or brandLinkToken when run-level posLinkToken is not set",
            )
        val brandLinkToken = config.brandLinkToken?.toValidatedToken<RETAILER_POS_BRAND_LINK>()
            ?: BrandLinkQueries.findActiveByPosLinkToken(session, resolvedPosLinkToken)?.token
            ?: error("No active brand link found for posLinkToken $resolvedPosLinkToken")

        if (runLevelPosLinkToken != null && config.posLinkToken != null) {
            require(config.posLinkToken.toValidatedToken<RETAILER_POS_LINK>() == resolvedPosLinkToken) {
                "item posLinkToken ${config.posLinkToken} does not match run-level posLinkToken $runLevelPosLinkToken"
            }
        }

        if (runLevelPosLinkToken != null && config.brandLinkToken != null) {
            val actualPosLinkToken = BrandLinkQueries.findByToken(session, brandLinkToken).pos_link.token
            require(actualPosLinkToken == resolvedPosLinkToken) {
                "item brandLinkToken ${config.brandLinkToken} does not belong to run-level posLinkToken $runLevelPosLinkToken"
            }
        }

        if (config.posLinkToken != null && config.brandLinkToken != null) {
            val actualPosLinkToken = BrandLinkQueries.findByToken(session, brandLinkToken).pos_link.token
            require(actualPosLinkToken == resolvedPosLinkToken) {
                "posLinkToken $resolvedPosLinkToken does not belong to brandLinkToken $brandLinkToken " +
                    "(actual: $actualPosLinkToken)"
            }
        }

        val posProductId = when {
            config.posProdId != null && config.posProductExternalId != null -> {
                val byId = requirePosProductExists(session, config.posProdId)
                val posLinkId = PosLinkQueries.findByToken(session, resolvedPosLinkToken).id
                val byExternalId = PosProductQueries.singleByExternalId(
                    session = session,
                    posLinkId = posLinkId,
                    externalId = config.posProductExternalId,
                ).id
                require(byId == byExternalId) {
                    "posProdId ${config.posProdId} and posProductExternalId ${config.posProductExternalId} " +
                        "resolve to different POS products ($byId vs $byExternalId)"
                }
                byId
            }
            config.posProdId != null -> requirePosProductExists(session, config.posProdId)
            config.posProductExternalId != null -> {
                val posLinkId = PosLinkQueries.findByToken(session, resolvedPosLinkToken).id
                PosProductQueries.singleByExternalId(
                    session = session,
                    posLinkId = posLinkId,
                    externalId = config.posProductExternalId,
                ).id
            }
            else -> error("Each remediation item must include posProdId or posProductExternalId")
        }

        return ResolvedRemediationItem(
            brandLinkToken = brandLinkToken,
            posLinkToken = resolvedPosLinkToken,
            posProductId = posProductId,
            survivorFaireProductToken = survivorFaireProductToken,
            staleFaireProductTokens = staleFaireProductTokens,
            deleteStaleProducts = config.deleteStaleProducts,
        )
    }

    private fun requirePosProductExists(session: ReadSession, posProductId: Long): Id<DbPosProduct> {
        return session.get<DbPosProduct>(Id.of(posProductId))?.id
            ?: error("No POS product found for posProductId $posProductId")
    }

    private data class PreflightState(
        val brandLinkId: Id<DbBrandLink>,
        val posLinkId: Id<DbPosLink>,
        val matchedFaireProductTokens: Set<Token<PRODUCT>>,
        val isCrossMatched: Boolean,
    )

    private data class VerificationResult(
        val passed: Boolean,
        val livePosOptionIds: Set<Id<DbPosProductOption>>,
        val matchedSurvivorPosOptionIds: Set<Id<DbPosProductOption>>,
        val guardCount: Int,
    )
}

internal data class ResolvedRemediationItem(
    val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val posProductId: Id<DbPosProduct>,
    val survivorFaireProductToken: Token<PRODUCT>,
    val staleFaireProductTokens: Set<Token<PRODUCT>>?,
    val deleteStaleProducts: Boolean,
)

internal class RetriableCrossMatchRemediationException(message: String) : RuntimeException(message)

private class GuardCountMismatchException(val guardCount: Int) : RuntimeException()

/**
 * Simulates the post-ignore guard count for a dry run: the currently matched Faire product count
 * minus the stale tokens that a real run would ignore (i.e. excluding ones already covered by a
 * prior ignore/delete, since those wouldn't need ignoring again).
 */
@VisibleForTesting
internal fun dryRunGuardCountAfterIgnoringStaleMatches(
    matchedFaireProductCount: Int,
    staleFaireProductTokens: Set<Token<PRODUCT>>,
    coveredStaleTokens: Set<Token<PRODUCT>>,
): Int = matchedFaireProductCount - (staleFaireProductTokens - coveredStaleTokens).size
