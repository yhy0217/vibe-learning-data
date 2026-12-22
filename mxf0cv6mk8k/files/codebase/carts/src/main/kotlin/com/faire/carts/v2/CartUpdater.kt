package com.faire.carts.v2

import com.faire.carts.CartItemQuantitiesFetcher
import com.faire.carts.CartItemQuantitiesFetcher.CartItemQuantity
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.carts.CartsCartManager.UpdatingUserToken
import com.faire.carts.ReachedMinimumCalculator
import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.carts.UserAddedCartItemEvent
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.metrics.CartUpdateWriteTransactionReadsMetric
import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.carts.producers.CartUpdateRequest
import com.faire.carts.producers.CartUpdateResponseGraph
import com.faire.carts.producers.CartUpdateWriteGraph
import com.faire.carts.producers.UnsavedImageOwnersProducer
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.event.EventPublisher
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.ItemCustomization
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartUpdater @Inject constructor(
    private val cartAuthChecker: CartAuthChecker,
    private val cartRetailerLoader: CartRetailerLoader,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val eventPublisher: EventPublisher,
    private val updateCartRequestProcessor: CartsUpdateCartRequestProcessor,
    private val transactor: Transactor,
    private val cartItemQuantitiesFetcher: CartItemQuantitiesFetcher,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val cartFetcher: CartFetcher,
    private val clientEventsLogger: CartClientEventsLogger,
    private val shipmentUpdateEventsLogger: CartShipmentUpdateEventsLogger,
    private val cartUpdateCoalescingLock: CartUpdateCoalescingLock,
    private val settings: Settings,
    private val cartUpdateWriteGraph: CartUpdateWriteGraph,
    private val cartUpdateResponseGraph: CartUpdateResponseGraph,
    private val cartUpdatePathResolver: CartUpdatePathResolver,
    private val cartUpdateResponseShadowComparator: CartUpdateResponseShadowComparator,
    private val unsavedImageOwnersProducer: UnsavedImageOwnersProducer,
    private val sessionDataProvider: SessionDataProvider,
    private val visitFeaturedCartItemCache: VisitFeaturedCartItemCache,
) {
    fun incrementCartItems(
        cartRetailer: CartRetailer,
        cartToken: Token<CART>,
        incrementItems: List<ValidatedIncrementItem>,
        updatingUserToken: UpdatingUserToken,
    ): UpdateCartResponseV2 {
        cartAuthChecker.assertCartAccessForRetailer(cartRetailer.token, cartToken)

        val currencyUnit = userSessionCurrencyProvider.get(cartRetailer.toRetailerSessionInfo())
        val prefetchedImageOwners = prefetchImageOwners(cartToken, incrementItems)
        val updateResult = transactor.callPrimary { session ->
            applyIncrements(
                session = session,
                cartToken = cartToken,
                currencyUnit = currencyUnit,
                incrementItems = incrementItems,
                updatingUserToken = updatingUserToken,
                prefetchedImageOwners = prefetchedImageOwners,
            )
        }

        clientEventsLogger.logCartUpdateEvent(updateResult)

        return getCartPostUpdate(
            updateCartResult = updateResult,
            cartRetailer = cartRetailer,
            cartToken = cartToken,
            responseSource = ResponseSource.CART_FETCHER,
        )
    }

    fun sessionlessIncrementCartItems(
        cartToken: Token<CART>,
        incrementItems: List<ValidatedIncrementItem>,
    ): UpdateCartResponseV2 {
        val prefetchedImageOwners = prefetchImageOwners(cartToken, incrementItems)
        val updateResult = transactor.callPrimary { session ->
            val cartRetailer = cartRetailerLoader.loadCartRetailerForCart(session, cartToken)

            applyIncrements(
                session = session,
                cartToken = cartToken,
                currencyUnit = userSessionCurrencyProvider.get(cartRetailer.toRetailerSessionInfo()),
                incrementItems = incrementItems,
                updatingUserToken = UpdatingUserToken(
                    userToken = null,
                    isRetailer = true,
                    // The preorder view filter evaluates the current session's eligibility and cannot
                    // run without a session. Callers of this RPC act on the retailer's behalf with items
                    // from an existing order, which already passed ordering rules when it was placed.
                    bypassPreorderViewFilter = true,
                    isRetailerInitiatedEdit = false,
                ),
                prefetchedImageOwners = prefetchedImageOwners,
            )
        }

        return UpdateCartResponseV2(
            token = cartToken.id,
            updatedBrandData = updateResult.brandData.map { it.toUpdatedBrandData() },
        )
    }

    fun updateCart(
        cartToken: Token<CART>,
        cartItemsForUpdate: List<CartItemForUpdate>,
        brandCartsForUpdate: List<UpdateCartRequestV2.BrandCartForUpdate>,
        requestedShipDates: Map<String, Long>,
        cartRetailer: CartRetailer?,
    ): UpdateCartResponseV2 {
        cartAuthChecker.assertCartAccess(cartToken)

        val currencyUnit = userSessionCurrencyProvider.get()
        val usesProducerGraph = cartRetailer != null && cartUpdatePathResolver.usesProducerGraph(cartRetailer.token)
        val updateCartResult = if (usesProducerGraph) {
            cartUpdateWriteGraph.produces(
                request = CartUpdateRequest(
                    cartToken = cartToken,
                    cartItemsForUpdate = cartItemsForUpdate,
                    brandCartsForUpdate = brandCartsForUpdate,
                    requestedShipDates = requestedShipDates,
                    isForBrandInvoice = false,
                ),
                currencyUnit = currencyUnit,
            )
        } else {
            cartUpdateCoalescingLock.withLock(cartToken) {
                updateCartRequestProcessor.processUpdateCartRequest(
                    cartToken = cartToken,
                    cartItemsForUpdate = cartItemsForUpdate,
                    brandCartsForUpdate = brandCartsForUpdate,
                    requestedShipDates = requestedShipDates,
                    currencyUnit = currencyUnit,
                    isForBrandInvoice = false,
                    transactionReadsPath = CartUpdateWriteTransactionReadsMetric.Path.CURRENT,
                )
            }
        }

        clientEventsLogger.logCartUpdateEvent(updateCartResult)

        return getCartPostUpdate(
            updateCartResult = updateCartResult,
            cartRetailer = cartRetailer,
            cartToken = cartToken,
            responseSource = when {
                usesProducerGraph -> ResponseSource.RESPONSE_GRAPH
                cartRetailer != null &&
                    settings.get(cartRetailer.token, SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123) ->
                    ResponseSource.CART_FETCHER_WITH_SHADOW_COMPARISON
                else -> ResponseSource.CART_FETCHER
            },
        )
    }

    private fun applyIncrements(
        session: WriteSession,
        cartToken: Token<CART>,
        currencyUnit: CurrencyUnit,
        incrementItems: List<ValidatedIncrementItem>,
        updatingUserToken: UpdatingUserToken,
        prefetchedImageOwners: Map<Token<IMAGE>, Token<USER>>,
    ): UpdateCartResultAndLoggingData {
        val brandTokens = incrementItems.map { it.brandToken }

        val preExistingCartItemQuantitiesByKey = cartItemQuantitiesFetcher.getCartItemQuantitiesByKey(
            session = session,
            cartToken = cartToken,
            brandTokens = brandTokens,
        )

        // combine items of the same key into a single cart item
        val cartItemUpdates = incrementItems.associateBy { it.getCartItemUniqueKey() }.map { (cartItemKey, incrementItem) ->
            val existingCartItemQuantity = preExistingCartItemQuantitiesByKey[cartItemKey]
            val existingQuantity = existingCartItemQuantity?.quantity ?: 0

            val customizations = incrementItem.customizationsFor(existingCartItemQuantity)

            // cart updateRequestProcesser requires a collectionTokens to be passed in through the optionToken field
            val productOptionTokenString = when (incrementItem) {
                is ValidatedIncrementItem.IncrementIndividualItem -> {
                    incrementItem.productOptionToken.id
                }
                is ValidatedIncrementItem.IncrementPrepackItem -> {
                    incrementItem.productCollectionToken.id
                }
            }
            CartItemForUpdate(
                // items with the same productOptionToken should also have the same productToken
                productToken = incrementItem.productToken.id,
                productOptionToken = productOptionTokenString,
                quantity = existingQuantity + incrementItem.quantityIncrease,
                // existingCartItem always has the ItemCustomizationTokens populated, incrementItem might not
                customizations = customizations,
                dataFetchId = incrementItem.loggingData.dataFetchIds,
                dataFetchCandidateId = incrementItem.loggingData.dataFetchCandidateId,
                surfaceViewId = incrementItem.loggingData.surfaceViewId,
                surface = incrementItem.loggingData.surface,
                surfaceVariant = incrementItem.loggingData.surfaceVariant,
                productContainerDefinition = incrementItem.loggingData.productContainerDefinition,
            )
        }

        val brandCartsForUpdate = cartItemUpdates.groupBy { it.brandToken }.map { (brandToken, itemUpdates) ->
            UpdateCartRequestV2.BrandCartForUpdate(
                brandToken = brandToken,
                items = itemUpdates,
            )
        }
        return updateCartRequestProcessor.processUpdateCartsRequest(
            session = session,
            cartToken = cartToken,
            currencyUnit = currencyUnit,
            brandCartsForUpdate = brandCartsForUpdate,
            prefetchedImageOwners = prefetchedImageOwners,
            updatingUserToken = updatingUserToken,
            refreshAnswerFingerprintsOnReAdd = true,
        )
    }

    private fun prefetchImageOwners(
        cartToken: Token<CART>,
        incrementItems: List<ValidatedIncrementItem>,
    ): Map<Token<IMAGE>, Token<USER>> {
        if (incrementItems.none { item -> item.customizationData.any { it.fileToken != null } }) return mapOf()

        val preExistingCartItemQuantitiesByKey = transactor.callPrimaryReadOnly { session ->
            cartItemQuantitiesFetcher.getCartItemQuantitiesByKey(
                session = session,
                cartToken = cartToken,
                brandTokens = incrementItems.map { it.brandToken },
            )
        }
        return unsavedImageOwnersProducer.produces(
            cartToken = cartToken,
            customizations = incrementItems.flatMap { item ->
                item.customizationsFor(preExistingCartItemQuantitiesByKey[item.getCartItemUniqueKey()])
            },
        ).ownerByImageToken
    }

    private fun ValidatedIncrementItem.customizationsFor(
        existingCartItemQuantity: CartItemQuantity?,
    ): List<ItemCustomization> = existingCartItemQuantity?.customizations ?: customizationData.map { it.toItemCustomization() }

    private fun getCartPostUpdate(
        updateCartResult: UpdateCartResultAndLoggingData,
        cartRetailer: CartRetailer?,
        cartToken: Token<CART>,
        responseSource: ResponseSource,
    ): UpdateCartResponseV2 {
        // If we didn't have `cartRetailer` we would throw in `assertCartAccess`
        val cartRetailer = cartRetailer!!
        val cartInformation: CartInformation? = if (updateCartResult.brandData.isNotEmpty()) {
            val validatedGetCartRequest = getCartRequestValidator.validateFetchAfterCartUpdateRequest(
                cartToken = cartToken,
                retailerToken = cartRetailer.token,
                brandTokens = updateCartResult.brandData.mapToSet { it.brandToken },
                amountAddedByCartItem = updateCartResult.brandData
                    .flatMap { it.amountAddedByCartItem.entries }
                    .associate { it.key to it.value },
                editedShipmentKeysByBrand = updateCartResult.brandData.associate { it.brandToken to it.editedShipmentKeys },
            )
            when (responseSource) {
                ResponseSource.RESPONSE_GRAPH -> {
                    settings.getAndRecordAssignment(cartRetailer.token, SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123)
                    cartUpdateResponseGraph.produces(
                        cartRetailer = cartRetailer,
                        validatedGetCartRequest = validatedGetCartRequest,
                        includeEmptyBrandCarts = true,
                    )
                }
                ResponseSource.CART_FETCHER_WITH_SHADOW_COMPARISON -> cartUpdateResponseShadowComparator.getCartInformation(
                    cartRetailer = cartRetailer,
                    validatedGetCartRequest = validatedGetCartRequest,
                )
                ResponseSource.CART_FETCHER -> cartFetcher.getCartInformation(
                    retailer = cartRetailer,
                    validatedGetCartRequest = validatedGetCartRequest,
                    includeEmptyBrandCarts = true,
                )
            }
        } else {
            null
        }
        if (cartInformation != null) {
            visitFeaturedCartItemCache.set(
                sessionData = sessionDataProvider.get(),
                cartItemTokenByBrandCart = cartInformation.visitFeaturedCartItemUpdates.cartItemTokenByBrandCart,
            )
        }
        val brandCarts: List<BrandCartV2> = cartInformation?.brandCartsV2 ?: listOf()

        if (cartRetailer.ownerUserToken != null) {
            eventPublisher.publish(UserAddedCartItemEvent(cartRetailer.token, cartRetailer.ownerUserToken))
        }

        val brandCartsByBrandToken = brandCarts.associateBy { it.brandToken }
        val response = UpdateCartResponseV2(
            token = cartToken.id,
            brandCarts = brandCarts,
            updatedBrandData = updateCartResult.brandData.map { brandData ->
                val updatedShipmentGroup = cartInformation?.updatedShipmentGroupsByBrand?.get(brandData.brandToken)
                val justReachedMinimum = updatedShipmentGroup?.justReachedMinimum
                    ?: brandCartsByBrandToken[brandData.brandToken.id]?.let { brandCart ->
                        ReachedMinimumCalculator.calculateJustReachedMinimum(brandCart, brandData.amountAdded)
                    }
                brandData.toUpdatedBrandData().copy(
                    justReachedMinimum = justReachedMinimum,
                    insiderInformationMessage = cartInformation?.nuxToastMessagesByBrand?.get(brandData.brandToken),
                    updatedShipmentGroup = updatedShipmentGroup?.shipmentGroup,
                )
            },
        )
        shipmentUpdateEventsLogger.logCartShipmentUpdateEvents(
            updateResult = updateCartResult,
            response = response,
            featuredShipmentKeysByBrand = cartInformation?.updatedShipmentGroupsByBrand.orEmpty()
                .mapValues { (_, group) -> group.featuredShipmentKeys },
        )
        return response
    }

    private fun UpdateCartResultAndLoggingData.BrandData.toUpdatedBrandData(): UpdateCartResponseV2.UpdatedBrandData {
        return UpdateCartResponseV2.UpdatedBrandData(
            brandToken = brandToken.id,
            amountAdded = amountAdded,
            updatedCartItemTokens = updatedCartItems.map { it.id },
        )
    }

    private enum class ResponseSource {
        CART_FETCHER,
        CART_FETCHER_WITH_SHADOW_COMPARISON,
        RESPONSE_GRAPH,
    }
}
