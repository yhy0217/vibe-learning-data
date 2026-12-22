package com.faire.carts.issues.auto_resolution

import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.PrepackCartItemIssueResolver
import com.faire.carts.issues.auto_resolution.CartItemIssueResolver.SingleCartItemIssueResolver
import com.faire.carts.metrics.AutoResolutionAppliedMetric
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.DbCartItemIssueActionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.getAllIfPresent
import com.faire.common.mapNotNullToSet
import com.faire.common.mapNotNullValues
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.partition

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class AutoResolutionEngine @Inject internal constructor(
    private val transactor: Transactor,
    private val autoResolutionRecordManager: AutoResolutionRecordManager,
    private val jobPublisher: JobPublisher,
    cartItemIssueResolvers: Map<CartItemIssue.Reason, CartItemIssueResolver>,
) {
    private val singleCartItemIssueResolvers = cartItemIssueResolvers.mapNotNullValues { (_, resolver) ->
        resolver as? SingleCartItemIssueResolver
    }
    private val prepackCartItemIssueResolvers = cartItemIssueResolvers.mapNotNullValues { (_, resolver) ->
        resolver as? PrepackCartItemIssueResolver
    }

    fun autoResolveCartItemIssues(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        lockRefresher: () -> Unit = {},
        skipReasonsForNonPrepackItems: Set<CartItemIssue.Reason>,
        skipReasonsForPrepackItems: Set<CartItemIssue.Reason> = setOf(),
    ) {
        transactor.callPrimary { session ->
            val cartItemProjections = CartItemQueries.getCartItemProjectionsForBrands(
                session = session,
                cartToken = cartToken,
                brandTokens = setOf(brandToken),
                onlyPositiveQuantityItems = true,
            )

            val cartItemsData = cartItemProjections.map { (token, productCollectionToken, brandCartToken) ->
                CartItemDataForAutoResolution(token, productCollectionToken, brandCartToken)
            }

            autoResolveCartItemIssuesWithCartItemsData(
                session = session,
                cartToken = cartToken,
                cartItemsData = cartItemsData,
                path = AutoResolutionAppliedMetric.Path.ASYNC,
                lockRefresher = lockRefresher,
                skipReasonsForNonPrepackItems = skipReasonsForNonPrepackItems,
                skipReasonsForPrepackItems = skipReasonsForPrepackItems,
            )
        }
    }

    fun autoResolveCartItemIssuesWithCartItemsData(
        session: WriteSession,
        cartToken: Token<CART>,
        cartItemsData: Collection<CartItemDataForAutoResolution>,
        path: AutoResolutionAppliedMetric.Path,
        lockRefresher: () -> Unit = {},
        skipReasonsForNonPrepackItems: Set<CartItemIssue.Reason>,
        skipReasonsForPrepackItems: Set<CartItemIssue.Reason> = setOf(),
    ) {
        val brandCartTokens = cartItemsData.mapNotNullToSet { it.brandCartToken }
        val (prepackCartItems, standardCartItems) = cartItemsData.partition { it.productCollectionToken != null }
        val appliedResolutionReasons = mutableListOf<CartItemIssue.Reason>()

        if (standardCartItems.isNotEmpty()) {
            appliedResolutionReasons += autoResolveStandardCartItemIssues(
                session = session,
                cartItemTokens = standardCartItems.map { it.token },
                skipReasonsForNonPrepackItems = skipReasonsForNonPrepackItems,
            )

            // Ensure we still hold the lock to do this work if there is a lock to refresh
            lockRefresher()
        }

        if (prepackCartItems.isNotEmpty()) {
            appliedResolutionReasons += autoResolvePrepackCartItemIssues(
                session = session,
                cartToken = cartToken,
                prepackTokens = prepackCartItems.mapNotNullToSet { it.productCollectionToken },
                skipReasons = skipReasonsForPrepackItems,
            )

            // Ensure we still hold the lock to do this work if there is a lock to refresh
            lockRefresher()
        }

        if (appliedResolutionReasons.isNotEmpty()) {
            session.addPostCommitTask {
                AutoResolutionAppliedMetric.record(path, appliedResolutionReasons)
            }
        }

        autoResolutionRecordManager.refreshBrandCartAutoRemovedResolutionFlags(brandCartTokens)

        // Ensure we still hold the lock to do this work if there is a lock to refresh
        lockRefresher()
    }

    fun markAutoResolutionRecordAsDeleted(
        brandCartToken: Token<BRAND_CART>?,
        cartItemToken: Token<CART_ITEM>,
    ) {
        if (brandCartToken != null) {
            jobPublisher.publish(MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob(brandCartToken))
        }

        jobPublisher.publish(MarkAutoResolutionAsDeletableJob(cartItemToken))
    }

    private fun autoResolveStandardCartItemIssues(
        session: WriteSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
        skipReasonsForNonPrepackItems: Set<CartItemIssue.Reason>,
    ): List<CartItemIssue.Reason> {
        val appliedResolutionReasons = mutableListOf<CartItemIssue.Reason>()
        val dbCartItemIssuesByCartItemTokens = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(
            session = session,
            cartItemTokens = cartItemTokens,
        )
        val allDbCartItemIssues = dbCartItemIssuesByCartItemTokens.values.flatten()
        logger.info("Resolving ${allDbCartItemIssues.size} cart item issues for ${cartItemTokens.size} cart items")

        val dbCartItemIssuesByDbCartItem = allDbCartItemIssues.groupBy { it.cartItem }

        for ((dbCartItem, dbCartItemIssues) in dbCartItemIssuesByDbCartItem) {
            val successfullyResolvedIssues = mutableSetOf<DbCartItemIssue>()
            for (dbCartItemIssue in dbCartItemIssues) {
                if (dbCartItemIssue.reason in skipReasonsForNonPrepackItems) continue

                val resolver = getSingleResolverByReason(dbCartItemIssue.reason)

                val resolutionResult = resolver.tryResolve(session, dbCartItemIssue)
                if (resolutionResult != null) {
                    successfullyResolvedIssues.add(dbCartItemIssue)
                    autoResolutionRecordManager.createResolutionRecord(
                        session = session,
                        brandCartToken = dbCartItem.brandCartToken,
                        dbCartItemIssue = dbCartItemIssue,
                        resolutionType = resolutionResult.resolutionType,
                        metadata = resolutionResult.metadata,
                    )
                }
            }

            val nonSkippedIssueCount = dbCartItemIssues.count { it.reason !in skipReasonsForNonPrepackItems }
            if (successfullyResolvedIssues.size != nonSkippedIssueCount) {
                logger.error("Failed to resolve some issues for cart item ${dbCartItem.token}")
            }

            session.update(dbCartItem)
            deleteCartItemIssuesAndActions(session, successfullyResolvedIssues)
            successfullyResolvedIssues.mapTo(appliedResolutionReasons) { it.reason }
        }

        return appliedResolutionReasons
    }

    private fun autoResolvePrepackCartItemIssues(
        session: WriteSession,
        cartToken: Token<CART>,
        prepackTokens: Collection<Token<PREPACK>>,
        skipReasons: Set<CartItemIssue.Reason>,
    ): List<CartItemIssue.Reason> {
        val appliedResolutionReasons = mutableListOf<CartItemIssue.Reason>()
        val itemsByPrepackTokens = CartItemQueries.getItemsByProductCollectionTokens(
            session = session,
            cartToken = cartToken,
            productCollectionTokens = prepackTokens,
        )

        val allCartItemTokens = itemsByPrepackTokens.values.asSequence()
            .flatMap { dbCartItems -> dbCartItems.map { it.token } }
            .toSet()

        val dbCartItemIssuesByItemToken = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(
            session = session,
            cartItemTokens = allCartItemTokens,
        )

        logger.info(
            "Resolving ${dbCartItemIssuesByItemToken.values.sumOf { it.size }} cart item issues for " +
                "${allCartItemTokens.size} prepack cart items for ${itemsByPrepackTokens.size} prepacks",
        )

        // all prepack cart items have copies of prepack specific issues, so we can just use one of them
        val identifyingItemsByPrepackToken = itemsByPrepackTokens.mapValues { (_, dbCartItems) ->
            dbCartItems.getIdentifyingCartItem()
        }

        for ((prepackToken, identifyingCartItem) in identifyingItemsByPrepackToken) {
            val dbCartItemIssues = dbCartItemIssuesByItemToken[identifyingCartItem.token]
                ?.filter { it.reason !in skipReasons }
                ?.takeIf { it.isNotEmpty() }
                ?: continue

            val successfullyResolvedReasons = mutableSetOf<CartItemIssue.Reason>()
            for (dbCartItemIssue in dbCartItemIssues) {
                val resolver = getPrepackResolverByReason(dbCartItemIssue.reason)
                val dbPrepackCartItems = itemsByPrepackTokens.getValue(prepackToken)
                val resolutionResult = resolver.tryResolvePrepack(
                    session = session,
                    dbCartItemIssue = dbCartItemIssue,
                    prepackToken = prepackToken,
                    dbPrepackCartItems = dbPrepackCartItems,
                )

                if (resolutionResult != null) {
                    successfullyResolvedReasons.add(dbCartItemIssue.reason)
                    autoResolutionRecordManager.createResolutionRecord(
                        session = session,
                        brandCartToken = identifyingCartItem.brandCartToken,
                        dbCartItemIssue = dbCartItemIssue,
                        resolutionType = resolutionResult.resolutionType,
                        metadata = resolutionResult.metadata,
                    )
                }
            }

            if (successfullyResolvedReasons.size != dbCartItemIssues.size) {
                logger.error("Failed to resolve some issues for cart items in prepack $prepackToken")
            }

            for (dbCartItem in itemsByPrepackTokens.getValue(prepackToken)) {
                session.update(dbCartItem)
            }

            val allResolvedPrepackCartItemIssues = dbCartItemIssuesByItemToken.getAllIfPresent(
                keys = itemsByPrepackTokens.getValue(prepackToken).mapToSet { it.token },
            ).values.asSequence().flatten().filter { it.reason in successfullyResolvedReasons }.toList()
            deleteCartItemIssuesAndActions(session, allResolvedPrepackCartItemIssues)
            appliedResolutionReasons += successfullyResolvedReasons
        }

        return appliedResolutionReasons
    }

    private fun getSingleResolverByReason(reason: CartItemIssue.Reason): SingleCartItemIssueResolver {
        return getCartItemIssueResolverByReason(reason, singleCartItemIssueResolvers::get)
    }

    private fun getPrepackResolverByReason(reason: CartItemIssue.Reason): PrepackCartItemIssueResolver {
        return getCartItemIssueResolverByReason(reason, prepackCartItemIssueResolvers::get)
    }

    private fun <T : CartItemIssueResolver> getCartItemIssueResolverByReason(
        reason: CartItemIssue.Reason,
        resolverFetcher: (CartItemIssue.Reason) -> T?,
    ): T {
        return resolverFetcher(reason)
            ?: throw NotImplementedError("No resolver implemented for cart item issue reason: $reason")
    }

    private fun deleteCartItemIssuesAndActions(session: WriteSession, dbCartItemIssues: Collection<DbCartItemIssue>) {
        val dbIssueActions = session.createYawnCriteria(DbCartItemIssueActionTable) { cartItemIssueActions ->
            addIn(cartItemIssueActions.cid.cartItemIssuePk, dbCartItemIssues.map { it.cid })
        }.list()

        for (dbIssueAction in dbIssueActions) {
            session.delete(dbIssueAction)
        }

        for (dbIssue in dbCartItemIssues) {
            session.delete(dbIssue)
        }
    }

    data class CartItemDataForAutoResolution(
        val token: Token<CART_ITEM>,
        val productCollectionToken: Token<PREPACK>?,
        val brandCartToken: Token<BRAND_CART>?,
    )
}

@Suppress("MustHaveTypedSessionWithDbEntity") // We could only ever call this if we already had a list of entities
private fun List<DbCartItem>.getIdentifyingCartItem(): DbCartItem {
    return minBy { it.token }
}
