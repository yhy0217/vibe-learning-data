package com.faire.carts.emulator

import com.faire.address.GeoConstraints
import com.faire.api.ApiException
import com.faire.carts.CartsBrandCartEvent
import com.faire.carts.RefreshCartTaxDetailsEvent
import com.faire.carts.SimpleAddItem
import com.faire.carts.UpdateCartClientLoggingData
import com.faire.carts.UpdateCartResult
import com.faire.carts.UpdateRequestBrandCart
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.client.CartItemUpdateIdentity
import com.faire.carts.client.TokenOnlyCartItemUpdate
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.CartProductCustomizationPriceProvider
import com.faire.carts.pricing.CartProductTesterPriceProvider
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsRequest
import com.faire.carts.proto.UpdateBrandInvoiceOrPurchaseOrderCartRequest
import com.faire.carts.proto.UpdateCartShadowRequest
import com.faire.carts.v2.CartProductCustomization
import com.faire.common.DateTimes
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.Event
import com.faire.core.event.TestEventBus
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.sumOrZeroOf
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.State.SAVED_FOR_LATER
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.retailers.insider.CoreInsiderBenefitService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import com.faire.carts.proto.UpdateRequestCartItem as UpdateRequestCartItemProto

private val logger = Logger.getLogger(ProductArea.CART)

private const val TOKEN_ONLY_UPDATE_WITH_CUSTOMIZATIONS_REJECTION =
    "Token-only cart item updates cannot include customizations"

@Singleton
internal class UpdateCartActionEmulator @Inject internal constructor(
    private val cartProductDb: InMemoryCartProductDb,
    private val cartProductOptionDb: InMemoryCartProductOptionDb,
    private val cartProductCollectionDb: InMemoryCartProductCollectionDb,
    private val cartRetailerLoader: InMemoryCartRetailerDb,
    private val cartItemPriceProvider: CartItemPriceProvider,
    private val cartProductCustomizationPriceProvider: CartProductCustomizationPriceProvider,
    private val productTesterPriceProvider: CartProductTesterPriceProvider,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val stringTranslator: StringTranslator,
    private val moneyChanger: MoneyChanger,
    private val clock: Clock,
    private val eventBus: TestEventBus,
    private val sessionDataProvider: SessionDataProvider,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val brandCartCollaboratorDb: InMemoryBrandCartCollaboratorDb,
    private val cartBrandDb: InMemoryCartBrandDb,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    fun update(cart: TestCart, request: UpdateCartShadowRequest): UpdateCartResponseV2 {
        val retailerToken = retailerTokenProvider.getOrThrow().token
        val allCartItemsForUpdate = request.request!!.items + request.request!!.brandCarts.flatMap { it.items }
        val populatedCartItemsForUpdate = populateCartItemsForUpdate(cart, allCartItemsForUpdate)
        val destructedCartItemsForUpdate = destructCollectionToCartItemsForUpdate(cart, populatedCartItemsForUpdate)
        val cartItemsToModify = toUpdateRequestCartItem(destructedCartItemsForUpdate)
        val brandCartsToModify = toUpdateRequestBrandCart(request.request!!.brandCarts)
        val requestedShipDates = request.request!!.requestedShipDates.mapKeys { it.key.toToken<BRAND>() }

        return updateCart(
            cart,
            retailerToken = retailerToken,
            cartItemsToModify = cartItemsToModify,
            brandCartsToModify = brandCartsToModify,
            requestedShipDates = requestedShipDates,
        )
    }

    fun update(cart: TestCart, request: UpdateBrandInvoiceOrPurchaseOrderCartRequest): UpdateCartResponseV2 {
        return updateCart(
            cart = cart,
            retailerToken = cart.retailerToken,
            cartItemsToModify = fromUpdateRequestCartItemProto(request.items, cart),
            requestedShipDates = request.requestedShipDates.mapKeys { (id, _) -> id.toToken() },
            forceUpdate = true,
            updatingUserToken = resolveUpdatingUserTokenForBrandInvoice(),
        )
    }

    fun createItems(cart: TestCart, request: CreateNewBrandInvoiceCartItemsRequest) {
        val cartRetailer = cartRetailerLoader.loadCartRetailer(cart.retailerToken!!)
        val addingItems = fromUpdateRequestCartItemProto(request.items)

        val addingOptions = cartProductOptionDb
            .loadCartProductOptions(addingItems.mapToSet { it.productOptionToken })
        val addingProducts = cartProductDb
            .loadCartProductsForUpdate(addingOptions.map { it.value.productToken })

        val brandTokens = addingOptions.values.mapToSet { it.brandToken }
        val brandCartsByBrandToken = cart.brandCarts
            .filter { it.brandToken in brandTokens }
            .associateBy { it.brandToken }

        createCartItems(
            addingItems = addingItems,
            cart = cart,
            cartRetailer = cartRetailer,
            brandCartsByBrandToken = brandCartsByBrandToken,
            addingOptions = addingOptions,
            addingProducts = addingProducts,
            requestedShipDates = mapOf(),
        )

        for (brandCart in brandCartsByBrandToken.values) {
            publish(brandCart.toCartsBrandCartEvent())
        }
    }

    fun addItems(
        cart: TestCart,
        addingItems: List<SimpleAddItem>,
    ) {
        val existingCartItems = cart.brandCarts
            .flatMap { it.cartItems }
            .groupBy { it.productOptionToken }
            .toMutableMap()
            .mapValues { (_, cartItems) ->
                cartItems.singleOrNull()
                    ?: throw ApiException.badRequest("Cannot increment items with customizations")
            }

        if (existingCartItems.values.any { it.customizations.isNotEmpty() || it.productCollectionToken != null }) {
            throw ApiException.badRequest("Cannot increment items with customizations/prepack")
        }

        val cartRetailer = cartRetailerLoader.loadCartRetailer(cart.retailerToken!!)
        val modifications = addingItems.map { item ->
            val existingItem = existingCartItems[item.productOptionToken]
            if (existingItem != null) {
                UpdateRequestCartItem(
                    token = existingItem.token,
                    productOptionToken = item.productOptionToken,
                    productToken = existingItem.productToken,
                    brandToken = existingItem.brandToken,
                    quantity = existingItem.quantity + item.quantity,
                )
            } else {
                UpdateRequestCartItem(
                    productOptionToken = item.productOptionToken,
                    quantity = item.quantity,
                )
            }
        }

        this.updateCart(
            cart = cart,
            retailerToken = cart.retailerToken,
            requestedShipDates = mapOf(),
            cartItemsToModify = modifications,
            brandCartsToModify = listOf(),
            updatingUserToken = UpdatingUserToken(
                isRetailer = true,
                // This operation is always done on behalf of the owner user.
                userToken = cartRetailer.ownerUserToken,
                // All product options added via this method have been ordered previously by the retailer, so there is no
                // need to check for preorder view restrictions.
                bypassPreorderViewFilter = true,
            ),
        )

        val numCreated = modifications.count { it.token == null }
        logger.info("addItemsToCart: $numCreated items created, ${addingItems.size - numCreated} updated")
    }

    private fun updateCart(
        cart: TestCart,
        retailerToken: Token<RETAILER>?,
        cartItemsToModify: List<UpdateRequestCartItem>,
        brandCartsToModify: List<UpdateRequestBrandCart> = listOf(),
        requestedShipDates: Map<Token<BRAND>, Long>,
        forceUpdate: Boolean = false,
        updatingUserToken: UpdatingUserToken = getUpdatingUserToken(sessionDataProvider.getOrThrow()),
    ): UpdateCartResponseV2 {
        val cartRetailer = retailerToken?.let { cartRetailerLoader.loadCartRetailer(it) }
        val displayCurrency = cartRetailer?.currencyUnit ?: CurrencyUnit.USD // Defaulting to USD here as a
        // shortcut since there isn't an existing function within this module to get the brand details

        val productOptionTokens = cartItemsToModify
            .map { it.productOptionToken }
            .distinct()

        val productOptionTokenToProductOption = cartProductOptionDb.loadCartProductOptions(productOptionTokens)
        val productTokenToProduct = cartProductDb.loadCartProductsForUpdate(
            productOptionTokenToProductOption.map { it.value.productToken },
        )
        val updateRequestCartItems = cartItemsToModify.map { cartItem ->
            val productOption = productOptionTokenToProductOption[cartItem.productOptionToken]
            cartItem.copy(
                brandToken = productOption?.brandToken ?: productTokenToProduct[cartItem.productToken!!]?.brandToken,
            )
        }

        // The client can either be updating a product, or updating a requested ship date for a brand that's already
        // in the cart.
        val brandTokens = (
            productOptionTokenToProductOption.values.mapToSet { it.brandToken }
                + requestedShipDates.keys
                + brandCartsToModify.mapNotNull { it.brandToken }
            )

        val testCartItems = cart.brandCarts
            .filter { it.brandToken in brandTokens }
            .flatMap { it.cartItems }
            .toMutableSet()

        val existingItems = cart.brandCarts
            .flatMap { it.cartItems }
            .associateBy { it.uniqueCustomizationKey }

        val preExistingBrandCarts = cart.brandCarts.associateBy { it.brandToken }
        val initialBrandTotals: Map<Token<BRAND>, FaireMoney> = preExistingBrandCarts
            .mapValues { (_, brandCart) -> calculateBrandCartTotal(brandCart, displayCurrency) }

        val addingCartItemsByBrand = mutableMapOf<Token<BRAND>?, MutableList<UpdateRequestCartItem>>()
        val updatingCartItemsByBrand = mutableMapOf<Token<BRAND>, MutableList<UpdateRequestCartItem>>()

        val modifiedCartItems = mutableSetOf<TestCartItem>()
        val modifiedBrandCarts = mutableSetOf<TestBrandCart>()

        for (updatingCartItem in updateRequestCartItems) {
            val itemToken = updatingCartItem.getCartItemKey()
            val cartItem = if (updatingCartItem.customizations.any { it.token == null }) {
                null
            } else {
                existingItems[itemToken]
            }

            val shouldUpdateCartItemPrice = (updatingCartItem.quantity != cartItem?.quantity) || forceUpdate
            val productOption = productOptionTokenToProductOption.getValue(updatingCartItem.productOptionToken)

            // Reset addedToCartAt only if re-adding an item
            if (cartItem?.quantity == 0L && updatingCartItem.quantity > 0) {
                cartItem.addedToCartAt = clock.currentDateTime()
            }

            if (cartItem == null) {
                if (updatingCartItem.quantity > 0) {
                    val product = productTokenToProduct[productOption.productToken]
                    if (product != null) validateProductIsNotDeleted(product, productOption)

                    addingCartItemsByBrand.getOrPut(productOption.brandToken) { mutableListOf() }.add(updatingCartItem)
                }
            } else if (shouldUpdateCartItemPrice) {
                cartItem.updateQuantity(updatingCartItem.quantity)

                val price = cartItemPriceProvider.getPrice(
                    productOption = productOption.toProductOptionForPriceProvider(),
                    productCustomizations = cartItem.customizations.map { customization ->
                        CartProductCustomization(
                            brandToken = cartItem.brandToken,
                            token = customization.productCustomizationToken,
                            minOrderQuantity = 0,
                            additionalCharges = listOf(
                                ProductCustomizationAdditionalCharge(
                                    additionalCharge = customization.additionalCharge,
                                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                ),
                            ),
                            active = true,
                            productToken = productOption.productToken,
                            required = false,
                        )
                    },
                    retailerCountry = cartRetailer?.country,
                )
                cartItem.setPrice(price = price.wholesalePrice!!, retailPrice = price.retailPrice!!)
            }

            if (cartItem != null) {
                updateExistingCartItem(
                    updatingCartItem = updatingCartItem,
                    cartItem = cartItem,
                    cartRetailer = cartRetailer,
                    hasTesters = productOption.hasTesters,
                    cartProduct = productTokenToProduct.getValue(cartItem.productToken),
                )
                modifiedCartItems.add(cartItem)
                modifiedBrandCarts.add(cart.brandCarts.single { it.brandToken == cartItem.brandToken })
            }

            val brandToken = cartItem?.brandToken
                ?: updatingCartItem.brandToken
                ?: productOptionTokenToProductOption[updatingCartItem.productOptionToken]?.brandToken
            if (brandToken != null && updatingCartItem.quantity > 0) {
                updatingCartItemsByBrand.getOrPut(brandToken) { mutableListOf() }.add(updatingCartItem)
            }
        }

        val addingCartItems = addingCartItemsByBrand.flatMap { it.value }
        val (addedCartItems, updatedBrandCarts) = createCartItems(
            addingItems = addingCartItems,
            cart = cart,
            cartRetailer = cartRetailer,
            brandCartsByBrandToken = preExistingBrandCarts,
            addingOptions = productOptionTokenToProductOption,
            addingProducts = productTokenToProduct,
            requestedShipDates = requestedShipDates,
        )

        modifiedCartItems.addAll(addedCartItems)
        testCartItems.addAll(addedCartItems)

        if (modifiedCartItems.isNotEmpty()) {
            updateBrandCartsEligibleForInsider(
                cart = cart,
                brandTokens = modifiedCartItems.mapToSet { it.brandToken },
                cartRetailer = cartRetailer,
            )
        }

        if (brandCartsToModify.isNotEmpty()) {
            if (requestedShipDates.isNotEmpty()) {
                throw CartClientExceptions.badRequest("Cannot update requestedShipDates through cart and brandCart at the same time.")
            }

            updateBrandCartsRequestedShipDates(
                brandCartsByBrandToken = updatedBrandCarts,
                brandCartsToModify = brandCartsToModify,
            )

            updateBrandCartsSavedForLater(
                brandCartsByBrandToken = updatedBrandCarts,
                brandCartsToModify = brandCartsToModify,
                addingCartItemsByBrand = addingCartItemsByBrand,
            )
        } else {
            updateRequestedShipDatesForCart(
                cartItems = testCartItems,
                requestedShipDates = requestedShipDates,
                brandCartsByBrandToken = updatedBrandCarts,
            )
        }

        // Publish CartsBrandCartEvent for each modified brand cart.
        val brandCartsToPublish = brandCartsToModify.mapNotNullToSet { updatedBrandCarts[it.brandToken] } +
            modifiedCartItems.mapToSet { updatedBrandCarts.getValue(it.brandToken) } + modifiedBrandCarts

        for (brandCart in brandCartsToPublish) {
            brandCart.lastUpdatedByRetailerAt = clock.currentDateTime()
            publish(brandCart.toCartsBrandCartEvent())
        }

        if (updatingUserToken.isRetailer && updatingUserToken.userToken != null) {
            val updatedBrandCartTokens = updatedBrandCarts
                .filter { brandTokens.contains(it.key) }
                .values
                .map { it.token }

            for (brandCartToken in updatedBrandCartTokens) {
                brandCartCollaboratorDb.addCollaborator(brandCartToken, updatingUserToken.userToken)
            }
        }

        val updatedBrandsInCart = testCartItems.asSequence()
            .filter { it.quantity > 0 }
            .mapToSet { it.brandToken }

        val updatedBrandData = updatedBrandsInCart.map { brandToken ->
            val updatedBrandCart = updatedBrandCarts.getValue(brandToken)
            val initialTotal = initialBrandTotals[brandToken] ?: moneyOf(0, displayCurrency)
            val amountTotal = calculateBrandCartTotal(updatedBrandCart, displayCurrency)
            val addedCartItemsForBrand = addedCartItems.filter { it.brandToken == brandToken }
            val modifiedCartItemsForBrand = modifiedCartItems.filter { it.brandToken == brandToken }

            UpdateCartResult.BrandData(
                brandToken = brandToken,
                amountAdded = amountTotal - initialTotal,
                amountTotal = amountTotal,
                updatedCartItemTokens = (addedCartItemsForBrand + modifiedCartItemsForBrand).mapToSet { it.token },
            )
        }
        cart.version++

        postCartUpdate(cart.token, updatedBrandData, modifiedCartItems, retailerToken)

        val returnedBrandCarts = updatedBrandCarts.filterKeys { brandTokens.contains(it) }
        return UpdateCartResponseV2(
            token = cart.token.id,
            updatedBrandData = updatedBrandData.map { brandData ->
                UpdateCartResponseV2.UpdatedBrandData(
                    brandToken = brandData.brandToken.id,
                    amountAdded = brandData.amountAdded,
                    updatedCartItemTokens = brandData.updatedCartItemTokens.map { it.id },
                )
            },
            brandCarts = returnedBrandCarts.values.map { brandCart ->
                BrandCartV2(
                    token = brandCart.token.id,
                    brandToken = brandCart.brandToken.id,
                    requestedShipDate = brandCart.requestedShipDate?.millis,
                    cartItems = brandCart.cartItems.associateBy(
                        { item -> item.token.id },
                        { item -> item.toCartItemV2() },
                    ),
                    state = if (BrandCart.State.SAVED_FOR_LATER == brandCart.state) SAVED_FOR_LATER else null,
                    total = brandCart.cartItems
                        .map { item -> item.totalPrice }
                        .sumByFaireMoney(displayCurrency) { itemTotal -> moneyChanger.convert(itemTotal, displayCurrency) },
                )
            },
        )
    }

    private fun postCartUpdate(
        cartToken: Token<CART>,
        brandDataResults: List<UpdateCartResult.BrandData>,
        modifiedCartItems: Set<TestCartItem>,
        retailerToken: Token<RETAILER>?,
    ) {
        if (retailerToken != null) {
            for (brandData in brandDataResults) {
                publish(
                    RefreshCartTaxDetailsEvent(
                        cartToken = cartToken,
                        modifiedCartItemTokens = modifiedCartItems.filter { it.brandToken == brandData.brandToken }.mapToSet { it.token },
                        brandToken = brandData.brandToken,
                    ),
                )
            }
        }
    }

    private fun updateExistingCartItem(
        updatingCartItem: UpdateRequestCartItem,
        cartItem: TestCartItem,
        cartRetailer: InMemoryCartRetailer?,
        hasTesters: Boolean,
        cartProduct: InMemoryCartProduct,
    ) {
        if (updatingCartItem.includesTester != null) {
            if (!hasTesters && updatingCartItem.includesTester!!) {
                logger.warn("Tried to update cart item with tester for product option without testers $updatingCartItem")
            }

            val includeTester = hasTesters && updatingCartItem.includesTester!!
            val testerPrice = if (includeTester) {
                getTesterPriceInRetailerCurrency(
                    cartRetailer = cartRetailer,
                    cartProduct = cartProduct,
                )
            } else {
                null
            }

            cartItem.setIncludesTesterAndPrice(includeTester, testerPrice)
        }
        if (updatingCartItem.quantity == 0L) {
            cartItem.setIncludesTesterAndPrice(includesTester = false, testerPrice = null)
        }
        cartItem.updatedAt = clock.currentDateTime()
    }

    private fun getTesterPriceInRetailerCurrency(
        cartRetailer: InMemoryCartRetailer?,
        cartProduct: InMemoryCartProduct,
    ): FaireMoney? {
        val retailerCurrency = cartRetailer?.currencyUnit ?: CurrencyUnit.USD
        val price = productTesterPriceProvider.get(
            brandToken = cartProduct.brandToken,
            testerPrices = cartProduct.testerPrices,
            retailerCountry = cartRetailer?.country,
        )

        return price?.let { moneyChanger.convert(it, retailerCurrency) }
    }

    // Returns a list of newly created cartItems, and updated map of all existing brandCarts
    private fun createCartItems(
        addingItems: List<UpdateRequestCartItem>,
        cart: TestCart,
        cartRetailer: InMemoryCartRetailer?,
        brandCartsByBrandToken: Map<Token<BRAND>, TestBrandCart>,
        addingOptions: Map<Token<PRODUCT_OPTION>, InMemoryCartProductOption>,
        addingProducts: Map<Token<PRODUCT>, InMemoryCartProduct>,
        requestedShipDates: Map<Token<BRAND>, Long>,
    ): Pair<Set<TestCartItem>, Map<Token<BRAND>, TestBrandCart>> {
        val currentBrandCartsByBrandToken = brandCartsByBrandToken.toMutableMap()
        val addedCartItems = mutableSetOf<TestCartItem>()

        val productOptions = cartProductOptionDb.loadCartProductOptions(
            addingItems.map { it.productOptionToken },
        )

        // Get a snapshot of the current items using the same product options, to check for duplicates.
        val existingCartItems = cart.brandCarts
            .flatMap { it.cartItems }
            .groupBy { it.productOptionToken }
            .toMutableMap()

        val productCustomizations = addingItems
            .flatMap { it.customizations }
            .mapToSet { it.productCustomizationToken!!.toToken<PRODUCT_CUSTOMIZATION>() }
        val productCustomizationByTokens = cartProductDb.loadProductCustomizations(productCustomizations)

        for (cartItem in addingItems) {
            val productOption = addingOptions.getValue(cartItem.productOptionToken)
            val product = addingProducts.getValue(productOption.productToken)
            checkNotNull(cartItem.quantity) { stringTranslator.get("cart.errors.null_item_quantity") }

            if (!productOption.hasTesters && (cartItem.includesTester == true)) {
                logger.warn("Tried to add cart item with tester for product option without testers $cartItem")
            }

            val testerPrice = getTesterPriceInRetailerCurrency(cartRetailer, product)
            val includesTester = (cartItem.includesTester == true) && productOption.hasTesters

            val productOptionForCartUpdate = productOptions.getValue(cartItem.productOptionToken)
            val cartItemPrice = cartItemPriceProvider.getPrice(
                productOption = productOptionForCartUpdate.toProductOptionForPriceProvider(),
                productCustomizations = cartItem.customizations.map {
                    productCustomizationByTokens.getValue(it.productCustomizationToken!!.toToken())
                },
                retailerCountry = cartRetailer?.country,
            )

            val brandToken = productOption.brandToken
            val brandCartForItem: TestBrandCart

            if (currentBrandCartsByBrandToken.containsKey(brandToken)) {
                brandCartForItem = currentBrandCartsByBrandToken.getValue(brandToken)
            } else {
                brandCartForItem = TestBrandCart(
                    token = Token.generate(),
                    brandToken = brandToken,
                    cartToken = cart.token,
                    retailerToken = cart.retailerToken,
                    requestedShipDate = requestedShipDates[brandToken]?.toBrandCartRequestedShipDate(),
                    lastUpdatedByRetailerAt = clock.currentDateTime(),
                    fulfilledByFaireBenefitsType = faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(
                        cartBrandDb.getFulfilledByFaireStatus(brandToken),
                    ),
                )

                currentBrandCartsByBrandToken[brandCartForItem.brandToken] = brandCartForItem
                cart.brandCarts.add(brandCartForItem)
            }

            val convertedTesterPrice = if (includesTester) {
                val targetCurrencyUnit = cartRetailer?.currencyUnit ?: cartItemPrice.retailPrice!!.currencyUnit()
                testerPrice?.let { moneyChanger.convert(it, targetCurrencyUnit) }
            } else {
                null
            }

            val testCartItem = TestCartItem(
                token = Token.generate(),
                isCustomProduct = product.custom,
                type = getTypeFromProduct(product),
                brandToken = productOption.brandToken,
                productToken = product.token,
                productOptionToken = productOption.token,
                priceCents = cartItemPrice.wholesalePrice!!.amountCents!!,
                retailPriceCents = cartItemPrice.retailPrice!!.amountCents!!,
                quantity = cartItem.quantity,
                includesTester = includesTester,
                testerPrice = convertedTesterPrice,
                addedToCartAt = clock.currentDateTime(),
                productCollectionToken = cartItem.productCollectionToken,
                currency = cartItemPrice.retailPrice!!.currencyUnit(),
                createdAt = clock.currentDateTime(),
                updatedAt = clock.currentDateTime(),
            )

            testCartItem.customizations.addAll(
                cartItem.customizations.map { cartItemCustomization ->
                    val price = cartProductCustomizationPriceProvider.get(
                        productCustomizationByTokens.getValue(cartItemCustomization.productCustomizationToken!!.toToken()),
                        cartRetailer?.country,
                    )
                    TestItemCustomization(
                        token = Token.generate(),
                        productCustomizationToken = cartItemCustomization.productCustomizationToken!!.toToken(),
                        additionalCharge = price ?: moneyOf(0, cartItemPrice.retailPrice!!.currencyUnit()),
                        type = cartItemCustomization.type!!,
                        value = cartItemCustomization.value_!!,
                        fileToken = cartItemCustomization.fileToken?.toToken(),
                        allowedValueToken = cartItemCustomization.allowedValueToken?.toToken(),
                    )
                },
            )

            brandCartForItem.cartItems.add(testCartItem)
            brandCartForItem.lastItemAddedAt = clock.currentDateTime()

            // Make sure there's not already a cart item with the same details.
            val potentialDuplicateCartItems = existingCartItems[productOption.token] ?: listOf()
            if (potentialDuplicateCartItems.any { it.uniqueCustomizationKey == testCartItem.uniqueCustomizationKey }) {
                throw AssertionError("Item already in cart! [${testCartItem.token}]")
            }
            existingCartItems[productOption.token] = potentialDuplicateCartItems + testCartItem

            addedCartItems.add(testCartItem)
        }

        return Pair(addedCartItems, currentBrandCartsByBrandToken)
    }

    private fun updateBrandCartsRequestedShipDates(
        brandCartsByBrandToken: Map<Token<BRAND>, TestBrandCart>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
    ) {
        for (brandCartToModify in brandCartsToModify) {
            val brandCart = brandCartsByBrandToken[brandCartToModify.brandToken]
                ?: throw CartClientExceptions.notFound(message = "BrandCart for ${brandCartToModify.brandToken} not found.")

            if (brandCartToModify.requestedShipDate != null) {
                brandCart.requestedShipDate = DateTimes.fromMillis(brandCartToModify.requestedShipDate!!)
            }
        }
    }

    private fun updateBrandCartsSavedForLater(
        brandCartsByBrandToken: Map<Token<BRAND>, TestBrandCart>,
        brandCartsToModify: List<UpdateRequestBrandCart>,
        addingCartItemsByBrand: MutableMap<Token<BRAND>?, MutableList<UpdateRequestCartItem>>,
    ) {
        for (brandCartUpdate in brandCartsToModify) {
            val brandCart = brandCartsByBrandToken[brandCartUpdate.brandToken]
                ?: throw CartClientExceptions.notFound(message = "BrandCart for ${brandCartUpdate.brandToken} not found.")

            // If any new cartItems have been added, move brand out of savedForLater
            val brandHasNewCartItems = !addingCartItemsByBrand[brandCartUpdate.brandToken].isNullOrEmpty()
            val newSavedForLaterState = if (brandCartUpdate.savedForLater == null && brandHasNewCartItems) {
                false
            } else {
                brandCartUpdate.savedForLater
            }
            // Update Saved for Later
            if (newSavedForLaterState != null) {
                brandCart.updateState(newSavedForLaterState)

                // keep cartItems in sync (remove when full transition completed)
                for (cartItem in brandCart.cartItems.filter { it.quantity > 0 }) {
                    cartItem.savedForLater = newSavedForLaterState
                }
            }
        }
    }

    private fun updateBrandCartsEligibleForInsider(
        cart: TestCart,
        brandTokens: Set<Token<BRAND>>,
        cartRetailer: InMemoryCartRetailer?,
    ) {
        if (cartRetailer == null) return

        val insiderFreeShippingCheckerRetailer = cartRetailer.toInsiderFreeShippingCheckerRetailer()
        val brandTokensWithInsiderFreeShipping = insiderBenefitService.getBrandOrderFreeShippingReasonsForBrands(
            retailer = insiderFreeShippingCheckerRetailer,
            brandTokens = brandTokens,
            includeInsiderEligible = false,
        ).keys

        val brandCartsWithFreeShipping = cart.brandCarts.filter { it.brandToken in brandTokensWithInsiderFreeShipping }
        for (brandCart in brandCartsWithFreeShipping) {
            brandCart.eligibleForInsider = true
        }
    }

    private fun updateRequestedShipDatesForCart(
        cartItems: MutableSet<TestCartItem>,
        requestedShipDates: Map<Token<BRAND>, Long>,
        brandCartsByBrandToken: Map<Token<BRAND>, TestBrandCart>,
    ) {
        val cartItemBrandTokens = cartItems.mapToSet { it.brandToken }

        for ((brandToken, requestedShipDate) in requestedShipDates) {
            if (brandToken in cartItemBrandTokens) {
                val brandCart = brandCartsByBrandToken[brandToken]
                if (brandCart != null) {
                    brandCart.requestedShipDate = requestedShipDate.toBrandCartRequestedShipDate()
                }
            }
        }
    }

    private fun calculateBrandCartTotal(
        brandCart: TestBrandCart,
        displayCurrency: CurrencyUnit,
    ): FaireMoney {
        if (brandCart.state == BrandCart.State.SAVED_FOR_LATER) {
            return moneyOf(0, displayCurrency)
        }
        return brandCart.cartItems
            .map { moneyChanger.convertCartItemTotalPrice(it.toLeanCartItem(), displayCurrency) }
            .sumOrZeroOf(displayCurrency)
    }

    private fun toUpdateRequestCartItem(
        cartItems: List<UpdateCartRequestV2.CartItemForUpdate>,
    ): List<UpdateRequestCartItem> {
        return cartItems.map { cartItem ->
            val productOptionToken = cartItem.productOptionToken?.toToken<PRODUCT_OPTION>()
                ?: throw CartClientExceptions.badRequest("Must supply a product option token")
            val quantity = cartItem.quantity
                ?: throw CartClientExceptions.badRequest("Must supply a quantity")
            UpdateRequestCartItem(
                token = cartItem.token?.toToken(),
                productToken = cartItem.productToken?.toToken(),
                productOptionToken = productOptionToken,
                productCollectionToken = cartItem.productCollectionToken?.toToken(),
                brandToken = cartItem.brandToken?.toToken(),
                quantity = quantity,
                customizations = cartItem.customizations,
                includesTester = cartItem.includesTester,
                loggingData = UpdateCartClientLoggingData(
                    surface = cartItem.surface,
                    surfaceVariant = cartItem.surfaceVariant,
                    productContainerDefinition = cartItem.productContainerDefinition,
                    surfaceViewId = cartItem.surfaceViewId,
                    dataFetchIds = cartItem.dataFetchId,
                    dataFetchCandidateId = cartItem.dataFetchCandidateId,
                ),
            )
        }
    }

    private fun fromUpdateRequestCartItemProto(
        cartItems: List<UpdateRequestCartItemProto>,
        cart: TestCart? = null,
    ): List<UpdateRequestCartItem> {
        val existingCartItemsByToken = cart?.brandCarts
            ?.flatMap { it.cartItems }
            ?.associateBy { it.token }
            ?: mapOf()

        return cartItems.map { cartItem ->
            validateTokenOnlyUpdateDoesNotIncludeCustomizations(cartItem)
            val cartItemToken = cartItem.token?.toToken<CART_ITEM>()
            val requestedIdentity = cartItem.updateIdentity()
            val identityOmitted = TokenOnlyCartItemUpdate.isIdentityOmitted(requestedIdentity)
            val needsStoredLine = TokenOnlyCartItemUpdate.needsStoredLine(
                token = cartItem.token,
                identity = requestedIdentity,
                hasCustomizations = cartItem.customizations.isNotEmpty(),
            )
            val existingCartItem = cartItemToken?.let { existingCartItemsByToken[it] }
            if (needsStoredLine && identityOmitted && existingCartItem == null) {
                throw CartClientExceptions.notFound(message = requireNotNull(cartItem.token))
            }
            val resolvesToStoredLine = needsStoredLine && existingCartItem != null &&
                (identityOmitted || TokenOnlyCartItemUpdate.isSameLine(requestedIdentity, existingCartItem.updateIdentity()))
            if (resolvesToStoredLine) {
                val quantity = cartItem.quantity
                    ?: throw CartClientExceptions.badRequest("Must supply a quantity")
                return@map UpdateRequestCartItem(
                    token = cartItemToken,
                    productToken = existingCartItem.productToken,
                    productOptionToken = existingCartItem.productOptionToken,
                    productCollectionToken = existingCartItem.productCollectionToken,
                    brandToken = existingCartItem.brandToken,
                    quantity = quantity,
                    customizations = existingCartItem.customizations.map { it.toItemCustomization() },
                    includesTester = cartItem.includesTester,
                )
            }

            val productOptionToken = cartItem.productOptionToken?.toToken<PRODUCT_OPTION>()
                ?: throw CartClientExceptions.badRequest("Must supply a product option token")
            val quantity = cartItem.quantity
                ?: throw CartClientExceptions.badRequest("Must supply a quantity")

            UpdateRequestCartItem(
                token = cartItemToken,
                productToken = cartItem.productToken?.toToken(),
                productOptionToken = productOptionToken,
                productCollectionToken = cartItem.productCollectionToken?.toToken(),
                brandToken = cartItem.brandToken?.toToken(),
                quantity = quantity,
                customizations = cartItem.customizations,
                includesTester = cartItem.includesTester,
            )
        }
    }

    private fun validateTokenOnlyUpdateDoesNotIncludeCustomizations(cartItem: UpdateRequestCartItemProto) {
        if (TokenOnlyCartItemUpdate.isAmbiguous(
                token = cartItem.token,
                identity = cartItem.updateIdentity(),
                hasCustomizations = cartItem.customizations.isNotEmpty(),
            )
        ) {
            throw CartClientExceptions.badRequest(TOKEN_ONLY_UPDATE_WITH_CUSTOMIZATIONS_REJECTION)
        }
    }

    /**
     * What the retailer cart endpoint does to a line that names an existing cart item, in the order it does it:
     * `UpdateCartV2Action` rejects the ambiguous shape, then `CartsUpdateCartRequestProcessor` resolves the rest
     * against the stored line before any collection is destructured.
     *
     * The shadow overload is the emulator's stand-in for that endpoint, so without this a token-addressed line fails
     * here on the missing product option token while the real endpoint resolves it.
     */
    private fun populateCartItemsForUpdate(
        cart: TestCart,
        cartItemsForUpdate: List<UpdateCartRequestV2.CartItemForUpdate>,
    ): List<UpdateCartRequestV2.CartItemForUpdate> {
        val existingCartItemsByToken = cart.brandCarts.flatMap { it.cartItems }.associateBy { it.token }

        return cartItemsForUpdate.map { cartItem ->
            val requestedIdentity = cartItem.updateIdentity()
            val hasCustomizations = cartItem.customizations.isNotEmpty()
            if (TokenOnlyCartItemUpdate.isAmbiguous(cartItem.token, requestedIdentity, hasCustomizations)) {
                throw CartClientExceptions.badRequest(TOKEN_ONLY_UPDATE_WITH_CUSTOMIZATIONS_REJECTION)
            }
            if (!TokenOnlyCartItemUpdate.needsStoredLine(cartItem.token, requestedIdentity, hasCustomizations)) {
                return@map cartItem
            }

            val identityOmitted = TokenOnlyCartItemUpdate.isIdentityOmitted(requestedIdentity)
            val existingCartItem = cartItem.token?.toToken<CART_ITEM>()?.let { existingCartItemsByToken[it] }
                ?: if (identityOmitted) {
                    throw CartClientExceptions.notFound(message = requireNotNull(cartItem.token))
                } else {
                    return@map cartItem
                }
            if (!identityOmitted && !TokenOnlyCartItemUpdate.isSameLine(requestedIdentity, existingCartItem.updateIdentity())) {
                return@map cartItem
            }

            cartItem.copy(
                productToken = existingCartItem.productToken.id,
                productOptionToken = existingCartItem.productOptionToken.id,
                productCollectionToken = existingCartItem.productCollectionToken?.id,
                brandToken = existingCartItem.brandToken.id,
                customizations = existingCartItem.customizations.map { it.toItemCustomization() },
            )
        }
    }

    private fun toUpdateRequestBrandCart(
        brandCarts: List<UpdateCartRequestV2.BrandCartForUpdate>,
    ): List<UpdateRequestBrandCart> {
        return brandCarts.map { brandCart ->
            UpdateRequestBrandCart(
                brandToken = brandCart.brandToken?.toToken(),
                savedForLater = brandCart.savedForLater,
                requestedShipDate = brandCart.requestedShipDate,
            )
        }
    }

    // This was purely plumbed through for the displays project. Please update to include OPEN_SIZING or PREPACK iff
    // needed
    private fun getTypeFromProduct(product: InMemoryCartProduct): CartItemV2.Type {
        return if (product.merchandisingType == Product.MerchandisingType.DISPLAY) {
            CartItemV2.Type.DISPLAY
        } else {
            CartItemV2.Type.SINGLE_PRODUCT
        }
    }

    private fun destructCollectionToCartItemsForUpdate(
        cart: TestCart,
        cartItemsForUpdate: List<UpdateCartRequestV2.CartItemForUpdate>,
    ): List<UpdateCartRequestV2.CartItemForUpdate> {
        val (collectionCartItems, regularCartItems) = cartItemsForUpdate.partition {
            it.productOptionToken != null && it.productOptionToken!!.isFakeProductOptionToken()
        }
        val collectionByToken = cartProductCollectionDb.loadCartPrePacksByProductCollectionTokens(
            collectionCartItems.map { it.productOptionToken!!.toToken() },
        )
        val collectionProductOptionTokens = collectionCartItems.flatMap { cartItemForUpdate ->
            val collection = collectionByToken[cartItemForUpdate.productOptionToken!!.toToken()]
            collection?.allItems?.map { it.productOptionToken!! } ?: listOf()
        }
        val cartItemProductOptionTokens = cart.brandCarts.flatMap { it.cartItems }
            .filter { collectionProductOptionTokens.contains(it.productOptionToken) }
            .mapToSet { it.productOptionToken }
        val productOptionTokenToProductOption = cartProductOptionDb.loadCartProductOptions(
            collectionByToken.values.flatMap { collection -> collection.allItems.map { it.productOptionToken!! } },
        )
        val productTokenToProduct = cartProductDb.loadCartProductsForUpdate(
            productOptionTokenToProductOption.map { it.value.productToken },
        )
        val productOptionTokenToProduct = productOptionTokenToProductOption.mapValues { (_, productOption) ->
            productTokenToProduct.getValue(productOption.productToken)
        }

        val destructedCollectionCartItems = collectionCartItems.flatMap { cartItemForUpdate ->
            val collection = collectionByToken[cartItemForUpdate.productOptionToken!!.toToken()]
                ?: throw ApiException.badRequest(
                    """Collection Cart item with productOptionToken
             ${cartItemForUpdate.productOptionToken} doesn't have an associated collection
                    """.trimIndent(),
                )

            val quantity = cartItemForUpdate.quantity
            if (!collection.isActive && quantity != null && quantity > 0) {
                throw ApiException.badRequest("Collection ${collection.token} is inactive")
            }

            collection.allItems
                .filter { item ->
                    !productOptionTokenToProductOption.getValue(item.productOptionToken!!).isDeleted
                        || cartItemProductOptionTokens.contains(item.productOptionToken)
                }
                .map { item ->
                    val cartItemQuantity = cartItemForUpdate.quantity
                    UpdateCartRequestV2.CartItemForUpdate(
                        productToken = productOptionTokenToProduct.getValue(item.productOptionToken!!).token.id,
                        productOptionToken = item.productOptionToken.id,
                        productCollectionToken = collection.token.id,
                        brandToken = collection.brandToken?.id,
                        quantity = if (cartItemQuantity == null) {
                            null
                        } else if (!productOptionTokenToProductOption.getValue(item.productOptionToken).isDeleted) {
                            cartItemQuantity * item.quantity
                        } else {
                            0L
                        },
                        savedForLater = cartItemForUpdate.savedForLater,
                        includesTester = false,
                    )
                }
        }

        return regularCartItems + destructedCollectionCartItems
    }

    // Deleted products should not be added to cart
    // This check is bypassed for custom products and display products
    private fun validateProductIsNotDeleted(
        product: InMemoryCartProduct,
        productOption: InMemoryCartProductOption,
    ) {
        if (!product.isDeleted && !productOption.isDeleted) return
        if (product.custom || product.merchandisingType == Product.MerchandisingType.DISPLAY) return

        throw ApiException.badRequest("Cannot add ${productOption.token} because it was deleted")
    }

    internal data class UpdatingUserToken(
        val userToken: Token<USER>?,
        val isRetailer: Boolean,
        val bypassPreorderViewFilter: Boolean,
    )

    private fun getUpdatingUserToken(sessionData: SessionData): UpdatingUserToken {
        return UpdatingUserToken(
            isRetailer = sessionData.isRetailer,
            userToken = sessionData.userToken,
            bypassPreorderViewFilter = false,
        )
    }

    /**
     * Mirrors [com.faire.carts.CartsCartManager.resolveUpdatingUserToken] for the brand invoice /
     * purchase order path, where the real action accepts an absent user session.
     */
    private fun resolveUpdatingUserTokenForBrandInvoice(): UpdatingUserToken {
        return sessionDataProvider.get()?.let { getUpdatingUserToken(it) }
            ?: UpdatingUserToken(
                userToken = null,
                isRetailer = false,
                bypassPreorderViewFilter = true,
            )
    }

    private fun <E : Event> publish(event: E) {
        try {
            eventBus.simulatePublish(event)
        } catch (e: IllegalStateException) {
            logger.info(e, "simulatePublish failed (usually safe to ignore)")
        } catch (e: Exception) {
            if (event is CartsBrandCartEvent) {
                // Since we don't publish carts and cart_items from simulator, the syncAssociations will fail.
                logger.info(e, "Brand cart replication error due to syncAssociations not being published")
            } else {
                throw e
            }
        }
    }
}

private fun Long.toBrandCartRequestedShipDate(): DateTime? {
    return if (this == 0L) null else DateTimes.fromMillis(this)
}

private fun InMemoryCartProductOption.toProductOptionForPriceProvider(): ProductOptionForPriceProvider {
    return ProductOptionForPriceProvider(
        token = token,
        brandToken = brandToken,
        prices = prices,
    )
}

private fun UpdateCartRequestV2.CartItemForUpdate.updateIdentity(): CartItemUpdateIdentity {
    return CartItemUpdateIdentity(
        productToken = productToken,
        productOptionToken = productOptionToken,
        productCollectionToken = productCollectionToken,
        brandToken = brandToken,
    )
}

private fun UpdateRequestCartItemProto.updateIdentity(): CartItemUpdateIdentity {
    return CartItemUpdateIdentity(
        productToken = productToken,
        productOptionToken = productOptionToken,
        productCollectionToken = productCollectionToken,
        brandToken = brandToken,
    )
}

private fun TestCartItem.updateIdentity(): CartItemUpdateIdentity {
    return CartItemUpdateIdentity(
        productToken = productToken.id,
        productOptionToken = productOptionToken.id,
        productCollectionToken = productCollectionToken?.id,
        brandToken = brandToken.id,
    )
}
