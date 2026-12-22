package com.faire.carts.issues

import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.CartItemIssuesCalculator
import com.faire.carts.CartSetting.LOG_CART_ITEM_ISSUE_CREATION_DELETION
import com.faire.carts.IssueState
import com.faire.carts.answeredContentHashes
import com.faire.carts.issues.auto_resolution.CreateAutoResolutionTicketsJob
import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.carts.metrics.CartItemIssueReasonChange
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.CartItemIssueId
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.DbCartItemIssueTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.carts.persistence.ProductQueries
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.validators.CartItemForValidation
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.settings.Settings
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartsCartItemIssuesService @Inject constructor(
    private val transactor: Transactor,
    private val cartItemIssuesCalculator: CartItemIssuesCalculator,
    private val dbCartItemIssueFactory: DbCartItemIssue.Factory,
    private val wireAdapter: WireAdapter,
    private val clock: Clock,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
    private val dbTiming: CartItemIssueDbTiming,
    @Named("auto-resolution-ticket-creation-batch-size") private val autoResolutionTicketCreationBatchSize: Int,
) : CartItemIssuesService {
    private data class CartItemToRefresh(
        val cartItemToken: Token<CART_ITEM>,
        val staleParentEntityToken: Token<*>,
        val staleParentEntityVersion: Long,
    )

    // all cart items must be from the same cart
    override fun forceRefreshIssuesForCartItems(
        session: WriteSession,
        cartItems: Collection<CartItemForCartItemIssuesService>,
        counts: CartItemIssueRecalculationCounts?,
    ): MaybeRefreshIssuesResult {
        val cartToken = cartItems.firstOrNull()?.cartToken ?: return MaybeRefreshIssuesResult.IssuesCreated(0)
        require(cartItems.all { it.cartToken == cartToken })

        val cartItemsToRefresh = cartItems.map { cartItem ->
            CartItemToRefresh(
                cartItemToken = cartItem.token,
                staleParentEntityToken = cartItem.token,
                staleParentEntityVersion = cartItem.cartItemVersion,
            )
        }
        if (cartItemsToRefresh.isEmpty()) {
            return MaybeRefreshIssuesResult.IssuesCreated(0)
        }
        val createdIssues = refreshIssuesForCartItems(session, cartToken, cartItemsToRefresh, counts)
        return MaybeRefreshIssuesResult.IssuesCreated(createdIssues.size)
    }

    override fun forceRefreshIssuesForOrder(
        cartItems: Collection<CartItemForValidation>,
    ): Set<CartItemIssue> {
        if (cartItems.isEmpty()) {
            return setOf()
        }
        val cartToken = cartItems.first().cartToken
        require(cartItems.all { it.cartToken == cartToken })

        val cartItemsToRefresh = cartItems.map { cartItem ->
            CartItemToRefresh(
                cartItemToken = cartItem.token,
                staleParentEntityToken = cartItem.token,
                staleParentEntityVersion = cartItem.version,
            )
        }

        return refreshIssuesForOrder(cartItemsToRefresh, cartItems)
    }

    override fun persistCalculatedIssuesForItems(
        session: WriteSession,
        cartItemsToIssues: Map<CartItemForValidation, Set<CartItemIssue>>,
    ) {
        val cartItemsToRefresh = cartItemsToIssues.keys.map { cartItem ->
            CartItemToRefresh(
                cartItemToken = cartItem.token,
                staleParentEntityToken = cartItem.token,
                staleParentEntityVersion = cartItem.version,
            )
        }

        deletePendingIssuesForCartItems(session, cartItemsToRefresh.map { it.cartItemToken })

        saveCartItemIssues(
            session = session,
            issuesToCreate = cartItemsToIssues.mapKeys { (cartItem, _) -> cartItem.token },
            cartItemsForValidationByItemToken = cartItemsToIssues.keys.associateBy { it.token },
        )

        publishAutoResolutionTicketCreationJobs(
            cartItemsForValidationByToken = cartItemsToIssues
                .filterValues { it.isNotEmpty() }
                .keys
                .associateBy { it.token },
        )
    }

    private fun refreshIssuesForCartItems(
        session: WriteSession,
        cartToken: Token<CART>,
        cartItemsToRefresh: List<CartItemToRefresh>,
        counts: CartItemIssueRecalculationCounts?,
    ): Set<CartItemIssue> {
        val itemsForValidationWithSuperset = dbTiming.measureSubStage(
            CartItemIssueDbCostStage.RECALCULATION_LOAD_QUERY,
            CartItemIssueDbCostStage.RECALCULATION_LOAD_WALL,
        ) {
            getCartItemsForValidation(session, cartToken, cartItemsToRefresh)
        }
        val cartItemIssues = calculateCartItemIssues(
            session = session,
            cartItemsForValidationByToken = itemsForValidationWithSuperset.cartItemsForValidationByToken,
            cartItemsSuperset = itemsForValidationWithSuperset.cartItemsSuperset,
            runOrderValidators = true,
            counts = counts,
        )

        val createdIssues = dbTiming.measureSubStage(
            CartItemIssueDbCostStage.RECALCULATION_PERSISTENCE_QUERY,
            CartItemIssueDbCostStage.RECALCULATION_PERSISTENCE_WALL,
        ) {
            val issuesToCreate = deleteNonPersistingIssuesForCartItems(session, cartItemsToRefresh, cartItemIssues, counts)
            saveCartItemIssues(session, issuesToCreate, itemsForValidationWithSuperset.cartItemsForValidationByToken)
        }
        if (counts != null) {
            for (issue in createdIssues) {
                val reason = issue.reason ?: continue
                counts.add(CartItemIssueReasonChange.CREATED, reason)
            }
        }
        return createdIssues
    }

    private fun refreshIssuesForOrder(
        cartItemsToRefresh: Collection<CartItemToRefresh>,
        // Must contain entire brandCart sets, no missing items in the same brandCart
        cartItemsForValidation: Collection<CartItemForValidation>,
    ): Set<CartItemIssue> {
        return transactor.callPrimary { session ->
            deletePendingIssuesForCartItems(session, cartItemsToRefresh.map { it.cartItemToken })

            val issuesToCreate = calculateCartItemIssues(
                session = session,
                cartItemsForValidationByToken = cartItemsForValidation.associateBy { it.token },
                cartItemsSuperset = cartItemsForValidation.toSet(),
                runOrderValidators = true,
            )
            saveCartItemIssues(
                session = session,
                issuesToCreate = issuesToCreate,
                cartItemsForValidationByItemToken = cartItemsForValidation.associateBy { it.token },
            )
        }
    }

    override fun deletePendingIssuesForCartItems(session: WriteSession, cartItemTokens: Collection<Token<CART_ITEM>>) {
        val cartItemTokensWithReasons = cartItemTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { cartItemTokensChunk ->
                session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                    val ci = join(issue.cartItem)
                    addIn(ci.token, cartItemTokensChunk)
                    // only ACTION_PENDING to allow us to track issues the user corrected already
                    addEq(issue.state, IssueState.ACTION_PENDING)
                }.list()
            }
            .toSet()

        if (cartItemTokensWithReasons.isEmpty()) return

        hardDeleteIssuesAndActions(session, cartItemTokensWithReasons)
    }

    /**
     * Deletes all the cart item issues that are not already existing for the retailer.
     *
     * @param newCartItemIssuesByCartItemToken: the set freshly computed cart item issues by cart item token
     * @return the subset of [newCartItemIssuesByCartItemToken] which do not already exist and need to be persisted
     */
    private fun deleteNonPersistingIssuesForCartItems(
        session: WriteSession,
        cartItemsToRefresh: Collection<CartItemToRefresh>,
        newCartItemIssuesByCartItemToken: Map<Token<CART_ITEM>, Set<CartItemIssue>>,
        counts: CartItemIssueRecalculationCounts?,
    ): Map<Token<CART_ITEM>, Set<CartItemIssue>> {
        val dbExistingCartItemsIssues = cartItemsToRefresh.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { cartItemsToRefreshChunk ->
                session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                    // eager load actions
                    join(issue.actions, JoinType.LEFT_OUTER_JOIN)
                    addIn(issue.cartItem, cartItemsToRefreshChunk.map { it.cartItemToken })
                    // only ACTION_PENDING to allow us to track issues the user corrected already
                    addEq(issue.state, IssueState.ACTION_PENDING)
                }.list()
            }
            .toSet()

        if (dbExistingCartItemsIssues.isEmpty()) return newCartItemIssuesByCartItemToken

        val dbExistingIssuesByItemToken = dbExistingCartItemsIssues.groupBy { it.cid.cartItemToken }
        val dbCartItemIssuesToDelete = mutableSetOf<DbCartItemIssue>()
        val cartItemIssuesToCreateByItemToken = mutableMapOf<Token<CART_ITEM>, Set<CartItemIssue>>()

        for (cartItemToken in (dbExistingIssuesByItemToken.keys + newCartItemIssuesByCartItemToken.keys)) {
            val dbExistingIssues = dbExistingIssuesByItemToken[cartItemToken] ?: setOf()
            val refreshedCartItemIssues = (newCartItemIssuesByCartItemToken[cartItemToken] ?: setOf())
                .mapToSet { it.copy(cartItemToken = cartItemToken.id) }

            // Shouldn't happen, including for completeness
            if (dbExistingIssues.isEmpty() && refreshedCartItemIssues.isEmpty()) continue

            // If nothing exists, we need to create all the refreshed item issues
            if (dbExistingIssues.isEmpty() && refreshedCartItemIssues.isNotEmpty()) {
                cartItemIssuesToCreateByItemToken[cartItemToken] = refreshedCartItemIssues
                continue
            }

            // If nothing needs to be created, then we need to delete all the exisiting issues
            if (dbExistingIssues.isNotEmpty() && refreshedCartItemIssues.isEmpty()) {
                dbCartItemIssuesToDelete.addAll(dbExistingIssues)
                continue
            }

            val cartItemIssuesToCreate = mutableSetOf<CartItemIssue>()
            val dbExistingIssueByReason = dbExistingIssues.associateBy { it.reason }
            val refreshedIssueByReason = refreshedCartItemIssues.associateBy { it.reason }

            for (reason in (dbExistingIssueByReason.keys + refreshedIssueByReason.keys)) {
                val dbExistingIssue = dbExistingIssueByReason[reason]
                val refreshedIssue = refreshedIssueByReason[reason]

                when {
                    // Shouldn't happen, including for completeness
                    dbExistingIssue == null && refreshedIssue == null -> continue

                    // If this issue reason never existed, we need to create it
                    dbExistingIssue == null && refreshedIssue != null -> {
                        cartItemIssuesToCreate.add(refreshedIssue)
                        continue
                    }

                    // If this issue no longer exists, we need to delete it
                    dbExistingIssue != null && refreshedIssue == null -> {
                        dbCartItemIssuesToDelete.add(dbExistingIssue)
                        continue
                    }

                    // if the issue is identical, then we don't need to do anything!
                    dbExistingIssue != null && refreshedIssue != null && dbExistingIssue.isIdentical(refreshedIssue) -> {
                        counts?.add(CartItemIssueReasonChange.UNCHANGED, dbExistingIssue.reason)
                    }

                    // if the existing and refreshed issue differ in some way, we should delete and recreate
                    dbExistingIssue != null && refreshedIssue != null -> {
                        dbCartItemIssuesToDelete.add(dbExistingIssue)
                        cartItemIssuesToCreate.add(refreshedIssue)
                    }
                }
            }

            if (cartItemIssuesToCreate.isNotEmpty()) {
                cartItemIssuesToCreateByItemToken.put(cartItemToken, cartItemIssuesToCreate.toSet())
            }
        }

        hardDeleteIssuesAndActions(session, dbCartItemIssuesToDelete)
        if (counts != null) {
            for (issue in dbCartItemIssuesToDelete) {
                counts.add(CartItemIssueReasonChange.DELETED, issue.reason)
            }
        }

        return cartItemIssuesToCreateByItemToken.toMap()
    }

    private fun hardDeleteIssuesAndActions(session: WriteSession, dbCartItemIssues: Set<DbCartItemIssue>) {
        val cids = dbCartItemIssues.map { CartItemIssueId(it.cid.cartItemToken, it.reason) }

        if (settings.get(LOG_CART_ITEM_ISSUE_CREATION_DELETION)) {
            logger.info("Deleting issues: $cids")
        }

        // Delete all the issues
        cids.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE) { cidChunk ->
            session.hibernateSession()
                .createQuery("DELETE FROM DbCartItemIssue WHERE cid IN (:cids)")
                .setParameterList("cids", cidChunk)
                .executeUpdate()

            // Delete all the actions associate with issues
            session.hibernateSession()
                .createQuery("DELETE FROM DbCartItemIssueAction WHERE cid.cartItemIssuePk IN (:cids)")
                .setParameterList("cids", cidChunk)
                .executeUpdate()
        }

        // manually evict the issues and actions from the hibernate session
        // (otherwise hibernate thinks they still exist and throws NonUniqueObjectException when we save new issues
        // with the same key later)
        for (dbCartItemIssue in dbCartItemIssues) {
            session.evict(dbCartItemIssue)
            for (dbCartItemIssueAction in dbCartItemIssue.actions) {
                session.evict(dbCartItemIssueAction)
            }
        }
    }

    @Trace
    // Returned map keys are either cartItem tokens or fake cartItem tokens (collection tokens)
    private fun calculateCartItemIssues(
        session: WriteSession,
        cartItemsForValidationByToken: Map<Token<CART_ITEM>, CartItemForValidation>,
        cartItemsSuperset: Set<CartItemForValidation>,
        runOrderValidators: Boolean,
        counts: CartItemIssueRecalculationCounts? = null,
    ): Map<Token<CART_ITEM>, Set<CartItemIssue>> {
        if (cartItemsForValidationByToken.isEmpty()) {
            return mapOf()
        }
        val cartItemsForValidation = cartItemsForValidationByToken.values.toList()

        val cartToken = cartItemsForValidation.first().cartToken
        val retailerToken = cartItemsForValidation.first().retailerToken
        require(cartItemsForValidation.all { it.cartToken == cartToken })
        require(cartItemsForValidation.all { it.retailerToken == retailerToken })
        val retailer = dbTiming.measureSubStage(
            CartItemIssueDbCostStage.RECALCULATION_LOAD_QUERY,
            CartItemIssueDbCostStage.RECALCULATION_LOAD_WALL,
        ) {
            RetailerQueries.findByToken(session, retailerToken!!).toCartRetailer()
        }

        val issuesByCartItemToken = cartItemIssuesCalculator.getCartItemIssues(
            session = session,
            retailer = retailer,
            cartItemsToComputeIssuesFor = cartItemsForValidation,
            cartItemsSuperset = cartItemsSuperset,
            // These validators are run synchronously so we don't bother running them here unless we're validating an order
            runOrderValidators = runOrderValidators,
        )

        publishAutoResolutionTicketCreationJobs(
            cartItemsForValidationByToken = cartItemsForValidationByToken.filterKeys { issuesByCartItemToken[it]?.isNotEmpty() == true },
            counts = counts,
        )
        return issuesByCartItemToken
    }

    private fun publishAutoResolutionTicketCreationJobs(
        cartItemsForValidationByToken: Map<Token<CART_ITEM>, CartItemForValidation>,
        counts: CartItemIssueRecalculationCounts? = null,
    ) {
        val autoResolutionCreationJobs = cartItemsForValidationByToken.values
            .asSequence()
            .mapNotNullToSet { it.brandCartToken }
            .chunked(autoResolutionTicketCreationBatchSize)
            .map { CreateAutoResolutionTicketsJob(brandCartTokens = it) }
            .toList()

        jobPublisher.publishInBatch(autoResolutionCreationJobs)
        counts?.ticketsScheduled = autoResolutionCreationJobs.sumOf { it.brandCartTokens.size }
    }

    private fun saveCartItemIssues(
        session: WriteSession,
        issuesToCreate: Map<Token<CART_ITEM>, Set<CartItemIssue>>,
        cartItemsForValidationByItemToken: Map<Token<CART_ITEM>, CartItemForValidation>,
    ): Set<CartItemIssue> {
        if (settings.get(LOG_CART_ITEM_ISSUE_CREATION_DELETION)) {
            val issueIDsToCreate = issuesToCreate.flatMap { (itemToken, issues) ->
                issues.map { issue ->
                    CartItemIssueId(
                        cartItemToken = itemToken,
                        reason = issue.reason!!,
                    )
                }
            }
            if (issueIDsToCreate.isNotEmpty()) {
                logger.info("Creating issues: $issueIDsToCreate")
            }
        }
        val dbCartItems = findItemsByToken(
            session = session,
            cartItemTokens = issuesToCreate.keys,
        )

        val dbCartItemIssues = dbCartItemIssueFactory.batchCreate(
            session = session,
            issuesToCreate = issuesToCreate,
            cartItemsForValidationByItemToken = cartItemsForValidationByItemToken,
            dbCartItems = dbCartItems,
            now = clock.currentDateTime(),
        )
        return dbCartItemIssues.mapToSet { wireAdapter.toWire(it) }
    }

    private data class CartItemsForValidationWithSuperset(
        val cartItemsForValidationByToken: Map<Token<CART_ITEM>, CartItemForValidation>,
        val cartItemsSuperset: Set<CartItemForValidation>,
    )

    private fun getCartItemsForValidation(
        session: ReadSession,
        cartToken: Token<CART>,
        cartItemsToRefresh: List<CartItemToRefresh>,
    ): CartItemsForValidationWithSuperset {
        if (cartItemsToRefresh.isEmpty()) {
            return CartItemsForValidationWithSuperset(
                cartItemsForValidationByToken = mapOf(),
                cartItemsSuperset = setOf(),
            )
        }
        val cartItemsToComputeIssuesForTokens = cartItemsToRefresh.map { it.cartItemToken }
        val brandTokens = CartItemQueries.getBrandTokensFromCartItems(session, cartToken, cartItemsToComputeIssuesForTokens)
        if (brandTokens.isEmpty()) {
            return CartItemsForValidationWithSuperset(
                cartItemsForValidationByToken = mapOf(),
                cartItemsSuperset = setOf(),
            )
        }
        val retailerToken = CartQueries.getRetailerTokenFromCart(session, cartToken)
        val cartItemDataForValidation = CartItemQueries.getCartItemsDataForValidation(
            session = session,
            cartToken = cartToken,
            brandTokens = brandTokens,
            includeSavedForLater = true,
        )
        if (cartItemDataForValidation.isEmpty()) {
            return CartItemsForValidationWithSuperset(
                cartItemsForValidationByToken = mapOf(),
                cartItemsSuperset = setOf(),
            )
        }
        val brandsByBrandToken = BrandQueries.getBrandsDataForCartItemIssuesValidation(session, brandTokens)
            .associateBy { it.token }
        val productTokens = cartItemDataForValidation.mapToSet { it.productToken }
        val productsByProductToken = ProductQueries.getProductsDataForCartItemIssuesValidation(session, productTokens)
            .associateBy { it.token }
        val productOptionTokens = cartItemDataForValidation.mapToSet { it.productOptionToken }
        val productOptionsByProductOptionToken = ProductOptionQueries
            .getProductOptionsDataForCartItemIssuesValidation(session, productOptionTokens)
            .associateBy { it.token }
        val cartItemTokens = cartItemDataForValidation.mapToSet { it.token }
        val itemCustomizationDataByCartItemToken = ItemCustomizationQueries.findDataByCartItemTokens(session, cartItemTokens)
        val itemCustomizations = itemCustomizationDataByCartItemToken.mapValues { (_, customizationData) ->
            customizationData.map { it.toItemCustomization() }
        }
        val answeredCustomizationContentHashesByCartItemToken = itemCustomizationDataByCartItemToken.mapValues { (_, customizationData) ->
            customizationData.answeredContentHashes()
        }
        val stockPriceData = dbTiming.measureSubStage(
            CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_QUERY,
            CartItemIssueDbCostStage.RECALCULATION_STOCK_PRICE_WALL,
        ) {
            cartItemDataForValidation.loadStockPriceDataForValidation(session)
        }

        val cartItemsSuperset = cartItemDataForValidation.toCartItemsForValidationOptimized(
            session = session,
            wireAdapter = wireAdapter,
            cartItemGroupKeyFactory = cartItemGroupKeyFactory,
            retailerToken = retailerToken,
            brandsByToken = brandsByBrandToken,
            productsByToken = productsByProductToken,
            productOptionsByToken = productOptionsByProductOptionToken,
            itemCustomizationsByCartItemToken = itemCustomizations,
            answeredCustomizationContentHashesByCartItemToken = answeredCustomizationContentHashesByCartItemToken,
            stockPriceData = stockPriceData,
            staleEntityTokenByCartItem = cartItemsToRefresh.associate { it.cartItemToken to it.staleParentEntityToken },
            staleEntityVersionByCartItem = cartItemsToRefresh.associate { it.cartItemToken to it.staleParentEntityVersion },
        ).toSet()
        val cartItemsToComputeIssuesFor = cartItemsSuperset.filter { it.token in cartItemsToComputeIssuesForTokens }

        return CartItemsForValidationWithSuperset(
            cartItemsForValidationByToken = cartItemsToComputeIssuesFor.associateBy { it.token },
            cartItemsSuperset = cartItemsSuperset,
        )
    }

    private fun findItemsByToken(
        session: ReadSession,
        cartItemTokens: Collection<Token<CART_ITEM>>,
    ): List<DbCartItem> {
        return session.createYawnCriteria(DbCartItemTable) { cartItem ->
            addIn(cartItem.token, cartItemTokens)
            addEq(cartItem.hasPositiveQuantity, true)
            addIsNull(cartItem.checkedOutAt)
        }.list()
    }
}
