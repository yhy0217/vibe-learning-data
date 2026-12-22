package com.faire.carts

import com.faire.api.ApiException
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.issues.CartItemIssuesService
import com.faire.carts.issues.toCartItemsForValidation
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric
import com.faire.carts.metrics.CustomizationCartWriteValidationMetric.FailureReason
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.v2.CartRetailer
import com.faire.carts.validators.FreeDisplayCartItemsBulkValidator
import com.faire.carts.validators.ImageCustomizationOwnership
import com.faire.carts.validators.OpenSizingCartItemGrouping
import com.faire.carts.validators.OpenSizingCartItemQuantityChecker
import com.faire.carts.validators.OpenSizingSavedForLaterValidator
import com.faire.catalogs.products.ProductCustomizationDefaults.DEFAULT_RETAILER_INPUT_MAX_CHARS
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.filterNotNullKeys
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantSeverity
import com.faire.core.protos.LegacyCustomizationSupport
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.metrics.VerifyFreeDisplayPostUpdateMetric
import com.faire.persistence.WriteSession
import com.faire.product.CustomizationClientSupportResolver
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product
import com.faire.proto.data.Product.MerchandisingType.DISPLAY
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.service.LocalizedMessage
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)
private val customizationLogger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)
private val customizationSlowLogger = SlowLogger(customizationLogger)

@Singleton
internal class UpdateCartValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val wireAdapter: WireAdapter,
    private val freeDisplayCartItemsBulkValidator: FreeDisplayCartItemsBulkValidator,
    private val cartItemIssuesService: CartItemIssuesService,
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val customizationClientSupportResolver: CustomizationClientSupportResolver,
    invariantFactory: Invariant.Factory,
) {
    private val customizationInvariant = invariantFactory.create(customizationLogger)

    /**
     * Verify that any cart items that come from product options which are sold in open sizing meet the
     * minimum order quantity per style
     */
    fun verifyPerStyleMinOrderQuantity(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
    ) {
        val violations = OpenSizingCartItemQuantityChecker.validateChangingCartItemMinOrderQuantity(
            session = session,
            styleKeysByProductOptionToken = resolveStyleKeys(session, dbCartItems, productOptionTokenToProductOptions),
            dbCartItems = dbCartItems,
            changingCartItems = cartItems,
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
            productTokenToProducts = productTokenToProducts,
        )

        if (violations.isNotEmpty()) {
            // We only show an error for the first violation.
            val minQuantity = violations.first().minOrderQuantity
            throw CartServiceException(
                CartServiceException.Type.UNMET_MINIMUM_ORDER_QUANTITY,
                localizedMessage = LocalizedMessage("CartServiceException.UNMET_MINIMUM_ORDER_QUANTITY", minQuantity),
                debugMessage = "Unmet minimum order quantity violations: $violations",
            )
        }
    }

    /**
     * Rejects an update that would leave an open-sizing item's options with inconsistent `savedForLater` (such
     * mixed state makes the merged tile total disagree with the cart total; see FD-350894).
     */
    fun verifyOpenSizingSavedForLaterConsistency(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        cartItems: List<UpdateRequestCartItem>,
        inheritedSavedForLaterItems: Set<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
    ) {
        val openSizingItems = cartItems.filter {
            OpenSizingCartItemGrouping.isOpenSizingRequestItem(it, productOptionTokenToProductOptions, productTokenToProducts)
        }
        if (openSizingItems.isEmpty()) return

        // Cheap sound gate before the existing-row queries: a mix can only form if some option ends up saved.
        val anyExistingRowSaved = dbCartItems.any { it.savedForLater }
        val anyRequestSavesForLater = openSizingItems.any { it.savedForLater == true }
        if (!anyExistingRowSaved && !anyRequestSavesForLater) return

        val styleKeysByProductOptionToken =
            resolveStyleKeys(session, dbCartItems, productOptionTokenToProductOptions)
        val requestItemsByGroupKey = openSizingItems.groupBy {
            OpenSizingCartItemGrouping.groupKeyForRequestItemWithShipWindow(
                item = it,
                productOptionTokenToProductOptions = productOptionTokenToProductOptions,
                styleKeysByProductOptionToken = styleKeysByProductOptionToken,
            )
        }
        val existingRowsByGroupKey = OpenSizingCartItemGrouping
            .groupExistingNonPrepackRowsByGroupKey(
                session = session,
                dbCartItems = dbCartItems,
                styleKeysByProductOptionToken = styleKeysByProductOptionToken,
            )
            .mapValues { (_, rows) ->
                rows.map {
                    OpenSizingSavedForLaterValidator.ExistingOpenSizingRow(it.productOptionToken, it.savedForLater)
                }
            }

        val violation = OpenSizingSavedForLaterValidator.findViolations(
            openSizingRequestItemsByGroupKey = requestItemsByGroupKey,
            existingRowsByGroupKey = existingRowsByGroupKey,
            inheritedSavedForLaterItems = inheritedSavedForLaterItems,
        ).firstOrNull() ?: return

        throw ApiException.badRequest(
            "Inconsistent savedForLater across open-sizing options for this product",
            debugMessage = "product ${violation.cartItemGroupKey.productToken}, " +
                "styleKey ${violation.cartItemGroupKey.styleKey}, " +
                "resulting values ${violation.resultingSavedForLaterValues}",
        )
    }

    @Trace
    fun verifyFreeDisplaysPostUpdate(
        session: WriteSession,
        dbCartItems: Set<DbCartItem>,
        dbModifiedCartItems: Set<DbCartItem>,
        cartRetailer: CartRetailer?,
    ) {
        // Only check display products that were added to cart in this update
        val modifiedBrandTokens = dbModifiedCartItems.mapToSet { it.brandToken }
        val dbDisplayCartItems = dbCartItems.filter { dbCartItem ->
            dbCartItem.brandToken in modifiedBrandTokens && dbCartItem.isDisplayProduct()
        }

        if (dbDisplayCartItems.isEmpty()) return

        VerifyFreeDisplayPostUpdateMetric.trackExecutionTime {
            if (cartRetailer == null) {
                // TODO(PD): When is this possible? Replication lag?
                logger.warn("Cannot perform free display post update check without a retailer, skipping!")
                return@trackExecutionTime
            }

            // Filter down to only modified brand carts that contain a display product
            val dbCartItemsAffected = dbCartItems.filter { it.brandToken in modifiedBrandTokens }
            val cartItemsForValidationByToken = dbCartItemsAffected.toCartItemsForValidation(
                cartItemGroupKeyFactory = cartItemGroupKeyFactory,
                session = session,
                wireAdapter = wireAdapter,
            ).associateBy { it.token }

            val issues = freeDisplayCartItemsBulkValidator.validateAndCreateIssues(
                cartItemsToValidate = cartItemsForValidationByToken.values,
                cartItemSuperset = cartItemsForValidationByToken.values.toSet(),
                retailer = cartRetailer,
            )

            val newDisplayCartItemTokens = dbDisplayCartItems
                .filter { it in dbModifiedCartItems }
                .map { it.token }

            val issuesForExistingDisplayCartItemsByToken = issues
                .filterKeys { it !in newDisplayCartItemTokens }
                .mapValues { (_, issue) -> setOf(issue) }
                .toMutableMap()

            // Throw immediately if any of the new display cart items are invalid.
            // This is the case if the filtered list is smaller than the original list.
            if (issuesForExistingDisplayCartItemsByToken.size < issues.size) {
                logger.warn(
                    message = "Display product is invalid when added to cart, throwing!",
                    metadata = mapOf(
                        "issuesForExistingDisplayCartItemsByToken" to issuesForExistingDisplayCartItemsByToken,
                        "issues" to issues,
                    ),
                )
                throw CartServiceException(CartServiceException.Type.DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART)
            }

            // This loop ensures the second option here:
            //  1) Display products with an issue are persisted to the DB
            //  2) Display products without an issue have any existing issues cleared
            for (dbDisplayCartItem in dbDisplayCartItems) {
                issuesForExistingDisplayCartItemsByToken.computeIfAbsent(dbDisplayCartItem.token) { setOf() }
            }

            val cartItemsToIssues = issuesForExistingDisplayCartItemsByToken
                .mapKeys { (displayCartItemToken, _) -> cartItemsForValidationByToken.getValue(displayCartItemToken) }

            // Persist any issues with the display products and clear any stale issues
            // Note: This doesn't conflict with the existing `cartItemIssuesService.forceRefreshIssuesForCartItems` call
            //       because the only valid updates for display products are:
            //          1) Add to cart with quantity 1 (At which time they must meet the minimum or throw)
            //          2) Remove from cart with quantity 0 (At which time any issues found in this method are moot)
            cartItemIssuesService.persistCalculatedIssuesForItems(
                session = session,
                cartItemsToIssues = cartItemsToIssues,
            )
        }
    }

    @Trace
    fun verifyFreeDisplayInputs(
        session: WriteSession,
        existingDbCartItems: Collection<DbCartItem>,
        cartItemsToModify: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
    ) {
        val displayProductTokenToExistingCartItemToken = existingDbCartItems
            .filter { it.product.merchandisingType == Product.MerchandisingType.DISPLAY && it.quantity > 0L }
            .associate { it.productToken to it.token }

        freeDisplayCartItemsBulkValidator.modifiedItemsCheck(
            cartItemsToModify = cartItemsToModify,
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
            productTokenToProducts = productTokenToProducts,
            displayProductTokenToExistingCartItemTokens = displayProductTokenToExistingCartItemToken,
        )
    }

    /** All items in the same prepack must have the same currency.
     *  If they don't match either the prepack is misconfigured with different currency prices for each option,
     *  there's replication lag for the product option prices, or there's a bug */
    fun verifyPrepackCurrenciesMatch(
        session: WriteSession,
        cartItems: Set<DbCartItem>,
    ) {
        val itemsByCollection = cartItems.filter { it.productCollectionToken != null && it.hasPositiveQuantity }
            .groupBy { it.productCollectionToken }

        for ((productCollectionToken, items) in itemsByCollection) {
            require(
                items.all { it.currency == items.first().currency },
            ) {
                val tokensToCurrency = items.associateBy(
                    { it.token.id + "-" + it.productOptionToken.toString() },
                    { it.currency },
                )
                "Prepack $productCollectionToken option currencies do not match: $tokensToCurrency"
            }
        }
    }

    // Deleted products should not be added to cart
    // This check is bypassed for custom products and display products
    fun validateProductIsNotDeleted(
        product: CartProductForCartUpdate,
        productOption: CartProductOptionForCartUpdate,
    ) {
        if (!product.isDeleted && !productOption.isDeleted) return
        if (product.custom || product.merchandisingType == Product.MerchandisingType.DISPLAY) return

        throw ApiException.badRequest("Cannot add ${productOption.token} because it was deleted")
    }

    fun validateProductIsAvailableToRetailers(
        product: CartProductForCartUpdate,
        productOption: CartProductOptionForCartUpdate,
        allowUnpublished: Boolean = false,
    ) {
        rejectIfUnsupported(product.token, product.lifecycleState, allowUnpublished)
        rejectIfUnsupported(productOption.token, productOption.lifecycleState, allowUnpublished)
    }

    private fun rejectIfUnsupported(
        token: Token<*>,
        lifecycleState: Product.LifecycleState?,
        allowUnpublished: Boolean,
    ) {
        // Null lifecycleState is treated as available (legacy serialized rows).
        // TODO(FD-345359): backfill lifecycleState, then make non-nullable and drop this null branch.
        val rejected = lifecycleState == Product.LifecycleState.DRAFT ||
            (lifecycleState == Product.LifecycleState.UNPUBLISHED && !allowUnpublished)
        if (rejected) {
            throw ApiException.notFound(token, message = null)
        }
    }

    fun validateCustomizationTypesSupportedByClient(
        products: Iterable<CartProductForCartUpdate>,
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        existingPositiveQuantityItemKeys: Set<String>,
    ) {
        if (!customizationClientSupportResolver.isLegacyCustomizationClient()) return

        val addedProductTokens = cartItems
            .filter { it.quantity > 0L && it.createsNewCartItem(existingPositiveQuantityItemKeys) }
            .mapNotNullToSet { cartItem ->
                productOptionTokenToProductOptions[cartItem.productOptionToken]?.productToken
                    ?: cartItem.productToken
            }
        if (addedProductTokens.isEmpty()) return

        for (product in products) {
            if (product.token !in addedProductTokens) continue

            val activeTypes = product.customizations.filter { it.active }.map { it.type }
            if (!LegacyCustomizationSupport.supportsActiveTypes(activeTypes)) {
                recordCustomizationValidation(FailureReason.UNSUPPORTED_BY_CLIENT, unsupportedType(activeTypes))
                throw ApiException.badRequest(
                    stringTranslator.get("cart.errors.customization_not_supported_by_app", product.name),
                )
            }
        }
    }

    private fun UpdateRequestCartItem.createsNewCartItem(existingPositiveQuantityItemKeys: Set<String>): Boolean =
        customizations.any { it.token == null } || getCartItemKey() !in existingPositiveQuantityItemKeys

    private fun unsupportedType(activeTypes: List<CustomizationType?>): CustomizationType? =
        if (activeTypes.all { it == CustomizationType.TEXT }) {
            CustomizationType.TEXT
        } else {
            activeTypes.first { it != CustomizationType.TEXT }
        }

    fun validateRequiredCustomizations(
        products: Iterable<CartProductForCartUpdate>,
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
    ) {
        val cartItemsByProductToken = cartItems
            .groupBy { cartItem ->
                productOptionTokenToProductOptions[cartItem.productOptionToken]?.productToken
                    ?: cartItem.productToken
            }
            .filterNotNullKeys()

        for (product in products) {
            val cartItemsForProduct = cartItemsByProductToken[product.token] ?: continue
            val productCustomizationsByToken = product.customizations.associateBy { it.token }
            val requiredCustomizationTokens = product.customizations
                .filter { it.required }
                .map { it.token }
            val allOrNoneCustomizations = product.customizations
                .filter { it.active }
                .takeIf { it.size > 1 }
                .orEmpty()

            for (cartItem in cartItemsForProduct) {
                if (cartItem.quantity == 0L) continue
                val missingRequiredCustomizationToken = requiredCustomizationTokens.firstOrNull { requiredToken ->
                    val productCustomization = productCustomizationsByToken[requiredToken]
                    cartItem.customizations.none { itemCustomization ->
                        itemCustomization.productCustomizationToken?.toToken<PRODUCT_CUSTOMIZATION>() == requiredToken &&
                            itemCustomization.hasAnswer(productCustomization?.type)
                    }
                }
                if (missingRequiredCustomizationToken != null) {
                    throw ApiException.badRequest(
                        stringTranslator.get(
                            "cart.errors.missing_required_customization",
                            product.name,
                        ),
                    )
                }

                val answeredTokens = cartItem.customizations.mapNotNullToSet { itemCustomization ->
                    itemCustomization.productCustomizationToken
                        ?.toToken<PRODUCT_CUSTOMIZATION>()
                        ?.takeIf { itemCustomization.hasAnswer(productCustomizationsByToken[it]?.type) }
                }
                val unanswered = allOrNoneCustomizations.filter { it.token !in answeredTokens }
                if (unanswered.isNotEmpty() && unanswered.size < allOrNoneCustomizations.size) {
                    recordCustomizationValidation(
                        FailureReason.INCOMPLETE_CUSTOMIZATION,
                        unanswered.first().type,
                    )
                    throw ApiException.badRequest(
                        stringTranslator.get("cart.errors.incomplete_customization", product.name),
                    )
                }

                for (itemCustomization in cartItem.customizations) {
                    val productCustomizationToken = itemCustomization.productCustomizationToken
                        ?.toToken<PRODUCT_CUSTOMIZATION>()
                        ?: continue
                    val productCustomization = productCustomizationsByToken[productCustomizationToken]
                    if (productCustomization == null) {
                        customizationInvariant.recordInvariantViolationWithKey(
                            key = "customization-answer-unknown-definition",
                            message = "Item customization answer references a customization absent from its product",
                            severity = InvariantSeverity.WARN,
                            logMetadata = CustomLogDetails.metadata(
                                "productToken" to product.token.id,
                                "productCustomizationToken" to productCustomizationToken.id,
                            ),
                        )
                        continue
                    }
                    validateCustomizationValue(product, productCustomization, itemCustomization)
                }
            }
        }
    }

    fun validateImageCustomizationOwnership(
        products: Iterable<CartProductForCartUpdate>,
        cartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        ownership: ImageCustomizationOwnership,
        customizationValuesValidated: Boolean,
    ) {
        val productsByToken = products.associateBy { it.token }
        for (cartItem in cartItems) {
            val productOption = productOptionTokenToProductOptions[cartItem.productOptionToken]
            val productToken = productOption?.productToken ?: cartItem.productToken
            for (itemCustomization in cartItem.customizations) {
                val fileToken = itemCustomization.fileToken ?: continue
                if (ownership.isOwned(itemCustomization, productOption?.brandToken)) {
                    val validatedCustomization = productsByToken[productToken]
                        ?.customizations
                        ?.firstOrNull { it.token.id == itemCustomization.productCustomizationToken }
                    if (customizationValuesValidated && cartItem.quantity != 0L && validatedCustomization != null) {
                        recordCustomizationValidation(FailureReason.NONE, validatedCustomization.type)
                    }
                    continue
                }

                val productName = productsByToken[productToken]?.name.orEmpty()
                customizationLogger.warn(
                    "Rejected an image customization whose file is not owned by the cart's retailer or brand",
                    CustomLogDetails.metadata(
                        "retailerToken" to ownership.retailerToken?.id.orEmpty(),
                        "fileToken" to fileToken,
                        "ownerUserToken" to ownership.ownerUserToken(fileToken)?.id.orEmpty(),
                    ),
                )
                recordCustomizationValidation(
                    FailureReason.FILE_NOT_OWNED,
                    products.customizationType(itemCustomization.productCustomizationToken),
                )
                throw ApiException.badRequest(
                    stringTranslator.get("cart.errors.customization_missing_file", productName),
                )
            }
        }
    }

    private fun validateCustomizationValue(
        product: CartProductForCartUpdate,
        productCustomization: CartProductCustomization,
        itemCustomization: ItemCustomization,
    ) {
        val declaredType = itemCustomization.type
        if (productCustomization.type != null && declaredType != null && declaredType != productCustomization.type) {
            recordCustomizationValidation(FailureReason.TYPE_MISMATCH, productCustomization.type)
            throw ApiException.badRequest(
                stringTranslator.get("cart.errors.customization_type_mismatch", product.name),
            )
        }

        when (productCustomization.type) {
            CustomizationType.TEXT -> {
                val value = itemCustomization.value_
                if (productCustomization.required && value.isNullOrBlank()) {
                    recordCustomizationValidation(FailureReason.TEXT_REQUIRED, productCustomization.type)
                    throw ApiException.badRequest(
                        stringTranslator.get("cart.errors.customization_text_required", product.name),
                    )
                }
                val maxChars = productCustomization.retailerInputMaxChars ?: DEFAULT_RETAILER_INPUT_MAX_CHARS
                if (value != null && value.codePointCount(0, value.length) > maxChars) {
                    recordCustomizationValidation(FailureReason.TEXT_TOO_LONG, productCustomization.type)
                    throw ApiException.badRequest(
                        stringTranslator.get(
                            "cart.errors.customization_text_too_long",
                            product.name,
                            maxChars,
                        ),
                    )
                }
            }
            CustomizationType.LIST -> {
                val allowedValueToken = itemCustomization.allowedValueToken
                    ?.toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
                val activeAllowedValueTokens = productCustomization.activeAllowedValueTokens ?: setOf()
                if (allowedValueToken == null || allowedValueToken !in activeAllowedValueTokens) {
                    recordCustomizationValidation(FailureReason.INVALID_ALLOWED_VALUE, productCustomization.type)
                    throw ApiException.badRequest(
                        stringTranslator.get("cart.errors.customization_invalid_allowed_value", product.name),
                    )
                }
            }
            CustomizationType.IMAGE -> {
                val fileToken = itemCustomization.fileToken?.toTokenOrNull<IMAGE>()
                if (fileToken == null) {
                    recordCustomizationValidation(FailureReason.MISSING_FILE, productCustomization.type)
                    throw ApiException.badRequest(
                        stringTranslator.get("cart.errors.customization_missing_file", product.name),
                    )
                }
            }
            // Legacy pre-CG-3777 snapshot: type is unknown, so only the type-independent required check applies.
            null -> {
                customizationSlowLogger.warn(
                    key = "customization-legacy-untyped-answer",
                    messageSupplier = { "Validated a customization answer against an untyped legacy definition" },
                    metadataSupplier = {
                        CustomLogDetails.metadata(
                            "productToken" to product.token.id,
                            "productCustomizationToken" to productCustomization.token.id,
                        )
                    },
                )
                if (productCustomization.required && !itemCustomization.hasAnswer(productCustomization.type)) {
                    recordCustomizationValidation(FailureReason.TEXT_REQUIRED, productCustomization.type)
                    throw ApiException.badRequest(
                        stringTranslator.get("cart.errors.customization_text_required", product.name),
                    )
                }
            }
        }
        if (itemCustomization.fileToken == null) {
            recordCustomizationValidation(FailureReason.NONE, productCustomization.type)
        }
    }

    private fun recordCustomizationValidation(failureReason: FailureReason, customizationType: CustomizationType?) {
        CustomizationCartWriteValidationMetric.record(
            failureReason = failureReason,
            customizationType = customizationType,
            requestInformation = actionScopedRequestInformation.getIfInScope(),
        )
    }

    private fun Iterable<CartProductForCartUpdate>.customizationType(
        productCustomizationToken: String?,
    ): CustomizationType? = flatMap { it.customizations }.firstOrNull { it.token.id == productCustomizationToken }?.type

    /**
     * Style keys for every option this validation compares: the rows already in the cart plus the options the
     * request names. Both sides have to come from one resolution, because the derivation falls back per
     * product and a request-side key built from a different batch would stop matching its existing rows.
     *
     * The legacy value handed over is what each side grouped on before the switch existed -- the English style
     * name -- so with the switch off the keys are the ones this validation has always produced.
     */
    private fun resolveStyleKeys(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        return cartItemGroupKeyFactory.styleKeysFromSessionWithEnglishStyleNameOverride(
            session = session,
            productOptionTokens = dbCartItems.mapToSet { it.productOptionToken },
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
        )
    }
}

private fun DbCartItem.isDisplayProduct(): Boolean = product.merchandisingType == Product.MerchandisingType.DISPLAY && quantity > 0L

private fun ItemCustomization.hasAnswer(type: CustomizationType?): Boolean = when (type) {
    CustomizationType.TEXT -> !value_.isNullOrBlank()
    CustomizationType.LIST -> allowedValueToken != null
    CustomizationType.IMAGE -> fileToken != null
    null -> !value_.isNullOrBlank() || allowedValueToken != null || fileToken != null
}
