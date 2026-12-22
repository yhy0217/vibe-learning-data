package com.faire.carts.issues

import com.faire.address.Country
import com.faire.carts.CartSetting.CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP
import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.metrics.CartItemIssueDbCostMetric
import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.carts.metrics.CartItemIssueMetricAttribution
import com.faire.carts.metrics.CartItemIssuePipelineMetric
import com.faire.carts.metrics.CartItemIssuePipelineStage
import com.faire.carts.persistence.DbBrandCustomer
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.persistence.DbProductCollectionItemTable
import com.faire.carts.persistence.DbProductCollectionTable
import com.faire.carts.persistence.DbProductOptionTable
import com.faire.carts.persistence.DbProductTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.email.EmailAddress
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.getByToken
import com.faire.proto.data.Product
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val CHUNK_SIZE = 1000
private val logger = Logger.getLogger(ProductArea.CART)
private val slowLogger = SlowLogger(logger)

@TagProductArea(ProductArea.CART)
@Singleton
internal class CartsIdentifyStaleCartItemsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val eventPublisher: EventPublisher,
    private val clock: Clock,
    private val settings: Settings,
    private val dbTiming: CartItemIssueDbTiming,
    private val shadowCounterfactuals: CartItemIssueShadowCounterfactuals,
) : JobHandler<IdentifyStaleCartItemsJob> {
    override fun handle(job: IdentifyStaleCartItemsJob): JobRun {
        val productOptionToken = job.productOptionToken
        val productToken = job.productToken
        val productCollectionToken = job.productCollectionToken
        val cartToken = job.cartToken
        val brandToken = job.brandToken
        val brandCustomerToken = job.brandCustomerToken
        val nonNullTokens = listOfNotNull(
            productToken,
            productOptionToken,
            productCollectionToken,
            cartToken,
            brandToken,
            brandCustomerToken,
        )

        if (nonNullTokens.size != 1) {
            return JobRun.abort("Must have a single non-null token for $job")
        }

        val parentEntityToken = checkNotNull(
            productToken
                ?: productOptionToken
                ?: productCollectionToken
                ?: cartToken
                ?: brandToken
                ?: brandCustomerToken,
        )

        var events = listOf<RecalculateCartItemIssuesEvent>()
        var shouldSkipJobWithMessage = Pair(false, "")
        var lookupScope = if (productOptionToken == null) {
            CartItemIssueLookupScope.OTHER_DIRECT_ENTITY
        } else {
            CartItemIssueLookupScope.DIRECT_OPTION
        }
        var droppedWithoutPriceWidening = 0
        var optionContext: OptionContext? = null
        var shadowCandidates = listOf<StaleCartItemLocale>()

        val inactiveCartDurationThreshold = settings.get(CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD)
        identifyInPrimary(job, { lookupScope }) { session ->
            val brandCustomer = if (brandCustomerToken != null) {
                session.getByToken<DbBrandCustomer, BRAND_CUSTOMER>(brandCustomerToken)
            } else {
                null
            }

            // When triggered by a single product option (e.g. it went out of stock), check whether it belongs to an
            // open-sizing product so we recompute issues for the whole per-style group, not just the triggering
            // option: sibling items' INVALID_MOQ_OPEN_SIZING eligibility can change even though only one option's
            // availability did. The same applies to an option in a prepack when pack-level stock issues are on: one
            // size's stock decides the issue on every size in the pack.
            val productTokenToWidenOptionTo = productOptionToken?.let { token ->
                val context = session.createYawnProjectedCriteria(
                    DbProductOptionTable,
                ) { productOptions ->
                    addEq(productOptions.token, token)
                    val products = join(productOptions.product)
                    project(
                        CartsIdentifyStaleCartItemsJobHandler_OptionContextProjection.create(
                            productToken = products.token,
                            brandToken = products.brandToken,
                            perStyleMinOrderQuantity = products.perStyleMinOrderQuantity,
                            productLifecycleState = products.lifecycleState,
                            productState = products.state,
                            optionLifecycleState = productOptions.lifecycleState,
                            optionState = productOptions.state,
                            allowSalesWhenOutOfStock = products.allowSalesWhenOutOfStock,
                        ),
                    )
                }.uniqueResult() ?: return@let null
                optionContext = context

                val isOpenSizing = context.perStyleMinOrderQuantity > 0L
                val hasPackLevelStockIssues = settings.get(context.brandToken, ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014)
                lookupScope = when {
                    isOpenSizing -> CartItemIssueLookupScope.WIDENED_OPEN_SIZING_PRODUCT
                    hasPackLevelStockIssues && isInPrePack(session, token) -> CartItemIssueLookupScope.WIDENED_PREPACK_PRODUCT
                    else -> CartItemIssueLookupScope.DIRECT_OPTION
                }
                context.productToken.takeUnless { lookupScope == CartItemIssueLookupScope.DIRECT_OPTION }
            }

            val staleCartItems = session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                val carts = join(cartItems.cart)
                val retailers = join(carts.retailer)
                val ownerUsers = join(retailers.ownerUser)

                if ((productToken != null && productOptionToken == null) || productTokenToWidenOptionTo != null) {
                    addEq(cartItems.productToken, productToken ?: productTokenToWidenOptionTo!!)
                } else if (productOptionToken != null) {
                    addEq(cartItems.productOptionToken, productOptionToken)
                }
                if (productCollectionToken != null) {
                    addEq(cartItems.productCollectionToken, productCollectionToken)
                }
                if (cartToken != null) {
                    addEq(cartItems.cartToken, cartToken)
                }
                if (brandToken != null) {
                    addEq(cartItems.brandToken, brandToken)
                }
                if (brandCustomerToken != null) {
                    addEq(cartItems.brandToken, brandCustomer!!.brandToken)
                    val emailAddress = EmailAddress.parse(brandCustomer.emailAddress)
                    if (emailAddress != null) {
                        addEq(ownerUsers.emailAddress, emailAddress)
                    }
                }
                val brandCarts = join(cartItems.brandCart)
                addGt(
                    brandCarts.lastUpdatedByRetailerAt,
                    clock.currentDateTime().minus(inactiveCartDurationThreshold.duration.toMillis()),
                )
                addEq(cartItems.hasPositiveQuantity, true)
                addEq(carts.active, true)
                project(
                    CartsIdentifyStaleCartItemsJobHandler_StaleCartItemLocaleProjection.create(
                        cartItemToken = cartItems.token,
                        cartToken = cartItems.cartToken,
                        localeKey = ownerUsers.localeKey,
                        localeVersion = ownerUsers.version,
                        productOptionToken = cartItems.productOptionToken,
                        retailerCountry = retailers.country,
                        quantity = cartItems.quantity,
                        productCollectionToken = cartItems.productCollectionToken,
                    ),
                )
            }.list()

            val staleEntityVersion = when {
                productToken != null -> session.createYawnProjectedCriteria(DbProductTable) { products ->
                    addEq(products.token, productToken)
                    project(products.version)
                }.uniqueResult()
                productOptionToken != null -> {
                    val optionToken = session.createYawnProjectedCriteria(DbProductOptionTable) { productOptions ->
                        addEq(productOptions.token, productOptionToken)
                        project(productOptions.version)
                    }.uniqueResult()
                    if (optionToken == null) {
                        // It is possible that the product option is not yet replicated to the service, but the token was used,
                        // e.g. DbProductOptionInventoryUnit. In this case we want to ack the job, since replication of the
                        // product option will trigger issue calculation.
                        shouldSkipJobWithMessage = Pair(
                            true,
                            "Product option $productOptionToken not yet replicated to service, so skipping processing of the job.",
                        )
                        return@identifyInPrimary
                    } else {
                        optionToken
                    }
                }
                productCollectionToken != null -> session.createYawnProjectedCriteria(DbProductCollectionTable) { productCollections ->
                    addEq(productCollections.token, productCollectionToken)
                    project(productCollections.version)
                }.uniqueResult()
                cartToken != null -> session.createYawnProjectedCriteria(DbCartTable) { carts ->
                    addEq(carts.token, cartToken)
                    project(carts.version)
                }.uniqueResult()
                brandToken != null -> {
                    val brandVersion = session.createYawnProjectedCriteria(DbBrandTable) { brands ->
                        addEq(brands.token, brandToken)
                        project(brands.version)
                    }.uniqueResult()
                    if (brandVersion == null) {
                        // It is possible that the brand is not yet replicated to the service, because this job may be triggered by
                        // geo restrictions or shop preferences being created alongside the brand, which means the token exists
                        // but just has not been replicated. In this case we want to ack the job, since there aren't actually any
                        // possible stale items since the brand was only just created, and issue calculation will be triggered in
                        // the future if needed.

                        shouldSkipJobWithMessage = Pair(
                            true,
                            "Brand $brandToken not yet replicated to service, so skipping processing of the job.",
                        )
                        return@identifyInPrimary
                    } else {
                        brandVersion
                    }
                }
                brandCustomerToken != null -> brandCustomer!!.version
                else -> throw Exception("")
            }!!

            if (job.triggerSource == CartItemIssueTriggerSource.PRICE && productTokenToWidenOptionTo != null) {
                droppedWithoutPriceWidening = staleCartItems.count { it.productOptionToken != productOptionToken }
            }
            if (job.priceChange != null || job.inventoryChange != null) {
                shadowCandidates = staleCartItems
            }
            val attribution = job.attribution(lookupScope)
            events = staleCartItems.map { candidate ->
                candidate.toEvent(
                    parentEntityToken = parentEntityToken,
                    staleEntityVersion = staleEntityVersion,
                    now = clock.currentDateTime(),
                    attribution = attribution,
                )
            }
        }

        if (shouldSkipJobWithMessage.first) {
            return JobRun.done(shouldSkipJobWithMessage.second)
        }

        val attribution = CartItemIssueMetricAttribution(job.attribution(lookupScope))
        events.chunked(CHUNK_SIZE).forEach { chunk ->
            eventPublisher.publishBatch(chunk, clock.currentDateTime())
            CartItemIssuePipelineMetric.record(
                CartItemIssuePipelineStage.EMITTED_CANDIDATE,
                chunk.size,
                attribution,
            )
        }
        CartItemIssuePipelineMetric.record(
            CartItemIssuePipelineStage.SHADOW_NO_PRICE_WIDENING,
            droppedWithoutPriceWidening,
            attribution,
        )
        recordGeneratedEvents(parentEntityToken, events.size)
        val resolvedOptionContext = optionContext
        if (resolvedOptionContext != null && productOptionToken != null && shadowCandidates.isNotEmpty()) {
            recordShadowComparisons(job, productOptionToken, resolvedOptionContext, shadowCandidates, attribution)
        }

        return JobRun.done("Found ${events.size} cart items backed by $parentEntityToken")
    }

    private fun recordShadowComparisons(
        job: IdentifyStaleCartItemsJob,
        optionToken: Token<PRODUCT_OPTION>,
        context: OptionContext,
        candidates: List<StaleCartItemLocale>,
        attribution: CartItemIssueMetricAttribution,
    ) {
        val standardItems = candidates.filter { it.productOptionToken == optionToken && it.productCollectionToken == null }
        if (standardItems.isEmpty()) return

        try {
            val priceChange = job.priceChange
            if (job.triggerSource == CartItemIssueTriggerSource.PRICE &&
                priceChange != null &&
                settings.get(ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP)
            ) {
                val countries = standardItems.mapToSet { it.retailerCountry }
                val unchangedCountries = dbTiming.measure(
                    record = { queryNanos, transactionNanos ->
                        CartItemIssueDbCostMetric.record(CartItemIssueDbCostStage.SHADOW_PRICE_QUERY, queryNanos, attribution)
                        CartItemIssueDbCostMetric.record(
                            CartItemIssueDbCostStage.SHADOW_PRICE_TRANSACTION,
                            transactionNanos,
                            attribution,
                        )
                    },
                ) {
                    transactor.callPrimaryReadOnly(retryStrategy = TransactionRetryStrategy.NO_RETRIES) { session ->
                        shadowCounterfactuals.findUnchangedPriceCountries(
                            session = session,
                            productOptionToken = optionToken,
                            brandToken = context.brandToken,
                            change = priceChange,
                            retailerCountries = countries,
                        )
                    }
                }
                CartItemIssuePipelineMetric.record(
                    CartItemIssuePipelineStage.SHADOW_PRICE_UNCHANGED_OR_UNUSED_REGION,
                    standardItems.count { it.retailerCountry in unchangedCountries },
                    attribution,
                )
            }

            val inventoryChange = job.inventoryChange
            if (job.triggerSource == CartItemIssueTriggerSource.INVENTORY && inventoryChange != null) {
                val subject = context.inventorySubject(optionToken)
                val byQuantity = mutableMapOf<Long, Boolean>()
                CartItemIssuePipelineMetric.record(
                    CartItemIssuePipelineStage.SHADOW_NO_STOCK_TRANSITION,
                    standardItems.count { item ->
                        byQuantity.getOrPut(item.quantity) {
                            shadowCounterfactuals.hasUnchangedInventoryState(
                                change = inventoryChange,
                                subject = subject,
                                cartItemToken = item.cartItemToken,
                                cartToken = item.cartToken,
                                quantity = item.quantity,
                                isPrePack = false,
                            )
                        }
                    },
                    attribution,
                )
            }
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            CartItemIssuePipelineMetric.record(CartItemIssuePipelineStage.SHADOW_COMPARISON_FAILED, 1, attribution)
            slowLogger.warn(
                "shadow-pruning-measurement-failed",
                e,
                { "Could not measure cart item issue pruning in shadow mode" },
            ) {
                CustomLogDetails.metadata("productOptionToken" to optionToken, "triggerSource" to job.triggerSource)
            }
        }
    }

    private fun identifyInPrimary(
        job: IdentifyStaleCartItemsJob,
        lookupScope: () -> CartItemIssueLookupScope,
        operation: (ReadSession) -> Unit,
    ) {
        dbTiming.measure(
            record = { queryNanos, transactionNanos ->
                val attribution = CartItemIssueMetricAttribution(job.attribution(lookupScope()))
                CartItemIssuePipelineMetric.record(CartItemIssuePipelineStage.IDENTIFY_JOB, 1, attribution)
                CartItemIssueDbCostMetric.record(CartItemIssueDbCostStage.IDENTIFY_QUERY, queryNanos, attribution)
                CartItemIssueDbCostMetric.record(CartItemIssueDbCostStage.IDENTIFY_TRANSACTION, transactionNanos, attribution)
            },
        ) {
            transactor.callPrimaryReadOnly(block = operation)
        }
    }

    private fun isInPrePack(session: ReadSession, productOptionToken: Token<PRODUCT_OPTION>): Boolean {
        return session.createYawnProjectedCriteria(DbProductCollectionItemTable) { productCollectionItems ->
            addEq(productCollectionItems.productOptionToken, productOptionToken)
            project(YawnProjections.count(productCollectionItems.token))
        }.uniqueResult()!! > 0L
    }

    private fun recordGeneratedEvents(
        token: Token<*>,
        eventsCount: Int,
    ) {
        if (eventsCount > 0) {
            RecalculateCartItemIssueEventMetric.record(
                eventsCount.toLong(),
                RecalculateCartItemIssueEventMetric.Labels.ENTITY_NAME withValue token.type().name,
            )
        }
    }

    @YawnProjection
    internal data class OptionContext(
        val productToken: Token<PRODUCT>,
        val brandToken: Token<BRAND>,
        val perStyleMinOrderQuantity: Long,
        val productLifecycleState: Product.LifecycleState,
        val productState: Product.State,
        val optionLifecycleState: Product.LifecycleState,
        val optionState: Product.State,
        val allowSalesWhenOutOfStock: Boolean,
    ) {
        fun inventorySubject(optionToken: Token<PRODUCT_OPTION>): CartItemIssueShadowCounterfactuals.InventorySubject {
            return CartItemIssueShadowCounterfactuals.InventorySubject(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                productSalesPaused = productLifecycleState == Product.LifecycleState.PUBLISHED &&
                    productState == Product.State.SALES_PAUSED,
                optionSalesPaused = optionLifecycleState == Product.LifecycleState.PUBLISHED &&
                    optionState == Product.State.SALES_PAUSED,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                isOpenSizing = perStyleMinOrderQuantity > 0L,
            )
        }
    }

    @YawnProjection
    internal data class StaleCartItemLocale(
        val cartItemToken: Token<CART_ITEM>,
        val cartToken: Token<CART>,
        val localeKey: LocaleKey?,
        val localeVersion: Long,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val retailerCountry: Country,
        val quantity: Long,
        val productCollectionToken: Token<PREPACK>?,
    ) {
        fun toEvent(
            parentEntityToken: Token<*>,
            staleEntityVersion: Long,
            now: DateTime,
            attribution: List<CartItemIssueAttribution>,
        ): RecalculateCartItemIssuesEvent {
            if (localeKey == null) {
                throw Exception("Cannot create cart item issue. User has a null locale key")
            }
            return RecalculateCartItemIssuesEvent(
                cartItemToken = cartItemToken,
                cartToken = cartToken,
                triggeringEntityToken = parentEntityToken,
                triggeringEntityVersion = staleEntityVersion,
                localeKey = localeKey,
                localeSourceVersion = localeVersion,
                retryCount = 0,
                originalCreationTime = now,
                attribution = attribution,
            )
        }
    }
}
