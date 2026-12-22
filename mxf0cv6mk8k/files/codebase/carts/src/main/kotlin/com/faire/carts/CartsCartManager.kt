package com.faire.carts

import com.faire.address.Country
import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.api.ApiException.Companion.serverError
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductData
import com.faire.brand.promos.totalPromoPrice
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.issues.CartItemIssuesService
import com.faire.carts.issues.auto_resolution.AutoResolutionEngine
import com.faire.carts.metrics.CartUpdatePreloadedInputsMetric
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCart
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbItemCustomization
import com.faire.carts.persistence.DbItemCustomizationFactory
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.CartProductTesterPriceProvider
import com.faire.carts.producers.BrandFulfilledByFaireStatusProducer
import com.faire.carts.producers.CartUpdateBrandTokens
import com.faire.carts.producers.CartUpdateBrandTokensProducer
import com.faire.carts.producers.CartUpdateCustomizationData
import com.faire.carts.producers.CartUpdateCustomizationDataProducer
import com.faire.carts.producers.CartUpdatePlatformRestrictionsProducer
import com.faire.carts.producers.CartUpdatePreloadedInputs
import com.faire.carts.producers.CartUpdatePreorderRestrictionsProducer
import com.faire.carts.producers.CartUpdatePrepackDataProducer
import com.faire.carts.producers.CartUpdatePrepackRatiosProducer
import com.faire.carts.producers.CartUpdateProductData
import com.faire.carts.producers.CartUpdateProductDataProducer
import com.faire.carts.producers.CartUpdateRequiredCustomizationsProducer
import com.faire.carts.repositories.toProductOptionForPriceProvider
import com.faire.carts.update.BrandCartDataCalculator
import com.faire.carts.update.CartItemShipmentKeyResolver
import com.faire.carts.update.toBrandCartDataCalculatorCartItem
import com.faire.carts.update.toBrandCartState
import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartReviewService
import com.faire.carts.v2.CartsBrandCartReviewService
import com.faire.carts.v2.ForCartsDataLoaders
import com.faire.carts.v2.MarkBrandCartEligibleForInsiderJob
import com.faire.carts.validators.ImageCustomizationOwnershipResolver
import com.faire.carts.validators.OpenSizingCartItemGrouping
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.EventPublisher
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.metrics.BooleanMetricLabel
import com.faire.metrics.MetricLabel
import com.faire.metrics.MetricsClient
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.monitoring.CoreMetricLabel
import com.faire.orders.scheduled_orders.ScheduledOrdersCriteriaChecker
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.ComputeExpectedAddToCartAmountRequest.AddToCartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.retailers.ApparelRetailerChecker
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_UPSELL_SHIPPING_COST_ESTIMATION_EXPERIMENT_250423
import com.faire.settings.Settings
import com.faire.shipments.CalculateCartShippingEstimateEvent
import com.google.common.net.HttpHeaders
import datadog.trace.api.Trace
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.util.concurrent.Callable
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

private val logger = Logger.getLogger(ProductArea.CART)

@Suppress("LargeClass")
@Singleton
internal class CartsCartManager @Inject constructor(
    private val clock: Clock,
    private val sessionDataProvider: SessionDataProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val cartItemPriceProvider: CartItemPriceProvider,
    private val dbItemCustomizationFactory: DbItemCustomizationFactory,
    private val dbCartItemFactory: DbCartItem.Factory,
    private val dbBrandCartFactory: DbBrandCart.Factory,
    private val scheduledOrdersCriteriaChecker: ScheduledOrdersCriteriaChecker,
    private val jobPublisher: JobPublisher,
    private val metricsClient: MetricsClient,
    private val apparelRetailerChecker: ApparelRetailerChecker,
    private val tracer: Tracer,
    private val stringTranslator: StringTranslator,
    private val cartItemIssuesService: CartItemIssuesService,
    private val moneyChanger: MoneyChanger,
    private val brandCartDataCalculator: BrandCartDataCalculator,
    private val eventPublisher: EventPublisher,
    private val settings: Settings,
    private val cartProductLoader: CartProductLoader,
    private val productTesterPriceProvider: CartProductTesterPriceProvider,
    private val brandProductPromoPriceCalculatorFactory: BrandProductPromoPriceCalculator.Factory,
    private val brandInvoiceCartChecker: BrandInvoiceCartChecker,
    private val brandCartReviewService: CartsBrandCartReviewService,
    private val cartReviewService: CartReviewService,
    private val cartUpdatePlatformRestrictionsProducer: CartUpdatePlatformRestrictionsProducer,
    private val cartUpdatePreorderRestrictionsProducer: CartUpdatePreorderRestrictionsProducer,
    private val cartUpdatePrepackDataProducer: CartUpdatePrepackDataProducer,
    private val cartUpdatePrepackRatiosProducer: CartUpdatePrepackRatiosProducer,
    private val cartUpdateRequiredCustomizationsProducer: CartUpdateRequiredCustomizationsProducer,
    private val cartUpdateBrandTokensProducer: CartUpdateBrandTokensProducer,
    private val brandFulfilledByFaireStatusProducer: BrandFulfilledByFaireStatusProducer,
    private val updateCartValidator: UpdateCartValidator,
    private val imageCustomizationOwnershipResolver: ImageCustomizationOwnershipResolver,
    @ForCartsDataLoaders private val executorService: ExecutorService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val autoResolutionEngine: AutoResolutionEngine,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val groupedCartItemSelectionCalculator: GroupedCartItemSelectionCalculator,
    private val cartItemShipmentKeyResolver: CartItemShipmentKeyResolver,
    private val cartUpdateProductDataProducer: CartUpdateProductDataProducer,
    private val cartUpdateCustomizationDataProducer: CartUpdateCustomizationDataProducer,
    private val cartUpdateContextResolver: CartUpdateContextResolver,
) {
    @Trace
    @Suppress("LongMethod")
    fun updateCart(
        session: WriteSession,
        dbCart: DbCart,
        requestedShipDates: Map<Token<BRAND>, Long>,
        cartItemsToModify: List<UpdateRequestCartItem>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
        forceUpdate: Boolean,
        refreshCartAfterUpdate: Boolean,
        displayCurrency: CurrencyUnit,
        isForBrandInvoice: Boolean,
        prefetchedImageOwners: Map<Token<IMAGE>, Token<USER>>,
        updatingUserToken: UpdatingUserToken? = null,
        refreshAnswerFingerprintsOnReAdd: Boolean = false,
        preloadedInputs: CartUpdatePreloadedInputs? = null,
        refreshIssuesInTransaction: Boolean = true,
        onInputsLoaded: () -> Unit,
    ): CartUpdateWriteResult {
        val resolvedUpdatingUserToken =
            updatingUserToken ?: cartUpdateContextResolver.resolveUpdatingUserToken(isForBrandInvoice)
        val updateContext = cartUpdateContextResolver.resolveContext(
            session = session,
            dbCart = dbCart,
            isForBrandInvoice = isForBrandInvoice,
            updatingUserToken = resolvedUpdatingUserToken,
        )
        val cartRetailer = updateContext.cartRetailer
        val changedInput = preloadedInputs?.findChangedInput(
            context = updateContext,
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = requestedShipDates,
        )
        val preloaded = preloadedInputs?.takeIf { changedInput == null }
        if (preloadedInputs != null) {
            CartUpdatePreloadedInputsMetric.record(changedInput)
        }
        if (changedInput != null) {
            logger.info(
                "Cart changed after its update inputs were preloaded ($changedInput); reloading them for cart " +
                    "${dbCart.token}",
            )
        }
        val futureProductData = preloaded?.let { CompletableFuture.completedFuture(it.productData) }
            ?: asyncLoadProducts(cartItemsToModify, localeKeyProvider.get())
        val futureCustomizationData = preloaded?.let { CompletableFuture.completedFuture(it.customizationData) }
            ?: asyncLoadCustomizations(cartItemsToModify)

        val productOptionTokens = cartItemsToModify.mapToSet { it.productOptionToken }
        val cartItemsFromProductOptions = CartQueries.getCartItemsByProductOptions(session, dbCart, productOptionTokens)
        val existingItemsByOptionToken = cartItemsFromProductOptions.associateBy { it.uniqueCustomizationKey }
        val existingPositiveQuantityItemKeys =
            existingItemsByOptionToken.filterValues { it.hasPositiveQuantity }.keys

        val productData = futureProductData.get()
        val prepackData = preloaded?.prepackData
            ?: cartUpdatePrepackDataProducer.produces(updateContext, cartItemsToModify, productData)
        val productOptionTokenToProductOption = productData.productOptionTokenToProductOption
        val productTokenToProduct = productData.productTokenToProduct

        val cartUpdateBrandTokens = preloaded?.brandTokens ?: cartUpdateBrandTokensProducer.produces(
            productData = productData,
            requestedShipDates = requestedShipDates,
            brandCartsToModify = brandCartsToModify,
        )
        val brandTokens = cartUpdateBrandTokens.brandTokens

        // retrieve dbBrandCarts for each brandCartToModify and dbBrandCarts related to every cartItem
        val preExistingDbBrandCarts = CartQueries
            .getBrandCarts(
                session = session,
                cartToken = dbCart.token,
                brandTokens = brandTokens,
            )
            .associateBy { it.brandToken }
        val isBrandAuthoredUpdate =
            !resolvedUpdatingUserToken.isRetailer && (isForBrandInvoice || dbCart.isForPurchaseOrder)
        if (isBrandAuthoredUpdate && isForBrandInvoice) {
            requireBrandsAlreadyOnCart(
                productOptionTokenToProductOption.values.mapToSet { it.brandToken },
                preExistingDbBrandCarts.keys,
            )
        }
        val fulfilledByFaireStatuses = preloaded?.fulfilledByFaireStatuses
            ?: brandFulfilledByFaireStatusProducer.produces(cartUpdateBrandTokens)
        val brandTokenToFbfStatusMap = fulfilledByFaireStatuses.statusByBrandToken
        // Check global FBF setting
        if (cartRetailer != null &&
            faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
                retailerToken = cartRetailer.token,
            )
        ) {
            for (dbBrandCart in preExistingDbBrandCarts.values) {
                dbBrandCart.fulfilledByFaireBenefitsType = brandTokenToFbfStatusMap[dbBrandCart.brandToken]?.let { status ->
                    faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(status)
                }
            }
        }

        val existingDbCartItems = CartQueries
            .findAllItemsWithPositiveQuantityForBrands(session, dbCart.token, brandTokens)
            .toMutableSet()

        val dbCartItemByUpdatingItem = cartItemsToModify.associateWith { updatingCartItem ->
            findExistingCartItem(session, updatingCartItem, existingItemsByOptionToken)
        }

        // Ensure the `selected` and `savedForLater` state of any newly added or re-added cart items that are part of a
        // group remains consistent with the rest of the group
        val reAddingItems = cartItemsToModify.filter { updatingCartItem ->
            val dbCartItem = dbCartItemByUpdatingItem.getValue(updatingCartItem)
            dbCartItem != null && isReAdd(session, dbCartItem, updatingCartItem)
        }
        val addingNewItems = cartItemsToModify.filter { updatingCartItem ->
            dbCartItemByUpdatingItem.getValue(updatingCartItem) == null && updatingCartItem.quantity > 0
        }
        val groupSiblingsByItem = fetchCartItemGroupSiblings(
            session = session,
            cartToken = dbCart.token,
            items = reAddingItems + addingNewItems,
            productOptionTokenToProductOptions = productOptionTokenToProductOption,
            productTokenToProducts = productTokenToProduct,
        )
        val groupSelectionByItem = groupSiblingsByItem.mapValues { it.value.firstOrNull()?.selected ?: true }
        val itemsInheritingSavedForLater = groupSiblingsByItem
            .filter { (item, siblings) ->
                item.productCollectionToken == null && siblings.isNotEmpty() && siblings.all(DbCartItem::savedForLater)
            }
            .keys

        val initialBrandSnapshots = brandCartDataCalculator.computeInitialSnapshots(
            brandCarts = preExistingDbBrandCarts.mapValues { (_, db) -> db.toBrandCartState() },
            cartItems = existingDbCartItems.map(DbCartItem::toBrandCartDataCalculatorCartItem),
            displayCurrency = displayCurrency,
        )

        val initialBrandsInCart = existingDbCartItems.mapToSet { it.brandToken }

        val span = tracer.activeSpan()
        span?.setTag(LogMetadataKeys.CART_ITEMS_COUNT, existingDbCartItems.size)
        span?.setTag(LogMetadataKeys.CART_ITEMS_CHANGED_COUNT, cartItemsToModify.size)

        if (preloaded == null) {
            cartUpdatePlatformRestrictionsProducer.produces(updateContext, cartItemsToModify, productData)
        }

        if (!isForBrandInvoice && !dbCart.isForPurchaseOrder) {
            updateCartValidator.verifyPerStyleMinOrderQuantity(
                session = session,
                dbCartItems = existingDbCartItems,
                cartItems = cartItemsToModify,
                productOptionTokenToProductOptions = productOptionTokenToProductOption,
                productTokenToProducts = productTokenToProduct,
            )

            updateCartValidator.verifyOpenSizingSavedForLaterConsistency(
                session = session,
                dbCartItems = existingDbCartItems,
                cartItems = cartItemsToModify,
                inheritedSavedForLaterItems = itemsInheritingSavedForLater,
                productOptionTokenToProductOptions = productOptionTokenToProductOption,
                productTokenToProducts = productTokenToProduct,
            )
        }

        if (preloaded == null) {
            cartUpdatePreorderRestrictionsProducer.produces(updateContext, cartItemsToModify, productData)
            cartUpdatePrepackRatiosProducer.produces(updateContext, cartItemsToModify, productData, prepackData)
        }

        if (!isForBrandInvoice) {
            updateCartValidator.validateCustomizationTypesSupportedByClient(
                products = productTokenToProduct.values,
                cartItems = cartItemsToModify,
                productOptionTokenToProductOptions = productOptionTokenToProductOption,
                existingPositiveQuantityItemKeys = existingPositiveQuantityItemKeys,
            )
        }

        if (preloaded == null) {
            cartUpdateRequiredCustomizationsProducer.produces(updateContext, cartItemsToModify, productData)
        }

        updateCartValidator.validateImageCustomizationOwnership(
            products = productTokenToProduct.values,
            cartItems = cartItemsToModify,
            productOptionTokenToProductOptions = productOptionTokenToProductOption,
            customizationValuesValidated = !isForBrandInvoice,
            ownership = imageCustomizationOwnershipResolver.resolveOwnership(
                session = session,
                cartToken = dbCart.token,
                requestCustomizations = cartItemsToModify.flatMap { it.customizations },
                retailerToken = dbCart.retailerToken,
                brandTokens = if (isBrandAuthoredUpdate) {
                    preExistingDbBrandCarts.keys
                } else {
                    setOf()
                },
                ownerUserTokenByImageToken = prefetchedImageOwners,
            ),
        )

        updateCartValidator.verifyFreeDisplayInputs(
            session = session,
            existingDbCartItems = existingDbCartItems,
            cartItemsToModify = cartItemsToModify,
            productOptionTokenToProductOptions = productOptionTokenToProductOption,
            productTokenToProducts = productTokenToProduct,
        )

        val productCustomizations = futureCustomizationData.get().productCustomizations
        onInputsLoaded()

        val addingCartItemsByBrand = mutableMapOf<Token<BRAND>?, MutableList<UpdateRequestCartItem>>()
        val updatingCartItemsByBrand = mutableMapOf<Token<BRAND>, MutableList<UpdateRequestCartItem>>()

        val modifiedCartItemsAndLoggingData = mutableSetOf<CartItemAndLoggingData>()
        val previousCartItemStateByToken = mutableMapOf<Token<CART_ITEM>, PreviousCartItemState>()
        val editedExistingCartItems = mutableSetOf<DbCartItem>()

        for (updatingCartItem in cartItemsToModify) {
            val dbCartItem = dbCartItemByUpdatingItem.getValue(updatingCartItem)

            if (updatingCartItem.quantity < 0) {
                logger.error("Submitted cart update with negative quantity? $updatingCartItem")
                continue
            }

            if (dbCartItem == null) {
                if (updatingCartItem.quantity > 0) {
                    val productOption = productOptionTokenToProductOption.getValue(updatingCartItem.productOptionToken)
                    val product = productTokenToProduct[productOption.productToken]

                    if (product != null) {
                        updateCartValidator.validateProductIsNotDeleted(product, productOption)
                        updateCartValidator.validateProductIsAvailableToRetailers(
                            product,
                            productOption,
                            allowUnpublished = isForBrandInvoice,
                        )
                    }

                    addingCartItemsByBrand.getOrPut(productOption.brandToken) { mutableListOf() }.add(updatingCartItem)
                }
            } else {
                previousCartItemStateByToken.putIfAbsent(
                    dbCartItem.token,
                    PreviousCartItemState(quantity = dbCartItem.quantity, savedForLater = dbCartItem.savedForLater),
                )
                val isEdited = updateExistingCartItem(
                    session = session,
                    updatingCartItem = updatingCartItem,
                    dbCartItem = dbCartItem,
                    cartRetailer = cartRetailer,
                    productCustomizations = productCustomizations,
                    cartProduct = productTokenToProduct.getValue(dbCartItem.productToken),
                    forceUpdate = forceUpdate,
                    cartProductOption = productOptionTokenToProductOption.getValue(dbCartItem.productOptionToken),
                    resolvedSelectionOnReAdd = groupSelectionByItem[updatingCartItem] ?: true,
                    inheritSavedForLaterOnReAdd = updatingCartItem in itemsInheritingSavedForLater,
                    refreshAnswerFingerprintsOnReAdd = refreshAnswerFingerprintsOnReAdd,
                )
                if (isEdited) {
                    editedExistingCartItems.add(dbCartItem)
                }
                modifiedCartItemsAndLoggingData.add(CartItemAndLoggingData(dbCartItem, updatingCartItem.loggingData))
            }

            val brandToken = dbCartItem?.brandToken
                ?: updatingCartItem.brandToken
                ?: productOptionTokenToProductOption.getValue(updatingCartItem.productOptionToken).brandToken
            if (updatingCartItem.quantity > 0) {
                updatingCartItemsByBrand.getOrPut(brandToken) { mutableListOf() }.add(updatingCartItem)
            }
        }

        val addingCartItems = addingCartItemsByBrand.flatMap { it.value }
        val createdCartItems = createCartItems(
            session = session,
            addingItems = addingCartItems,
            existingCartItemsSnapshot = cartItemsFromProductOptions,
            dbCart = dbCart,
            dbBrandCartsByBrandToken = preExistingDbBrandCarts,
            addingProductsData = productData,
            productCustomizationMap = productCustomizations,
            cartRetailer = cartRetailer,
            brandTokenToFbfStatusMap = brandTokenToFbfStatusMap,
            // Computed together with the re-add case above so both only need one query for group siblings.
            newItemSelectionByItem = groupSelectionByItem,
            newItemsInheritingSavedForLater = itemsInheritingSavedForLater,
        )
        val addedCartItems = createdCartItems.cartItemsAndLoggingData
        val updatedBrandCarts = createdCartItems.brandToBrandCarts

        modifiedCartItemsAndLoggingData.addAll(addedCartItems)

        val updatedCartItems = modifiedCartItemsAndLoggingData.mapToSet { it.dbCartItem }
        if (resolvedUpdatingUserToken.isRetailerInitiatedEdit) {
            val now = clock.currentDateTime()
            for (dbCartItem in editedExistingCartItems + addedCartItems.map { it.dbCartItem }) {
                dbCartItem.lastModifiedByRetailerAt = now
            }
        }
        val allCartItems = existingDbCartItems + updatedCartItems

        updateCartValidator.verifyPrepackCurrenciesMatch(session, updatedCartItems)

        if (modifiedCartItemsAndLoggingData.isNotEmpty() && cartRetailer != null) {
            updateBrandCartsEligibleForInsider(
                cartToken = dbCart.token,
                brandTokens = modifiedCartItemsAndLoggingData.mapToSet { it.dbCartItem.brandToken },
                cartRetailer = cartRetailer,
            )
        }

        val brandsWithBrandCartLevelUpdates = if (brandCartsToModify.isNotEmpty()) {
            if (requestedShipDates.isNotEmpty()) {
                throw badRequest("Cannot update requestedShipDates through cart and brandCart at the same time.")
            }

            updateBrandCarts(
                session = session,
                dbCart = dbCart,
                dbCartItems = allCartItems,
                dbBrandCartsByBrandToken = updatedBrandCarts,
                brandCartsToModify = brandCartsToModify,
                brandsWithItemUpdates = addingCartItemsByBrand.keysWithNonEmptyValues() + updatingCartItemsByBrand.keysWithNonEmptyValues(),
            )
        } else {
            // Only do this if we are not updating shipDates through brandCarts
            // These functions update related brandCarts if they exist and useBrandCarts is enabled
            updateRequestedShipDatesForCart(
                session = session,
                dbCart = dbCart,
                dbCartItems = allCartItems,
                requestedShipDates = requestedShipDates,
                dbBrandCartsByBrandToken = updatedBrandCarts,
            )
        }
        updateCartValidator.verifyFreeDisplaysPostUpdate(
            session = session,
            dbCartItems = allCartItems,
            dbModifiedCartItems = updatedCartItems,
            cartRetailer = cartRetailer,
        )

        session.update(dbCart)
        session.flush()

        maybeUpdateShippingCostEstimations(dbCart.token, brandTokens)

        if (refreshCartAfterUpdate) {
            session.refresh(dbCart)
        }

        metricsClient.increaseCounter(
            identifier = LogMetadataKeys.CART_ITEMS_ADDED_TO_CART_COUNT,
            labels = getRetailerMetricsLabels(cartRetailer),
            value = addingCartItems.size,
        )

        val modifiedCartItemsWithIssues = if (cartRetailer != null) {
            modifiedCartItemsAndLoggingData.map { it.dbCartItem }
        } else {
            listOf()
        }
        if (modifiedCartItemsWithIssues.isNotEmpty()) {
            if (refreshIssuesInTransaction) {
                cartItemIssuesService.forceRefreshIssuesForCartItems(
                    session = session,
                    cartItems = modifiedCartItemsWithIssues.map { it.toCartItemForCartItemIssuesService() },
                )
            } else {
                cartItemIssuesService.deletePendingIssuesForCartItems(
                    session = session,
                    cartItemTokens = modifiedCartItemsWithIssues.map { it.token },
                )
            }
        }

        val brandsInCart = allCartItems.asSequence().filter { it.hasPositiveQuantity }.mapToSet { it.brandToken }
        val updatedBrands = updatedCartItems.mapToSet { it.brandToken } + brandsWithBrandCartLevelUpdates
        val updatedBrandsInCart = brandsInCart.intersect(updatedBrands)
        // Brand-cart-level updates (e.g., save-for-later) must be included in the response even when
        // the brand has no items with positive quantity, so that the client reports the correct count.
        // Kept separate from updatedBrandsInCart to avoid publishing spurious CartBrandUpdatesEvent ADDs.
        val updatedBrandsForResponse = updatedBrandsInCart + brandsWithBrandCartLevelUpdates

        val updatedCartItemsData = modifiedCartItemsAndLoggingData.mapToSet { item ->
            val previousState = previousCartItemStateByToken[item.dbCartItem.token]
            UpdateCartResultAndLoggingData.UpdatedCartItemData(
                cartItemToken = item.dbCartItem.token,
                brandToken = item.dbCartItem.brandToken,
                productToken = item.dbCartItem.productToken,
                productOptionToken = item.dbCartItem.productOptionToken,
                quantityInCart = item.dbCartItem.quantity,
                previousQuantityInCart = previousState?.quantity ?: 0L,
                savedForLater = item.dbCartItem.savedForLater,
                previousSavedForLater = previousState?.savedForLater ?: false,
                totalPrice = item.dbCartItem.toCartItemForTotalPriceConversion(),
                loggingData = item.loggingData,
            )
        }

        val keepsStartedPreorderWindows = cartRetailer != null &&
            settings.get(cartRetailer.token, ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103)
        val shipmentKeyByCartItem = updatedCartItems.associate { dbCartItem ->
            dbCartItem.token to cartItemShipmentKeyResolver.resolve(
                isPreorder = dbCartItem.productOption.isPreorder(),
                expectedShipDate = dbCartItem.productOption.expectedShipDate,
                expectedShipWindowDays = dbCartItem.productOption.expectedShipWindowDays,
                keepsStartedPreorderWindows = keepsStartedPreorderWindows,
            )
        }
        val updatedBrandData = brandCartDataCalculator.buildUpdatedBrandData(
            updatedBrandTokens = updatedBrandsForResponse,
            brandCarts = updatedBrandCarts.mapValues { (_, db) -> db.toBrandCartState() },
            initialSnapshots = initialBrandSnapshots,
            allCartItems = allCartItems.map(DbCartItem::toBrandCartDataCalculatorCartItem),
            updatedCartItemTokensByBrand = updatedCartItemsData
                .groupBy { it.brandToken }
                .mapValues { (_, items) -> items.mapToSet { it.cartItemToken } },
            shipmentKeyByCartItem = shipmentKeyByCartItem,
            displayCurrency = displayCurrency,
        )

        val isMainRetailerCart = cartRetailer != null && cartRetailer.cartToken == dbCart.token
        if (initialBrandsInCart != updatedBrandsInCart && isMainRetailerCart) {
            val unchangedBrands = initialBrandsInCart.intersect(updatedBrandsInCart)
            val brandUpdates = (initialBrandsInCart + updatedBrandsInCart).asSequence()
                .filter { it !in unchangedBrands }
                .associateWith { brandToken ->
                    if (brandToken in updatedBrandsInCart) {
                        CartBrandUpdatesEvent.UpdateType.ADD
                    } else {
                        CartBrandUpdatesEvent.UpdateType.REMOVE
                    }
                }
                .toMap()

            eventPublisher.publish(
                CartBrandUpdatesEvent(
                    cartToken = dbCart.token,
                    // We can include the version safely because we've flushed the session immediately before.
                    cartVersion = dbCart.version,
                    retailerToken = cartRetailer.token,
                    brandUpdates = brandUpdates,
                ),
            )
        }

        // Ensure that the user who affected this change is part of a retailer
        // as opposed to a brand user who sent the retailer in invoice
        if (resolvedUpdatingUserToken.isRetailer && resolvedUpdatingUserToken.userToken != null) {
            eventPublisher.publish(
                AddCollaboratorToBrandCartsEvent(
                    userToken = resolvedUpdatingUserToken.userToken,
                    brandCartTokens = updatedBrandCarts.values.map { it.token },
                ),
            )
        }

        val savedForLaterBrandCartTokens by lazy {
            updatedBrandCarts.values
                .asSequence()
                .filter { it.state == BrandCart.State.SAVED_FOR_LATER }
                .map { it.token }
                .toList()
        }

        if (cartRetailer != null && savedForLaterBrandCartTokens.isNotEmpty()) {
            brandCartReviewService.cancelBrandCartReviewRequests(
                retailerToken = cartRetailer.token,
                brandCartTokens = savedForLaterBrandCartTokens,
                cancellationReason = BrandCartReviewCancellationReason.BRAND_CART_SAVED_FOR_LATER,
            )
        }

        if (updatedBrandCarts.values.any { it.hasFulfilledByFaireBenefits }) {
            cartReviewService.cancelReviewForSavedForLaterCarts(
                session = session,
                cartToken = dbCart.token,
            )
        }

        for (brandCart in preExistingDbBrandCarts.values) {
            brandCart.lastUpdatedByRetailerAt = clock.currentDateTime()
            session.update(brandCart)
        }

        return CartUpdateWriteResult(
            resultAndLoggingData = UpdateCartResultAndLoggingData(
                brandData = updatedBrandData,
                cartItemsData = updatedCartItemsData,
            ),
            cartItemTokensToRefreshByBrandCart = modifiedCartItemsWithIssues
                .groupBy({ it.brandCartToken }, { it.token })
                .mapValues { (_, cartItemTokens) -> cartItemTokens.toSet() },
        )
    }

    private fun updateBrandCarts(
        session: WriteSession,
        dbCart: DbCart,
        dbCartItems: Set<DbCartItem>,
        dbBrandCartsByBrandToken: Map<Token<BRAND>, DbBrandCart>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
        brandsWithItemUpdates: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        val brandWithUpdatedSavedForLater = updateBrandCartsSavedForLater(
            session = session,
            dbBrandCartsByBrandToken = dbBrandCartsByBrandToken,
            brandCartsToModify = brandCartsToModify,
            brandsWithItemUpdates = brandsWithItemUpdates,
        )

        val brandWithUpdatedRequestedShipDates = updateBrandCartsRequestedShipDates(
            session = session,
            dbCart = dbCart,
            dbCartItems = dbCartItems,
            dbBrandCartsByBrandToken = dbBrandCartsByBrandToken,
            brandCartsToModify = brandCartsToModify,
        )

        for (dbBrandCart in dbBrandCartsByBrandToken.values) {
            session.update(dbBrandCart)
        }

        return brandWithUpdatedSavedForLater + brandWithUpdatedRequestedShipDates
    }

    private fun updateBrandCartsEligibleForInsider(
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
        cartRetailer: CartRetailer,
    ) {
        val insiderFreeShippingCheckerRetailer = cartRetailer.toInsiderFreeShippingCheckerRetailer()

        jobPublisher.publish(
            MarkBrandCartEligibleForInsiderJob(
                brandTokens = brandTokens,
                retailer = insiderFreeShippingCheckerRetailer,
                cartToken = cartToken,
            ),
        )
    }

    private fun updateBrandCartsSavedForLater(
        session: WriteSession,
        dbBrandCartsByBrandToken: Map<Token<BRAND>, DbBrandCart>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
        brandsWithItemUpdates: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        val updatedBrands = mutableSetOf<Token<BRAND>>()
        for (brandCartUpdate in brandCartsToModify) {
            // If any cartItems have been modified, move brand out of savedForLater
            val newSavedForLaterState = if (brandCartUpdate.savedForLater == null && brandCartUpdate.brandToken in brandsWithItemUpdates) {
                false
            } else {
                brandCartUpdate.savedForLater
            }
            // Update Saved for Later
            if (newSavedForLaterState != null) {
                val dbBrandCart = dbBrandCartsByBrandToken[brandCartUpdate.brandToken]
                    ?: throw notFound(message = "BrandCart for ${brandCartUpdate.brandToken} not found.")
                val savedForLaterWasUpdated = dbBrandCart.updateState(newSavedForLaterState)
                if (savedForLaterWasUpdated) {
                    updatedBrands.add(dbBrandCart.brandToken)
                }
            }
        }
        return updatedBrands
    }

    private fun updateBrandCartsRequestedShipDates(
        session: WriteSession,
        dbCart: DbCart,
        dbCartItems: Set<DbCartItem>,
        dbBrandCartsByBrandToken: Map<Token<BRAND>, DbBrandCart>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
    ): Set<Token<BRAND>> {
        val updatedBrands = mutableSetOf<Token<BRAND>>()
        val brandTokensWithAtsItems = dbCartItems.filter { it.shippingRequestable }.map { it.brandToken }

        for (brandCartUpdate in brandCartsToModify) {
            if (brandCartUpdate.requestedShipDate != null) {
                val dbBrandCart = dbBrandCartsByBrandToken[brandCartUpdate.brandToken]
                    ?: throw notFound(message = "BrandCart for ${brandCartUpdate.brandToken} not found.")
                val brandHasAtsItems = dbBrandCart.brandToken in brandTokensWithAtsItems
                // Always allowed to remove requested shipdate(0L), and savedForLater check is in called function
                if (!brandHasAtsItems && brandCartUpdate.requestedShipDate != 0L) {
                    throw badRequest(
                        "Cannot request ship date for brandCart ${dbBrandCart.token} for brand" +
                            " ${dbBrandCart.brandToken} as it has no ATS(available to ship) items.",
                    )
                }
                updateBrandCartRequestedShipDate(
                    session = session,
                    dbBrandCart = dbBrandCart,
                    requestedShipDate = brandCartUpdate.requestedShipDate!!,
                    dbCart = dbCart,
                )
                session.update(dbBrandCart)
                updatedBrands.add(dbBrandCart.brandToken)
            }
        }

        return updatedBrands
    }

    private fun getRetailerMetricsLabels(cartRetailer: CartRetailer?): List<MetricLabel> {
        if (cartRetailer == null) return listOf()

        return listOf(
            CoreMetricLabel.labelForRetailerCountry(cartRetailer.country),
            BooleanMetricLabel("is_apparel", apparelRetailerChecker.isApparelRetailer(cartRetailer.token)),
            BooleanMetricLabel("has_ordered", cartRetailer.firstOrderAt != null),
        )
    }

    private fun updateExistingCartItem(
        session: WriteSession,
        updatingCartItem: UpdateRequestCartItem,
        dbCartItem: DbCartItem,
        cartRetailer: CartRetailer?,
        productCustomizations: Map<Token<PRODUCT_CUSTOMIZATION>, CartProductCustomization>,
        cartProduct: CartProductForCartUpdate,
        forceUpdate: Boolean,
        cartProductOption: CartProductOptionForCartUpdate,
        resolvedSelectionOnReAdd: Boolean,
        inheritSavedForLaterOnReAdd: Boolean,
        refreshAnswerFingerprintsOnReAdd: Boolean,
    ): Boolean {
        val includeCustomizations = updatingCartItem.customizations.isNotEmpty()
        val previousEditableState = dbCartItem.toRetailerEditableState(includeCustomizations)
        val isReAdd = isReAdd(session, dbCartItem, updatingCartItem)
        if ((updatingCartItem.quantity != dbCartItem.quantity) || forceUpdate) {
            if (isReAdd) {
                handleReAddToCart(session, dbCartItem)
                dbCartItem.selected = resolvedSelectionOnReAdd
                if (updatingCartItem.savedForLater == null) {
                    dbCartItem.savedForLater = inheritSavedForLaterOnReAdd
                }
            }

            dbCartItem.updateQuantity(updatingCartItem.quantity)

            if (dbCartItem.quantity > 0) {
                val price = cartItemPriceProvider.getPrice(
                    productOption = cartProductOption.toProductOptionForPriceProvider(),
                    productCustomizations = updatingCartItem.customizations.mapNotNull {
                        productCustomizations[it.productCustomizationToken!!.toToken()]
                    },
                    retailerCountry = cartRetailer?.country,
                )
                dbCartItem.setPrice(price = price.wholesalePrice!!, retailPrice = price.retailPrice!!)
            }
        }

        // TODO(FD-331850): After ENABLE_ITEM_LEVEL_SAVED_FOR_LATER is fully rolled out,
        //  require savedForLater on all update requests and remove this conditional.
        if (updatingCartItem.savedForLater != null) {
            if (dbCartItem.savedForLater && !updatingCartItem.savedForLater!!) {
                dbCartItem.addedToCartAt = clock.currentDateTime()
                dbCartItem.brandCart.onItemMovedOutOfSavedForLater(dbCartItem)
            }
            dbCartItem.savedForLater = updatingCartItem.savedForLater!!
        }

        if (updatingCartItem.includesTester != null) {
            checkAndUpdateTesterPriceForItem(
                session = session,
                updatingCartItem = updatingCartItem,
                dbCartItem = dbCartItem,
                cartRetailer = cartRetailer,
                cartProduct = cartProduct,
                cartProductOption = cartProductOption,
            )
        }
        if (updatingCartItem.quantity == 0L) {
            dbCartItem.setIncludesTesterAndPrice(includesTester = false, testerPriceCents = null)
            dbCartItem.savedForLater = false
            dbCartItem.selected = true
            autoResolutionEngine.markAutoResolutionRecordAsDeleted(dbCartItem.brandCartToken, dbCartItem.token)
        }
        for (customization in updatingCartItem.customizations) {
            val productCustomizationToken = customization.productCustomizationToken!!.toToken<PRODUCT_CUSTOMIZATION>()
            val dbItemCustomization = dbItemCustomizationFactory.createOrUpdate(
                session,
                token = Token.generate(),
                dbCartItem = dbCartItem,
                productCustomization = productCustomizations.getValue(productCustomizationToken),
                itemCustomization = customization,
                refreshContentHash = isReAdd && refreshAnswerFingerprintsOnReAdd,
            )
            dbCartItem.customizations.add(dbItemCustomization)
        }

        session.update(dbCartItem)
        return previousEditableState != dbCartItem.toRetailerEditableState(includeCustomizations)
    }

    private fun handleReAddToCart(session: ReadSession, dbCartItem: DbCartItem) {
        dbCartItem.addedToCartAt = clock.currentDateTime()

        autoResolutionEngine.markAutoResolutionRecordAsDeleted(dbCartItem.brandCartToken, dbCartItem.token)
    }

    private fun checkAndUpdateTesterPriceForItem(
        session: ReadSession,
        updatingCartItem: UpdateRequestCartItem,
        dbCartItem: DbCartItem,
        cartRetailer: CartRetailer?,
        cartProduct: CartProductForCartUpdate,
        cartProductOption: CartProductOptionForCartUpdate,
    ) {
        if (updatingCartItem.includesTester!! && !cartProductOption.hasTesters) {
            logger.warn("Tried to update cart item with tester for product option without testers $updatingCartItem")
        }

        val includeTester = updatingCartItem.includesTester!! && cartProductOption.hasTesters
        val testerPrice = if (includeTester) {
            getTesterPriceInRetailerCurrency(
                country = cartRetailer?.country,
                currency = cartRetailer?.currencyUnit,
                cartProduct = cartProduct,
            )
        } else {
            null
        }

        dbCartItem.setIncludesTesterAndPrice(includeTester, testerPrice?.amountCents)
    }

    private fun getTesterPriceInRetailerCurrency(
        country: Country?,
        currency: CurrencyUnit?,
        cartProduct: CartProductForCartUpdate,
    ): FaireMoney? {
        val retailerCurrency = currency ?: CurrencyUnit.USD
        val price = productTesterPriceProvider.get(
            brandToken = cartProduct.brandToken,
            testerPrices = cartProduct.testerPrices,
            retailerCountry = country,
        )

        return price?.let { moneyChanger.convert(it, retailerCurrency) }
    }

    private fun flattenPrepackItemsToProductOptionItems(
        prepackItems: List<AddToCartItem>,
    ): List<AddToCartItem> {
        val cartProductCollectionMap = cartProductLoader.loadCartProductCollections(
            productCollectionTokens = prepackItems.map { it.productCollectionToken!!.toToken() },
        )

        return prepackItems.flatMap { prepackItem ->
            val productCollection = cartProductCollectionMap.getValue(prepackItem.productCollectionToken!!.toToken())
            productCollection.activeItems.map { activeItem ->
                prepackItem.copy(
                    productOptionToken = activeItem.productOptionToken!!.id,
                    productCollectionToken = prepackItem.productCollectionToken,
                    quantity = prepackItem.quantity!! * activeItem.quantity,
                )
            }
        }
    }

    fun calculateAddToCartItemWithPrices(
        retailerCountry: Country,
        retailerCurrency: CurrencyUnit,
        requestItems: List<AddToCartItem>,
    ): Map<AddToCartItem, FaireMoney> {
        val localeKey = localeKeyProvider.get()
        val (prepackItems, productOptionItems) = requestItems.partition { it.productCollectionToken != null }

        val items = productOptionItems + flattenPrepackItemsToProductOptionItems(prepackItems)
        val cartProductOptionMap = cartProductLoader.loadCartProductOptionsForUpdate(
            productOptionTokens = items.map { it.productOptionToken!!.toToken() },
            localeKey = localeKey,
        )
        val cartProductMap = cartProductLoader.loadCartProductsForUpdate(
            productTokens = cartProductOptionMap.map { it.value.productToken },
            localeKey = localeKey,
        )

        val updateRequestCartItems = items.map { item ->
            UpdateRequestCartItem(
                productOptionToken = item.productOptionToken!!.toToken(),
                productCollectionToken = item.productCollectionToken?.toToken(),
                quantity = item.quantity!!,
                customizations = item.customizations,
                includesTester = item.includesTester,
            )
        }
        val productCustomizationMap = asyncLoadCustomizations(updateRequestCartItems).get().productCustomizations

        val productPromoPriceCalculator = brandProductPromoPriceCalculatorFactory.createForProducts(
            products = items.mapToSet { item ->
                item.toProductData(
                    cartProductOptionMap,
                    cartProductMap,
                    retailerCountry,
                    retailerCurrency,
                )
            },
            retailerToken = sessionDataProvider.get()?.retailerToken,
        )

        return items.associate { item ->
            val productOption = cartProductOptionMap.getValue(item.productOptionToken!!.toToken())
            val product = cartProductMap.getValue(productOption.productToken)
            updateCartValidator.validateProductIsAvailableToRetailers(product, productOption)
            val includesTester = (item.includesTester == true) && productOption.hasTesters

            val testerPrice = if (includesTester) {
                getTesterPriceInRetailerCurrency(
                    country = retailerCountry,
                    currency = retailerCurrency,
                    cartProduct = product,
                )
            } else {
                null
            } ?: FaireMoney(0, retailerCurrency.code)
            val itemQuantity = item.quantity!!

            val productCustomizations = item.customizations.mapNotNull { customization ->
                customization.productCustomizationToken?.let { productCustomizationToken ->
                    productCustomizationMap.getValue(productCustomizationToken.toToken())
                }
            }

            val cartItemPrice = cartItemPriceProvider.getPrice(
                productOption = productOption.toProductOptionForPriceProvider(),
                productCustomizations = productCustomizations,
                retailerCountry = retailerCountry,
            )
            val singleItemPrice = cartItemPrice.wholesalePrice!!
            val calculatedItemPromoPrice = productPromoPriceCalculator.calculateCartItemTotalPrices(
                productToken = product.token,
                itemPrice = singleItemPrice,
                quantity = itemQuantity,
                testerPrice = testerPrice,
                targetCurrency = retailerCurrency,
            )
            val totalItemPrice = calculatedItemPromoPrice?.totalPromoPrice()?.discountedItemPrice
                ?: moneyChanger.convertCartItemTotalPrice(
                    singleItemPrice = singleItemPrice,
                    quantity = itemQuantity,
                    testerPrice = testerPrice,
                    currency = retailerCurrency,
                )

            item to totalItemPrice
        }
    }

    fun createNewCartItems(
        session: WriteSession,
        cartToken: Token<CART>,
        addingItems: List<UpdateRequestCartItem>,
        prefetchedImageOwners: Map<Token<IMAGE>, Token<USER>>,
    ): List<Token<CART_ITEM>> {
        val futureCustomizationData = asyncLoadCustomizations(addingItems)

        val dbCart = CartQueries.findByToken(session, cartToken)
        val addingProductsData = cartUpdateProductDataProducer.produces(localeKeyProvider.get(), addingItems)
        val addingOptions = addingProductsData.productOptionTokenToProductOption
        val addingProducts = addingProductsData.productTokenToProduct

        val dbBrandCartsByBrandToken = CartQueries
            .getBrandCarts(
                session = session,
                cartToken = dbCart.token,
                brandCartTokens = listOf(),
                brandTokens = addingOptions.values.mapToSet { it.brandToken },
            )
            .associateBy { it.brandToken }

        val isBrandAuthoredUpdate = !cartUpdateContextResolver.resolveUpdatingUserToken(isForBrandInvoice = true).isRetailer
        if (isBrandAuthoredUpdate) {
            requireBrandsAlreadyOnCart(addingOptions.values.mapToSet { it.brandToken }, dbBrandCartsByBrandToken.keys)
        }
        updateCartValidator.validateImageCustomizationOwnership(
            products = addingProducts.values,
            cartItems = addingItems,
            productOptionTokenToProductOptions = addingOptions,
            customizationValuesValidated = false,
            ownership = imageCustomizationOwnershipResolver.resolveOwnership(
                session = session,
                cartToken = dbCart.token,
                requestCustomizations = addingItems.flatMap { it.customizations },
                retailerToken = dbCart.retailerToken,
                brandTokens = if (isBrandAuthoredUpdate) dbBrandCartsByBrandToken.keys else setOf(),
                ownerUserTokenByImageToken = prefetchedImageOwners,
            ),
        )

        val existingCartItems = CartItemQueries.getItemsByProductOptionToken(session, cartToken, addingOptions.keys)
        val brandTokenToFbfStatusMap = brandFulfilledByFaireStatusProducer
            .produces(CartUpdateBrandTokens(dbBrandCartsByBrandToken.keys))
            .statusByBrandToken
        val createdItems = createCartItems(
            session = session,
            addingItems = addingItems,
            existingCartItemsSnapshot = existingCartItems,
            dbCart = dbCart,
            dbBrandCartsByBrandToken = dbBrandCartsByBrandToken,
            addingProductsData = addingProductsData,
            productCustomizationMap = futureCustomizationData.get().productCustomizations,
            cartRetailer = dbCart.retailer?.toCartRetailer(),
            brandTokenToFbfStatusMap = brandTokenToFbfStatusMap,
            // This method is only used for brand invoice carts, which don't support item selection.
            newItemSelectionByItem = addingItems.associateWith { true },
            newItemsInheritingSavedForLater = setOf(),
        ).cartItemsAndLoggingData.map { it.dbCartItem }

        session.update(dbCart)
        session.refresh(dbCart)

        return createdItems.map { it.token }
    }

    fun addItemsToCart(
        session: WriteSession,
        cartToken: Token<CART>,
        addingItems: List<SimpleAddItem>,
    ) {
        val dbCart = CartQueries.findByToken(session, cartToken)
        val cartRetailer = dbCart.retailer?.toCartRetailer()
            ?: throw serverError("Cart $cartToken has no retailer")

        if (cartRetailer.cartToken != dbCart.token) {
            throw badRequest("Cannot add items to a cart that is not the main retailer cart")
        }

        val addingOptions = cartProductLoader
            .loadCartProductOptionsForUpdate(addingItems.map { it.productOptionToken }, localeKeyProvider.get())

        val dbExistingCartItems = CartItemQueries.getItemsByProductOptionToken(session, cartToken, addingOptions.keys)
            .groupBy { it.productOptionToken }
            .mapValues { (_, cartItems) ->
                cartItems.singleOrNull() ?: throw badRequest("Cannot increment items with customizations")
            }

        if (dbExistingCartItems.values.any { it.customizations.isNotEmpty() || it.productCollectionToken != null }) {
            throw badRequest("Cannot increment items with customizations/prepack")
        }

        val modifications = addingItems.map { item ->
            val dbExistingItem = dbExistingCartItems[item.productOptionToken]
            if (dbExistingItem != null) {
                UpdateRequestCartItem(
                    token = dbExistingItem.token,
                    productOptionToken = item.productOptionToken,
                    productToken = dbExistingItem.productToken,
                    brandToken = dbExistingItem.brandToken,
                    quantity = dbExistingItem.quantity + item.quantity,
                )
            } else {
                UpdateRequestCartItem(
                    productOptionToken = item.productOptionToken,
                    quantity = item.quantity,
                )
            }
        }

        this.updateCart(
            session = session,
            dbCart = dbCart,
            requestedShipDates = mapOf(),
            cartItemsToModify = modifications,
            brandCartsToModify = listOf(),
            forceUpdate = false,
            refreshCartAfterUpdate = false,
            displayCurrency = cartRetailer.currencyUnit ?: CurrencyUnit.USD,
            isForBrandInvoice = false,
            prefetchedImageOwners = mapOf(),
            updatingUserToken = UpdatingUserToken(
                isRetailer = true,
                // This operation is always done on behalf of the owner user.
                userToken = cartRetailer.ownerUserToken,
                // All product options added via this method have been ordered previously by the retailer, so there
                // is no need to check for preorder view restrictions.
                bypassPreorderViewFilter = true,
                isRetailerInitiatedEdit = false,
            ),
            onInputsLoaded = {},
        )

        val numCreated = modifications.count { it.token == null }
        logger.info("addItemsToCart: $numCreated items created, ${addingItems.size - numCreated} updated")
    }

    // Returns a list of newly created cartItems, and updated map of all existing brandCarts
    private fun createCartItems(
        session: WriteSession,
        addingItems: List<UpdateRequestCartItem>,
        existingCartItemsSnapshot: List<DbCartItem>,
        dbCart: DbCart,
        dbBrandCartsByBrandToken: Map<Token<BRAND>, DbBrandCart>,
        addingProductsData: CartUpdateProductData,
        productCustomizationMap: Map<Token<PRODUCT_CUSTOMIZATION>, CartProductCustomization>,
        cartRetailer: CartRetailer?,
        brandTokenToFbfStatusMap: Map<Token<BRAND>, FulfilledByFaireStatusType>,
        newItemSelectionByItem: Map<UpdateRequestCartItem, Boolean>,
        newItemsInheritingSavedForLater: Set<UpdateRequestCartItem>,
    ): CreatedCartItem {
        val currentDbBrandCartsByBrandToken = dbBrandCartsByBrandToken.toMutableMap()
        val addedCartItems = mutableSetOf<CartItemAndLoggingData>()
        val existingCartItems = existingCartItemsSnapshot
            .groupBy { it.productOptionToken }
            .toMutableMap()

        for (cartItem in addingItems) {
            val productOption =
                addingProductsData.productOptionTokenToProductOption.getValue(cartItem.productOptionToken)
            val product = addingProductsData.productTokenToProduct.getValue(productOption.productToken)
            checkNotNull(cartItem.quantity) { stringTranslator.get("cart.errors.null_item_quantity") }

            if (!productOption.hasTesters && (cartItem.includesTester == true)) {
                logger.warn("Tried to add cart item with tester for product option without testers $cartItem")
            }

            val testerPrice = getTesterPriceInRetailerCurrency(
                country = cartRetailer?.country,
                currency = cartRetailer?.currencyUnit,
                cartProduct = product,
            )
            val includesTester = (cartItem.includesTester == true) && productOption.hasTesters

            val productCustomizations = cartItem.customizations
                .map { productCustomizationMap.getValue(it.productCustomizationToken!!.toToken()) }
            val cartItemPrice = cartItemPriceProvider.getPrice(
                productOption = productOption.toProductOptionForPriceProvider(),
                productCustomizations = productCustomizations,
                retailerCountry = cartRetailer?.country,
                logPrices = cartItem.productCollectionToken != null && cartRetailer != null
                    && settings.get(cartRetailer.token, CartSetting.LOG_PREPACK_PRICE_LOOKUP),
            )

            val brandToken = productOption.brandToken
            val dbBrandCartForItem: DbBrandCart

            if (currentDbBrandCartsByBrandToken.containsKey(brandToken)) {
                dbBrandCartForItem = currentDbBrandCartsByBrandToken.getValue(brandToken)
            } else {
                dbBrandCartForItem = dbBrandCartFactory.create(
                    session = session,
                    token = Token.generate(),
                    dbCart = dbCart,
                    brandToken = brandToken,
                    fulfilledByFaireStatus = brandTokenToFbfStatusMap[brandToken] ?: FulfilledByFaireStatusType.NOT_ENROLLED,
                )

                currentDbBrandCartsByBrandToken[dbBrandCartForItem.brandToken] = dbBrandCartForItem
            }

            val dbCartItem = dbCartItemFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbCart,
                dbBrandCart = dbBrandCartForItem,
                isCustomProduct = product.custom,
                brandToken = productOption.brandToken,
                productToken = product.token,
                productOptionToken = productOption.token,
                price = cartItemPrice.wholesalePrice!!,
                retailPrice = cartItemPrice.retailPrice!!,
                quantity = cartItem.quantity,
                includesTester = includesTester,
                testerPriceCents = testerPrice?.amountCents,
                addedToCartAt = clock.currentDateTime(),
                productCollectionToken = cartItem.productCollectionToken,
                savedForLater = cartItem.savedForLater ?: (cartItem in newItemsInheritingSavedForLater),
                selected = newItemSelectionByItem.getValue(cartItem),
            )

            if (!productOption.isForSale) {
                val referer = actionScopedRequestInformation.getIfInScope()?.getHeader(HttpHeaders.REFERER)
                logger.warn("Adding inactive option ${productOption.token} $referer")
            }
            for (customization in cartItem.customizations) {
                val productCustomization = productCustomizationMap.getValue(
                    customization.productCustomizationToken!!.toToken(),
                )

                if (dbCartItem.productToken != productCustomization.productToken) {
                    throw badRequest(
                        stringTranslator.get(
                            "cart.errors.customization_does_not_belong",
                            productCustomization.productToken,
                            cartItem.productToken!!,
                        ),
                    )
                }
                val dbItemCustomization = dbItemCustomizationFactory.createOrUpdate(
                    session,
                    token = Token.generate(),
                    dbCartItem = dbCartItem,
                    productCustomization = productCustomization,
                    itemCustomization = customization,
                    refreshContentHash = true,
                )
                dbCartItem.customizations.add(dbItemCustomization)
            }

            if (cartItem.customizations.isNotEmpty()) {
                session.update(dbCartItem)
            }

            // Make sure there's not already a cart item with the same details.
            val potentialDuplicateCartItems = existingCartItems[productOption.token] ?: listOf()
            if (potentialDuplicateCartItems.any { it.uniqueCustomizationKey == dbCartItem.uniqueCustomizationKey }) {
                throw AssertionError("Item already in cart! [${dbCartItem.token}]")
            }
            existingCartItems[productOption.token] = potentialDuplicateCartItems + dbCartItem
            addedCartItems.add(CartItemAndLoggingData(dbCartItem, cartItem.loggingData))
        }

        return CreatedCartItem(addedCartItems, currentDbBrandCartsByBrandToken)
    }

    /** True if [updatingCartItem] is bringing a removed (quantity = 0) [dbCartItem] back into the cart. */
    private fun isReAdd(session: WriteSession, dbCartItem: DbCartItem, updatingCartItem: UpdateRequestCartItem): Boolean {
        return dbCartItem.quantity == 0L && updatingCartItem.quantity > 0L
    }

    /** The existing DB row matching [updatingCartItem], or null if it isn't a token-only update of an existing row. */
    private fun findExistingCartItem(
        session: WriteSession,
        updatingCartItem: UpdateRequestCartItem,
        existingItemsByOptionToken: Map<String, DbCartItem>,
    ): DbCartItem? {
        if (updatingCartItem.customizations.any { it.token == null }) return null
        return existingItemsByOptionToken[updatingCartItem.getCartItemKey()]
    }

    /**
     * Returns the existing positive-quantity rows of each item's prepack or open sizing group, so items that are added
     * or re-added (updated to a positive quantity from quantity = 0) can copy the group's `selected` and
     * `savedForLater` values.
     */
    private fun fetchCartItemGroupSiblings(
        session: WriteSession,
        cartToken: Token<CART>,
        items: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
    ): Map<UpdateRequestCartItem, List<DbCartItem>> {
        val prepackTokens = items.mapNotNullToSet { it.productCollectionToken }
        val openSizingItems = items
            .filter { OpenSizingCartItemGrouping.isOpenSizingRequestItem(it, productOptionTokenToProductOptions, productTokenToProducts) }
        if (prepackTokens.isEmpty() && openSizingItems.isEmpty()) {
            return items.associateWith { listOf() }
        }

        val openSizingProductTokens = openSizingItems
            .mapToSet { productOptionTokenToProductOptions.getValue(it.productOptionToken).productToken }

        val candidateRows = (
            if (prepackTokens.isEmpty()) {
                listOf()
            } else {
                CartItemQueries.getItemsByProductCollectionToken(session, cartToken, prepackTokens)
            }
            ) + CartItemQueries.getItemsByProductToken(session, cartToken, openSizingProductTokens)
        val groups = groupedCartItemSelectionCalculator.groupsOf(
            session = session,
            // Quantity = 0 rows are excluded because they are reset to `selected = true` when removed, regardless of
            // the rest of the group's selection state, so they aren't a reliable sibling to copy from.
            candidateRows = candidateRows.filter { it.quantity > 0 },
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
            newlyAddedProductOptionTokens = openSizingItems.mapToSet { it.productOptionToken },
        )

        return items.associateWith { cartItem ->
            groups.of(session, cartItem, productOptionTokenToProductOptions, productTokenToProducts)
        }
    }

    private fun updateRequestedShipDatesForCart(
        session: WriteSession,
        dbCart: DbCart,
        dbCartItems: Collection<DbCartItem>,
        requestedShipDates: Map<Token<BRAND>, Long>,
        dbBrandCartsByBrandToken: Map<Token<BRAND>, DbBrandCart>,
    ): Set<Token<BRAND>> {
        val updatedBrands = mutableSetOf<Token<BRAND>>()

        val cartItemBrandTokens = dbCartItems
            .mapToSet { it.brandToken }

        // We want to see the state of the cart post-update, so we include dbCartItems.
        val brandTokensWithAtsInCart = CartItemQueries.findNonPreorderActiveItemBrandTokens(
            session,
            dbCart.token,
        )
        val brandTokensWithAtsItems = brandTokensWithAtsInCart + dbCartItems
            .asSequence()
            .filter { !it.productOption.isPreorder() }
            .mapToSet { it.brandToken }

        for ((brandToken, requestedShipDate) in requestedShipDates) {
            // TODO: should throw exception if tyring to update brand not in cart
            if (brandToken in cartItemBrandTokens) {
                // dbBrandCartsByBrandToken only includes pre-existing brandCarts, newly created ones have the correct
                // requestedShipDate and savedForLater set on creation
                if (brandToken in dbBrandCartsByBrandToken) {
                    updateBrandCartRequestedShipDate(
                        session = session,
                        dbBrandCart = dbBrandCartsByBrandToken.getValue(brandToken),
                        requestedShipDate = requestedShipDate,
                        dbCart = dbCart,
                    )
                    updatedBrands.add(brandToken)
                }
            }
        }

        // Scheduled orders are only available for ATS, clear the requested ship date if the
        // brand has no ats items in cart
        for (brandTokenString in dbCart.getRequestedShipDates().keys) {
            val brandToken = brandTokenString.toToken<BRAND>()
            // TODO: throw badRequest if trying to update brand without ats
            if (brandToken !in brandTokensWithAtsItems) {
                if (brandToken in dbBrandCartsByBrandToken) {
                    updateBrandCartRequestedShipDate(
                        session = session,
                        dbBrandCart = dbBrandCartsByBrandToken.getValue(brandToken),
                        requestedShipDate = 0L,
                        dbCart = dbCart,
                    )
                    updatedBrands.add(brandToken)
                }
            }
        }

        session.update(dbCart)

        return updatedBrands
    }

    private fun updateBrandCartRequestedShipDate(
        session: WriteSession,
        dbBrandCart: DbBrandCart,
        requestedShipDate: Long,
        dbCart: DbCart,
    ) {
        if (requestedShipDate == 0L) {
            dbBrandCart.requestedShipDate = null
        } else {
            // throws if invalid
            scheduledOrdersCriteriaChecker.checkRequestedShipDate(
                dbBrandCart.brandToken,
                requestedShipDate,
                brandInvoiceCartChecker.isCartForBrandInvoice(dbCart.token),
                dbCart.isForPurchaseOrder,
            )
        }
        dbBrandCart.requestedShipDate = requestedShipDate.toBrandCartRequestedShipDate()
    }

    private fun maybeUpdateShippingCostEstimations(
        cartToken: Token<CART>,
        brandTokens: Set<Token<BRAND>>,
    ) {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: return

        val upfunnelEnabled = settings.getAndRecordAssignment(
            identifier = retailerSessionData,
            setting = INSIDER_UPSELL_SHIPPING_COST_ESTIMATION_EXPERIMENT_250423,
        )

        if (!upfunnelEnabled) {
            return
        }
        val events = brandTokens.map { brandToken ->
            CalculateCartShippingEstimateEvent(
                cartToken = cartToken,
                brandToken = brandToken,
            )
        }

        for (event in events) {
            eventPublisher.publish(event)
        }
    }

    private fun asyncLoadProducts(
        cartItemsToModify: List<UpdateRequestCartItem>,
        localeKey: LocaleKey,
    ): Future<CartUpdateProductData> {
        return executorService.submit(
            Callable { cartUpdateProductDataProducer.produces(localeKey, cartItemsToModify) },
        )
    }

    private fun asyncLoadCustomizations(
        cartItemsToModify: List<UpdateRequestCartItem>,
    ): Future<CartUpdateCustomizationData> {
        return executorService.submit(
            Callable { cartUpdateCustomizationDataProducer.produces(cartItemsToModify) },
        )
    }

    private fun requireBrandsAlreadyOnCart(requestBrandTokens: Set<Token<BRAND>>, cartBrandTokens: Set<Token<BRAND>>) {
        if (!cartBrandTokens.containsAll(requestBrandTokens)) {
            throw badRequest("Brand invoice updates can only include products from brands already on the cart")
        }
    }

    internal data class UpdatingUserToken(
        val userToken: Token<USER>?,
        val isRetailer: Boolean,
        val bypassPreorderViewFilter: Boolean,
        val isRetailerInitiatedEdit: Boolean,
    )

    private fun AddToCartItem.toProductData(
        cartProductOptionMap: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        cartProductMap: Map<Token<PRODUCT>, CartProductForCartUpdate>,
        retailerCountry: Country,
        retailerCurrency: CurrencyUnit,
    ): ProductData {
        val productOption = cartProductOptionMap.getValue(this.productOptionToken!!.toToken())
        val product = cartProductMap.getValue(productOption.productToken)
        val includesTester = (this.includesTester == true) && productOption.hasTesters

        val testerPrice = if (includesTester) {
            getTesterPriceInRetailerCurrency(
                country = retailerCountry,
                currency = retailerCurrency,
                cartProduct = product,
            )
        } else {
            null
        }

        return ProductData(
            productToken = product.token,
            brandToken = product.brandToken,
            testerPrice = testerPrice ?: FaireMoney(0, retailerCurrency.code),
        )
    }

    private data class CreatedCartItem(
        val cartItemsAndLoggingData: Set<CartItemAndLoggingData>,
        val brandToBrandCarts: Map<Token<BRAND>, DbBrandCart>,
    )

    private data class CartItemAndLoggingData(
        val dbCartItem: DbCartItem,
        val loggingData: UpdateCartClientLoggingData,
    )

    private data class PreviousCartItemState(
        val quantity: Long,
        val savedForLater: Boolean,
    )

    private data class RetailerEditableCartItemState(
        val quantity: Long,
        val savedForLater: Boolean,
        val includesTester: Boolean,
        val customizationAnswers: Set<CustomizationAnswer>,
    )

    private data class CustomizationAnswer(
        val productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
        val value: String,
        val fileToken: Token<IMAGE>?,
        val allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>?,
    )

    private fun DbCartItem.toRetailerEditableState(includeCustomizations: Boolean): RetailerEditableCartItemState {
        return RetailerEditableCartItemState(
            quantity = quantity,
            savedForLater = savedForLater,
            includesTester = includesTester,
            customizationAnswers = if (includeCustomizations) {
                customizations.mapToSet { it.toCustomizationAnswer() }
            } else {
                setOf()
            },
        )
    }

    private fun DbItemCustomization.toCustomizationAnswer(): CustomizationAnswer {
        return CustomizationAnswer(
            productCustomizationToken = productCustomizationToken,
            value = value,
            fileToken = fileToken,
            allowedValueToken = allowedValueToken,
        )
    }
}

fun Long.toBrandCartRequestedShipDate(): DateTime? {
    return if (this == 0L) null else DateTimes.fromMillis(this)
}

private fun <K> Map<out K?, Collection<*>>.keysWithNonEmptyValues(): Set<K> {
    return filterValues { it.isNotEmpty() }.keys.filterNotNull().toSet()
}
