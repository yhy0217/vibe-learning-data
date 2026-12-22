package com.faire.carts.v2

import com.faire.carts.CartSetting.CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD
import com.faire.carts.CartSetting.PUBLISH_CART_ITEM_ISSUE_REFRESH_AFTER_CART_UPDATE_261203
import com.faire.carts.CartsCartManager
import com.faire.carts.CartsCartManager.UpdatingUserToken
import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.carts.issues.ForceRefreshCartJob
import com.faire.carts.metrics.CartUpdateWriteTransactionMetric
import com.faire.carts.metrics.CartUpdateWriteTransactionReadsMetric
import com.faire.carts.persistence.CartQueries
import com.faire.carts.producers.CartUpdatePreloadedInputs
import com.faire.carts.producers.CartUpdateRequestedPrepacksProducer
import com.faire.carts.producers.UnsavedImageOwnersProducer
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LoggingMdc
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.carts.UpdateCartRequestV2.BrandCartForUpdate
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.time.Duration

// TODO(oren): After migration, move all the logic from CartsRealCartManager into this class.
@Singleton
internal class CartsUpdateCartRequestProcessor @Inject constructor(
    private val transactor: Transactor,
    private val cartManager: CartsCartManager,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    private val unsavedImageOwnersProducer: UnsavedImageOwnersProducer,
    private val cartUpdateRequestedPrepacksProducer: CartUpdateRequestedPrepacksProducer,
    private val cartUpdateItemsResolver: CartUpdateItemsResolver,
) {
    fun processUpdateCartRequest(
        cartToken: Token<CART>,
        cartItemsForUpdate: List<CartItemForUpdate>,
        brandCartsForUpdate: List<BrandCartForUpdate>,
        requestedShipDates: Map<String, Long>,
        currencyUnit: CurrencyUnit,
        isForBrandInvoice: Boolean,
        transactionReadsPath: CartUpdateWriteTransactionReadsMetric.Path?,
        forceUpdate: Boolean? = false,
        preloadedInputs: CartUpdatePreloadedInputs? = null,
        refreshIssuesAfterCommit: Boolean = false,
    ): UpdateCartResultAndLoggingData {
        val prefetchedImageOwners = unsavedImageOwnersProducer.produces(
            cartToken = cartToken,
            customizations = (cartItemsForUpdate + brandCartsForUpdate.flatMap { it.items }).flatMap { it.customizations },
        ).ownerByImageToken
        return transactor.callPrimary { session ->
            processUpdateCartsRequest(
                session = session,
                cartToken = cartToken,
                cartItemsForUpdate = cartItemsForUpdate,
                brandCartsForUpdate = brandCartsForUpdate,
                requestedShipDates = requestedShipDates,
                currencyUnit = currencyUnit,
                forceUpdate = forceUpdate,
                isForBrandInvoice = isForBrandInvoice,
                prefetchedImageOwners = prefetchedImageOwners,
                preloadedInputs = preloadedInputs,
                transactionReadsPath = transactionReadsPath,
                refreshIssuesAfterCommit = refreshIssuesAfterCommit,
            )
        }
    }

    fun processUpdateCartsRequest(
        session: WriteSession,
        cartToken: Token<CART>,
        cartItemsForUpdate: List<CartItemForUpdate> = listOf(),
        brandCartsForUpdate: List<BrandCartForUpdate>,
        requestedShipDates: Map<String, Long> = mapOf(),
        currencyUnit: CurrencyUnit,
        forceUpdate: Boolean? = false,
        isForBrandInvoice: Boolean = false,
        prefetchedImageOwners: Map<Token<IMAGE>, Token<USER>>,
        updatingUserToken: UpdatingUserToken? = null,
        refreshAnswerFingerprintsOnReAdd: Boolean = false,
        preloadedInputs: CartUpdatePreloadedInputs? = null,
        transactionReadsPath: CartUpdateWriteTransactionReadsMetric.Path? = null,
        refreshIssuesAfterCommit: Boolean = false,
    ): UpdateCartResultAndLoggingData {
        val transactionStopwatch = clock.createStopwatch()
        if (transactionReadsPath != null) {
            session.addPostCommitTask {
                CartUpdateWriteTransactionMetric.record(transactionReadsPath, transactionStopwatch.elapsed())
            }
        }
        val inactiveCartDurationThreshold = settings.get(CART_ITEM_ISSUE_RECALCULATION_CART_AGE_THRESHOLD)
        val dbCart = CartQueries.findByToken(session, cartToken)

        val requestItems = CartUpdateRequestItemsMerger.merge(cartItemsForUpdate, brandCartsForUpdate)
        val writeResult = cartManager.updateCart(
            session = session,
            dbCart = dbCart,
            requestedShipDates = requestedShipDates.mapKeys { it.key.toToken() },
            cartItemsToModify = cartUpdateItemsResolver.resolve(
                session = session,
                dbCart = dbCart,
                requestItems = requestItems,
                requestedPrepacks = preloadedInputs?.requestedPrepacks
                    ?: cartUpdateRequestedPrepacksProducer.produces(requestItems),
            ),
            brandCartsToModify = brandCartsForUpdate.toUpdateRequestBrandCarts(),
            refreshCartAfterUpdate = false,
            displayCurrency = currencyUnit,
            forceUpdate = forceUpdate ?: false,
            isForBrandInvoice = isForBrandInvoice,
            prefetchedImageOwners = prefetchedImageOwners,
            updatingUserToken = updatingUserToken,
            refreshAnswerFingerprintsOnReAdd = refreshAnswerFingerprintsOnReAdd,
            preloadedInputs = preloadedInputs,
            refreshIssuesInTransaction = !refreshIssuesAfterCommit,
            onInputsLoaded = {
                if (transactionReadsPath != null) {
                    CartUpdateWriteTransactionReadsMetric.record(transactionReadsPath, transactionStopwatch.elapsed())
                }
            },
        )
        val result = writeResult.resultAndLoggingData

        val updatedBrandCartTokens = result.brandData.asSequence()
            .filter { brandData ->
                val previouslyLastUpdatedByRetailerAt = brandData.previouslyLastUpdatedByRetailerAt ?: return@filter false
                previouslyLastUpdatedByRetailerAt.isBeforeInclusive(inactiveCartDurationThreshold.duration, clock.currentDateTime())
            }
            .mapToSet { it.brandCartToken }
        val enqueuedAt = clock.currentDateTime()
        jobPublisher.publishInBatch(
            updatedBrandCartTokens.map { ForceRefreshCartJob(cartToken = cartToken, brandCartToken = it, enqueuedAt = enqueuedAt) },
        )

        val cartItemTokensToRefreshByBrandCart = if (
            refreshIssuesAfterCommit ||
            settings.get(LoggingMdc.rootOperationIdOrNew(), PUBLISH_CART_ITEM_ISSUE_REFRESH_AFTER_CART_UPDATE_261203)
        ) {
            writeResult.cartItemTokensToRefreshByBrandCart - updatedBrandCartTokens
        } else {
            mapOf()
        }
        if (cartItemTokensToRefreshByBrandCart.isNotEmpty()) {
            session.addPostCommitTask {
                val cartItemRefreshesEnqueuedAt = clock.currentDateTime()
                jobPublisher.publishInBatch(
                    cartItemTokensToRefreshByBrandCart.map { (brandCartToken, cartItemTokens) ->
                        ForceRefreshCartJob(
                            cartToken = cartToken,
                            brandCartToken = brandCartToken,
                            cartItemTokens = cartItemTokens.toList(),
                            enqueuedAt = cartItemRefreshesEnqueuedAt,
                        )
                    },
                )
            }
        }

        return result
    }
}

private fun DateTime.isBeforeInclusive(duration: Duration, other: DateTime): Boolean {
    return this <= other.minus(duration.toMillis())
}
