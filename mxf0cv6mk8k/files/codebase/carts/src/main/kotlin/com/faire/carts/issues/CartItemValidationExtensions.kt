package com.faire.carts.issues

import com.faire.address.Country
import com.faire.carts.CartItemCustomizationKey
import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.DbBrand
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbItemCustomization
import com.faire.carts.persistence.DbProductOption
import com.faire.carts.persistence.DbProductOptionInventoryUnit
import com.faire.carts.persistence.DbProductOptionLocalizedVariationFieldsTable
import com.faire.carts.persistence.DbProductOptionPrice
import com.faire.carts.persistence.DbProductTesterPrice
import com.faire.carts.persistence.DbRetailer
import com.faire.carts.persistence.DbTaxonomyType
import com.faire.carts.persistence.ProductCustomizationContentHashQueries
import com.faire.carts.persistence.ProductCustomizationQueries
import com.faire.carts.persistence.ProductOptionInventoryUnitQueries
import com.faire.carts.persistence.ProductOptionLocalizedVariationFieldsQueries
import com.faire.carts.persistence.ProductOptionPriceQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.carts.persistence.ProductQueries
import com.faire.carts.persistence.ProductTesterPriceQueries
import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.ProductForValidation
import com.faire.carts.validators.ProductOptionForValidation
import com.faire.carts.validators.RetailerForValidation
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.ItemCustomization
import com.faire.yawn.project.YawnProjections

internal fun DbRetailer.toRetailerForValidation(): RetailerForValidation {
    return RetailerForValidation(
        token = token,
        country = country,
        currency = currencyUnit,
        identityConfirmed = identityConfirmed,
        emailAddress = ownerUser?.emailAddress?.emailAddress,
        localeKey = ownerUser?.localeKey,
    )
}

internal fun DbItemCustomization.toCartItemCustomizationKey(): CartItemCustomizationKey {
    return CartItemCustomizationKey(
        customizationValue = value,
        productCustomizationToken = productCustomizationToken,
        fileToken = fileToken,
        allowedValueToken = allowedValueToken,
    )
}

/**
 * [styleKey] is resolved for the whole batch by the caller, through
 * [com.faire.carts.CartItemGroupKeyFactory]. It cannot be resolved here: the derivation falls back per
 * product, so an item resolved on its own cannot see whether a sibling option of its product is unreplicated.
 */
/** The style name this item grouped on before the derived style key; the factory's fallback tier. */
internal fun DbCartItem.legacyStyleName(): String? =
    productOption.localizedVariationFields.firstOrNull { it.cid.localeId == ENGLISH }?.styleName?.nullIfEmpty()

internal fun DbCartItem.toCartItemForValidation(
    wireAdapter: WireAdapter,
    styleKey: String?,
    contentHashesByProductCustomizationToken: Map<Token<PRODUCT_CUSTOMIZATION>, String>,
    activeRequiredProductCustomizationTokens: List<Token<TokenType.PRODUCT_CUSTOMIZATION>>? = null,
): CartItemForValidation {
    return CartItemForValidation(
        token = token,
        version = version,
        cartToken = cart.token,
        brandToken = brand.token,
        brandCartToken = brandCartToken,
        retailerToken = cart.retailerToken,
        brandIsActive = brand.active,
        brandShipsFromCountry = brand.shipsFromCountry(),
        product = ProductForValidation(
            token = product.token,
            name = product.name,
            isForSale = product.isForSale,
            isSalesPaused = product.isSalesPaused,
            isOpenSizing = product.isOpenSizing(),
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
            unitMultiplier = product.unitMultiplier,
            requiredCustomizationTokens = activeRequiredProductCustomizationTokens
                ?: product.getActiveCustomizations().filter { it.required }.map { it.token },
            taxonomyTypeToken = product.taxonomyTypeToken,
            taxonomyTypeName = product.taxonomyType?.getLocalizedName(),
            minOrderQuantity = product.minOrderQuantity,
            perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
            testerPrices = product.testerPrices.map { wireAdapter.toWire(it) },
            merchandisingType = product.merchandisingType,
        ),
        productOption = ProductOptionForValidation(
            token = productOption.token,
            brandToken = brand.token,
            isForSale = productOption.isForSale,
            isSalesPaused = productOption.isSalesPaused,
            isPreorder = productOption.isPreorder(),
            availableUnits = productOption.availableUnits,
            hasTesters = productOption.hasTesters == true,
            prices = productOption.prices.map { wireAdapter.toWire(it) },
            styleKey = styleKey,
        ),
        productCollectionToken = productCollection?.token,
        isPrePack = productCollection?.isPrePack == true,
        isPartOfCollection = productCollection != null,
        quantity = quantity,
        includesTester = includesTester,
        testerPriceCents = testerPriceCents,
        customizations = customizations.map { wireAdapter.toWire(it) },
        appliedCustomizations = appliedCustomizations.map {
            it.toCartProductCustomization(wireAdapter, contentHash = contentHashesByProductCustomizationToken[it.token])
        },
        answeredCustomizationContentHashes = customizations.answeredContentHashes(),
        singleItemPrice = singleItemPrice,
        savedForLater = brandCart.state == BrandCart.State.SAVED_FOR_LATER,
        hasPositiveQuantity = hasPositiveQuantity,
        staleEntityToken = token,
        staleEntityVersion = version,
    )
}

internal fun Collection<DbCartItem>.toCartItemsForValidation(
    session: ReadSession,
    wireAdapter: WireAdapter,
    cartItemGroupKeyFactory: CartItemGroupKeyFactory,
    staleEntityTokenByCartItem: Map<Token<TokenType.CART_ITEM>, Token<*>> = mapOf(),
    staleEntityVersionByCartItem: Map<Token<TokenType.CART_ITEM>, Long> = mapOf(),
): List<CartItemForValidation> {
    val productTokens = this.map { it.productToken }
    val productOptionTokens = this.map { it.productOptionToken }
    val dbCustomizationsByProductToken = ProductCustomizationQueries
        .getProductCustomizationsDataForCartItemIssuesValidation(session, productTokens)
        .groupBy { it.productToken }
    val contentHashesByProductCustomizationToken = ProductCustomizationContentHashQueries
        .findContentHashesByProductCustomizationToken(
            session,
            dbCustomizationsByProductToken.values.flatten().map { it.token },
        )

    val dbProductTesterPricesByProductToken =
        ProductTesterPriceQueries.getProductTesterPricesForCartItemIssuesValidation(session, productTokens)

    val dbAvailableUnitsByProductOptionToken =
        ProductOptionInventoryUnitQueries.getAvailableUnitsForCartItemIssuesValidation(session, productOptionTokens)

    val dbPricesByProductOptionToken =
        ProductOptionPriceQueries.getProductOptionPricesForCartItemIssuesValidation(session, productOptionTokens)

    val dbLocalizedVariationFieldsByProductOptionToken = session
        .createYawnCriteria(DbProductOptionLocalizedVariationFieldsTable) { localizedVariationField ->
            addIn(localizedVariationField.cid.productOptionToken, productOptionTokens)
        }.list().groupBy { it.cid.productOptionToken }

    val styleKeysByProductOptionToken = cartItemGroupKeyFactory.styleKeysFromSession(
        session = session,
        legacyStyleNamesByProductOptionToken = dbLocalizedVariationFieldsByProductOptionToken
            .mapValues { (_, fields) ->
                fields.firstOrNull { it.cid.localeId == ENGLISH }?.styleName?.nullIfEmpty()
            },
    )

    return this.map { dbCartItem ->
        val dbProductCustomizations = dbCustomizationsByProductToken.getOrElse(dbCartItem.productToken) { listOf() }
        val dbProductTesterPrices = dbProductTesterPricesByProductToken.getOrElse(dbCartItem.productToken) { listOf() }
        val dbProductAvailableUnits = dbAvailableUnitsByProductOptionToken
            .getOrElse(dbCartItem.productOptionToken) { listOf() }
        val dbProductOptionPrices = dbPricesByProductOptionToken.getOrElse(dbCartItem.productOptionToken) { listOf() }

        CartItemForValidation(
            token = dbCartItem.token,
            version = dbCartItem.version,
            cartToken = dbCartItem.cart.token,
            brandToken = dbCartItem.brand.token,
            brandCartToken = dbCartItem.brandCartToken,
            retailerToken = dbCartItem.cart.retailerToken,
            brandIsActive = dbCartItem.brand.active,
            brandShipsFromCountry = dbCartItem.brand.shipsFromCountry(),
            product = ProductForValidation(
                token = dbCartItem.product.token,
                name = dbCartItem.product.name,
                isForSale = dbCartItem.product.isForSale,
                isSalesPaused = dbCartItem.product.isSalesPaused,
                isOpenSizing = dbCartItem.product.isOpenSizing(),
                allowSalesWhenOutOfStock = dbCartItem.product.allowSalesWhenOutOfStock,
                unitMultiplier = dbCartItem.product.unitMultiplier,
                requiredCustomizationTokens = dbProductCustomizations.filter { it.required }.map { it.token },
                taxonomyTypeToken = dbCartItem.product.taxonomyTypeToken,
                taxonomyTypeName = dbCartItem.product.taxonomyType?.getLocalizedName(),
                minOrderQuantity = dbCartItem.product.minOrderQuantity,
                perStyleMinOrderQuantity = dbCartItem.product.perStyleMinOrderQuantity,
                testerPrices = dbProductTesterPrices.map { wireAdapter.toWire(it) },
                merchandisingType = dbCartItem.product.merchandisingType,
            ),
            productOption = ProductOptionForValidation(
                token = dbCartItem.productOption.token,
                brandToken = dbCartItem.brand.token,
                isForSale = dbCartItem.productOption.isForSale,
                isSalesPaused = dbCartItem.productOption.isSalesPaused,
                isPreorder = dbCartItem.productOption.isPreorder(),
                availableUnits = DbProductOption.getAvailableUnits(dbProductAvailableUnits),
                hasTesters = dbCartItem.productOption.hasTesters == true,
                prices = dbProductOptionPrices.map { wireAdapter.toWire(it) },
                styleKey = styleKeysByProductOptionToken[dbCartItem.productOptionToken],
            ),
            productCollectionToken = dbCartItem.productCollection?.token,
            isPrePack = dbCartItem.productCollection?.isPrePack == true,
            isPartOfCollection = dbCartItem.productCollection != null,
            quantity = dbCartItem.quantity,
            includesTester = dbCartItem.includesTester,
            testerPriceCents = dbCartItem.testerPriceCents,
            customizations = dbCartItem.customizations.map { wireAdapter.toWire(it) },
            appliedCustomizations = dbCartItem.getAppliedCustomizations(dbProductCustomizations)
                .map {
                    it.toCartProductCustomization(
                        wireAdapter,
                        contentHash = contentHashesByProductCustomizationToken[it.token],
                    )
                },
            answeredCustomizationContentHashes = dbCartItem.customizations.answeredContentHashes(),
            singleItemPrice = dbCartItem.singleItemPrice,
            savedForLater = dbCartItem.brandCart.state == BrandCart.State.SAVED_FOR_LATER,
            hasPositiveQuantity = dbCartItem.hasPositiveQuantity,
            // use token and version of the cartItem if none are provided
            staleEntityToken = staleEntityTokenByCartItem[dbCartItem.token] ?: dbCartItem.token,
            staleEntityVersion = staleEntityVersionByCartItem[dbCartItem.token] ?: dbCartItem.version,
        )
    }
}

internal data class CartItemStockPriceDataForValidation(
    val testerPricesByProductToken: Map<Token<PRODUCT>, List<DbProductTesterPrice>>,
    val availableUnitsByProductOptionToken: Map<Token<PRODUCT_OPTION>, List<DbProductOptionInventoryUnit>>,
    val pricesByProductOptionToken: Map<Token<PRODUCT_OPTION>, List<DbProductOptionPrice>>,
)

internal fun List<CartItemDataForValidation>.loadStockPriceDataForValidation(
    session: ReadSession,
): CartItemStockPriceDataForValidation {
    val productTokens = this.mapToSet { it.productToken }
    val productOptionTokens = this.mapToSet { it.productOptionToken }
    return CartItemStockPriceDataForValidation(
        testerPricesByProductToken = ProductTesterPriceQueries
            .getProductTesterPricesForCartItemIssuesValidation(session, productTokens),
        availableUnitsByProductOptionToken = ProductOptionInventoryUnitQueries
            .getAvailableUnitsForCartItemIssuesValidation(session, productOptionTokens),
        pricesByProductOptionToken = ProductOptionPriceQueries
            .getProductOptionPricesForCartItemIssuesValidation(session, productOptionTokens),
    )
}

internal fun List<CartItemDataForValidation>.toCartItemsForValidationOptimized(
    session: ReadSession,
    wireAdapter: WireAdapter,
    cartItemGroupKeyFactory: CartItemGroupKeyFactory,
    retailerToken: Token<RETAILER>,
    brandsByToken: Map<Token<BRAND>, BrandQueries.BrandDataForCartItemIssuesValidation>,
    productsByToken: Map<Token<PRODUCT>, ProductQueries.ProductDataForCartItemIssuesValidation>,
    productOptionsByToken: Map<Token<PRODUCT_OPTION>, ProductOptionQueries.ProductOptionDataForCartItemIssuesValidation>,
    itemCustomizationsByCartItemToken: Map<Token<CART_ITEM>, List<ItemCustomization>>,
    answeredCustomizationContentHashesByCartItemToken: Map<Token<CART_ITEM>, Map<Token<PRODUCT_CUSTOMIZATION>, String>>,
    stockPriceData: CartItemStockPriceDataForValidation,
    staleEntityTokenByCartItem: Map<Token<CART_ITEM>, Token<*>> = mapOf(),
    staleEntityVersionByCartItem: Map<Token<CART_ITEM>, Long> = mapOf(),
): List<CartItemForValidation> {
    val (productTesterPricesByProductToken, availableUnitsByProductOptionToken, pricesByProductOptionToken) = stockPriceData

    // Extract tokens for querying additional data
    val productTokens = this.mapToSet { it.productToken }
    val productOptionTokens = this.mapToSet { it.productOptionToken }
    val brandCartTokens = this.mapNotNullToSet { it.brandCartToken }

    // Query additional data
    val productCustomizationsByProductToken = ProductCustomizationQueries
        .getProductCustomizationsDataForCartItemIssuesValidation(session, productTokens)
        .groupBy { it.productToken }
    val contentHashesByProductCustomizationToken = ProductCustomizationContentHashQueries
        .findContentHashesByProductCustomizationToken(
            session,
            productCustomizationsByProductToken.values.flatten().map { it.token },
        )

    val localizedVariationFieldsByProductOptionToken = ProductOptionLocalizedVariationFieldsQueries.getStyleNameByProductOptionTokens(
        session = session,
        productOptionTokens = productOptionTokens.toSet(),
    )

    val styleKeysByProductOptionToken = cartItemGroupKeyFactory.styleKeysFromSession(
        session = session,
        legacyStyleNamesByProductOptionToken = localizedVariationFieldsByProductOptionToken
            .mapValues { it.value?.nullIfEmpty() },
    )

    val brandCartStatesByToken = if (brandCartTokens.isNotEmpty()) {
        session.createYawnProjectedCriteria(DbBrandCartTable) { brandCart ->
            addIn(brandCart.token, brandCartTokens)
            project(YawnProjections.pair(brandCart.token, brandCart.state))
        }.list().associate { it.first to it.second }
    } else {
        mapOf()
    }

    // Build CartItemForValidation objects
    return this.map { cartItemData ->
        val brand = brandsByToken.getValue(cartItemData.brandToken)
        val product = productsByToken.getValue(cartItemData.productToken)
        val productOption = productOptionsByToken.getValue(cartItemData.productOptionToken)

        val productTesterPrices = productTesterPricesByProductToken.getOrElse(cartItemData.productToken) { listOf() }
        val availableUnits = availableUnitsByProductOptionToken.getOrElse(cartItemData.productOptionToken) { listOf() }
        val prices = pricesByProductOptionToken.getOrElse(cartItemData.productOptionToken) { listOf() }
        val productCustomizations = productCustomizationsByProductToken.getOrElse(cartItemData.productToken) { listOf() }
        val styleKey = styleKeysByProductOptionToken[cartItemData.productOptionToken]
        val itemCustomizations = itemCustomizationsByCartItemToken.getOrElse(cartItemData.token) { listOf() }
        val appliedProductCustomizationTokens = itemCustomizations
            .mapToSet { it.productCustomizationToken!!.toToken<PRODUCT_CUSTOMIZATION>() }
        val savedForLater = cartItemData.brandCartToken?.let {
            brandCartStatesByToken[it] == BrandCart.State.SAVED_FOR_LATER
        } ?: false

        CartItemForValidation(
            token = cartItemData.token,
            version = cartItemData.version,
            cartToken = cartItemData.cartToken,
            brandToken = cartItemData.brandToken,
            brandCartToken = cartItemData.brandCartToken,
            retailerToken = retailerToken,
            brandIsActive = brand.active,
            brandShipsFromCountry = brand.shipsFromCountry(),
            product = ProductForValidation(
                token = product.token,
                name = product.name,
                isForSale = product.isForSale(),
                isSalesPaused = product.isSalesPaused(),
                isOpenSizing = product.isOpenSizing(),
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock,
                unitMultiplier = product.unitMultiplier,
                requiredCustomizationTokens = productCustomizations.filter { it.required }.map { it.token },
                taxonomyTypeToken = product.taxonomyTypeToken,
                taxonomyTypeName = product.taxonomyTypeName,
                minOrderQuantity = product.minOrderQuantity,
                perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
                testerPrices = productTesterPrices.map { wireAdapter.toWire(it) },
                merchandisingType = product.merchandisingType,
            ),
            productOption = ProductOptionForValidation(
                token = productOption.token,
                brandToken = productOption.brandToken,
                isForSale = productOption.isForSale(),
                isSalesPaused = productOption.isSalesPaused(),
                isPreorder = productOption.isPreorder(),
                availableUnits = DbProductOption.getAvailableUnits(availableUnits),
                hasTesters = productOption.hasTesters == true,
                prices = prices.map { wireAdapter.toWire(it) },
                styleKey = styleKey,
            ),
            productCollectionToken = cartItemData.productCollectionToken,
            isPrePack = cartItemData.isPrePack(),
            isPartOfCollection = cartItemData.productCollectionToken != null,
            quantity = cartItemData.quantity,
            includesTester = cartItemData.includesTester,
            testerPriceCents = cartItemData.testerPriceCents,
            customizations = itemCustomizations,
            appliedCustomizations = productCustomizations
                .asSequence()
                .filter { it.token in appliedProductCustomizationTokens }
                .map {
                    it.toCartProductCustomization(
                        wireAdapter,
                        contentHash = contentHashesByProductCustomizationToken[it.token],
                    )
                }
                .toList(),
            answeredCustomizationContentHashes = answeredCustomizationContentHashesByCartItemToken
                .getOrElse(cartItemData.token) { mapOf() },
            singleItemPrice = moneyOf(cartItemData.priceCents, cartItemData.currency),
            savedForLater = savedForLater,
            hasPositiveQuantity = cartItemData.hasPositiveQuantity,
            staleEntityToken = staleEntityTokenByCartItem[cartItemData.token] ?: cartItemData.token,
            staleEntityVersion = staleEntityVersionByCartItem[cartItemData.token] ?: cartItemData.version,
        )
    }
}

private fun DbTaxonomyType.getLocalizedName(): String? {
    return this.name // TODO(orkhan): Do we need to localize this? The BE implementation seems to always rely on English.
}

private fun DbBrand.shipsFromCountry(): Country {
    return shipsFrom ?: shippingAddress?.country ?: basedIn ?: Country.USA
}

private fun Collection<DbItemCustomization>.answeredContentHashes(): Map<Token<PRODUCT_CUSTOMIZATION>, String> =
    mapNotNull { answer ->
        answer.productCustomizationContentHash?.let { answer.productCustomizationToken to it }
    }.toMap()
