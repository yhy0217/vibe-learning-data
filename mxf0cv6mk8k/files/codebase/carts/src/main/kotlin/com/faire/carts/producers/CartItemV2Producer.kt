package com.faire.carts.producers

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.CartItemGroupKey
import com.faire.carts.CartPrepackDataFetcher
import com.faire.carts.producers.qualifiers.ShowVerticalImagery
import com.faire.carts.v2.CartBadgeListProcessor
import com.faire.carts.v2.CartItemV2Enhancer
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.convertAdditionalCharge
import com.faire.carts.v2.partitionPrepacksAndOpenSizingItems
import com.faire.carts.validators.OpenSizingMinOrderQuantityResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.money.div
import com.faire.core.money.moneyOf
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.core.protos.getIdentifyingCartItem
import com.faire.core.protos.getNonReturnableReasonData
import com.faire.core.session.CurrentUser
import com.faire.images.to1x1Image
import com.faire.images.to3x4Image
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.AutoCapitalization
import com.faire.product_listing_quality.suggestion.CartProductExperimentationDecorator
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.badges.BadgeList
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import kotlin.math.max

@Singleton
internal class CartItemV2Producer @Inject internal constructor(
    private val moneyChanger: MoneyChanger,
    private val cartPrepackDataFetcher: CartPrepackDataFetcher,
    private val cartItemV2Enhancer: CartItemV2Enhancer,
    private val cartBadgeListProcessor: CartBadgeListProcessor,
    private val stringTranslator: StringTranslator,
    private val productExperimentationDecorator: CartProductExperimentationDecorator,
    private val prepackPriceCalculator: PrepackPriceCalculator,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        @CurrentUser currencyUnit: CurrencyUnit,
        cartItems: List<CartItem>,
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        productContentSuggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
        badgeListByRenderingConfigAndProductToken: Map<Pair<LegacyRenderingConfig, Token<PRODUCT>>, BadgeList>,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
        autoCapitalization: AutoCapitalization,
        @ShowVerticalImagery showVerticalImageryByBrand: Map<Token<BRAND>, Boolean>,
        partition: CartItemPartition,
        openSizingStyleKeys: OpenSizingStyleKeys,
    ): List<CartItemV2> {
        val retailerToken = cartRetailer.token
        val badgesByProduct = badgeListByRenderingConfigAndProductToken.mapKeys { it.key.second }
            .mapValues { cartBadgeListProcessor.getBadgeListForCartItem(it.value) }

        val (singleCartItems, cartItemsByCollectionToken, cartItemsByStyleWithOptionShipDates) =
            cartItems.partitionPrepacksAndOpenSizingItems(
                products = cartProducts,
                productOptions = cartProductOptions,
                styleKeysByProductOptionToken = openSizingStyleKeys.byProductOptionToken,
            )

        val cartItemTokensByGroupKeyNoShipWindow = cartItemsByStyleWithOptionShipDates
            .mapValues { entry -> entry.value.map { it.token!! } }
            .flatMap { entry ->
                entry.value.map { tokenString -> entry.key.stripShippingWindow() to tokenString }
            }
            .groupBy({ it.first }, { it.second })

        val optionImageCartItemTokens = mutableSetOf<String>()
        val prepackCartItemsV2 = if (cartItemsByCollectionToken.isNotEmpty()) {
            mergePrepackCartItemsToCartItemsV2(
                cartItemsByCollectionToken = cartItemsByCollectionToken,
                products = cartProducts,
                productOptions = cartProductOptions,
                badgesByProduct = badgesByProduct,
                currency = currencyUnit,
                optionImageCartItemTokens = optionImageCartItemTokens,
            )
        } else {
            listOf()
        }

        val openSizingCartItemsV2 = if (cartItemsByStyleWithOptionShipDates.isNotEmpty()) {
            mergeOpenSizingCartItemsToCartItemsV2(
                cartItemsByStyle = cartItemsByStyleWithOptionShipDates,
                cartItemTokensByGroupKeyNoShipWindow = cartItemTokensByGroupKeyNoShipWindow,
                products = cartProducts,
                productOptions = cartProductOptions,
                currency = currencyUnit,
                badgesByProduct = badgesByProduct,
                partition = partition,
                optionImageCartItemTokens = optionImageCartItemTokens,
            )
        } else {
            listOf()
        }

        val singleCartItemsV2 = singleCartItems.map { cartItem ->
            val productOption = cartProductOptions.getValue(cartItem.productOptionToken!!.toToken())
            if (productOption.bestImage != null) {
                cartItem.token?.let(optionImageCartItemTokens::add)
            }
            createCartItemV2(
                cartItem = cartItem,
                product = cartProducts.getValue(cartItem.productToken!!.toToken()),
                productOption = productOption,
                badgesByProduct = badgesByProduct,
                currency = currencyUnit,
            )
        }
        val allCartItems = (prepackCartItemsV2 + openSizingCartItemsV2 + singleCartItemsV2)

        val allCartItemsWithOptimizedUrl = allCartItems.map { item ->
            val brandToken = item.brandToken?.toToken<BRAND>() ?: return@map item
            if (showVerticalImageryByBrand[brandToken] == true) {
                item.copy(image = item.image?.to3x4Image())
            } else {
                item.copy(image = item.image?.to1x1Image())
            }
        }

        // Decoration must run AFTER enhancement: CartItemV2Enhancer rewrites `name` from
        // autoCapitalization.capitalize(productToken).name, which is keyed by product token and
        // would otherwise overwrite any title suggestion the experimentation decorator applied.
        val enhancedCartItems = cartItemV2Enhancer.enhance(
            cartItemsV2 = allCartItemsWithOptimizedUrl,
            badgesByProduct = badgesByProduct,
            currency = currencyUnit,
            retailerToken = retailerToken,
            autoCapitalization = autoCapitalization,
            brandProductPromoPriceCalculator = brandProductPromoPriceCalculator,
        )

        val optionImageIndices = enhancedCartItems.indices
            .filterTo(mutableSetOf()) { enhancedCartItems[it].token in optionImageCartItemTokens }

        return productExperimentationDecorator.decorate(
            items = enhancedCartItems,
            suggestions = productContentSuggestions,
            showVerticalImageryByBrand = showVerticalImageryByBrand,
            optionImageIndices = optionImageIndices,
        )
    }

    private fun mergeOpenSizingCartItemsToCartItemsV2(
        cartItemsByStyle: Map<CartItemGroupKey, List<CartItem>>,
        cartItemTokensByGroupKeyNoShipWindow: Map<CartItemGroupKey, List<String>>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        currency: CurrencyUnit,
        badgesByProduct: Map<Token<PRODUCT>, BadgeList>,
        partition: CartItemPartition,
        optionImageCartItemTokens: MutableSet<String>,
    ): List<CartItemV2> {
        return cartItemsByStyle.map { (groupKeyWithOptionShipWindow, perStyleCartItems) ->
            // ShipmentGroupsProducer only ever picks its identifying item from checkoutable
            // (active, in-stock) siblings. Match that selection here so the two producers never
            // disagree on which token represents the style group - otherwise the merged tile and
            // its shipment group reference different tokens and the tile silently vanishes.
            val checkoutablePerStyleCartItems = perStyleCartItems.filter {
                it.token!!.toToken<CART_ITEM>() in partition.activeTokens && (it.quantity ?: 0) > 0
            }
            val cartItem = checkoutablePerStyleCartItems.ifEmpty { perStyleCartItems }.getIdentifyingCartItem()
            val product = products.getValue(cartItem.productToken!!.toToken())
            val productOption = productOptions.getValue(cartItem.productOptionToken!!.toToken())
            val description = generateOpenSizingDescription(perStyleCartItems, productOptions)
            val openSizingItemPrice = getOpenSizingPrice(perStyleCartItems, currency)
            val quantity = perStyleCartItems.sumOf { it.quantity!! }
            val nonReturnableReasonData = getNonReturnableReasonData(product)
            val cartItemProductOptions = perStyleCartItems.map { cartItem ->
                productOptions.getValue(cartItem.productOptionToken!!.toToken())
            }
            if (productOption.bestImage != null) {
                cartItem.token?.let(optionImageCartItemTokens::add)
            }

            CartItemV2(
                token = cartItem.token,
                brandToken = product.brandToken.id,
                productToken = cartItem.productToken,
                productOptionToken = cartItem.productOptionToken,
                name = product.name,
                image = product.getImage(cartItemProductOptions, cartItem.productOptionToken),
                price = openSizingItemPrice.price,
                retailPrice = openSizingItemPrice.retailPrice,
                totalPrice = openSizingItemPrice.totalPrice,
                customizations = cartItem.customizations.map { it.convertAdditionalCharge(moneyChanger, currency) },
                issues = perStyleCartItems.flatMap { it.cartItemIssues },
                styleName = productOption.styleName,
                styleGroupName = description,
                type = CartItemV2.Type.OPEN_SIZING,
                availableUnits = productOption.availableUnits.coerceAtLeast(0L).asNullableLong,
                minOrderQuantity = max(perStyleCartItems.openSizingMinOrderQuantity(product), 1L),
                unitMultiplier = product.unitMultiplier,
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
                nonReturnableReason = product.nonReturnableReason,
                nonReturnableReasonData = nonReturnableReasonData,
                quantity = quantity,
                displayQuantity = quantity,
                includesTester = cartItem.includesTester,
                testerPrice = cartItem.testerPrice?.let { moneyChanger.convert(it, currency) },
                expectedShipDate = cartItem.expectedShipDate,
                expectedShipWindowDays = cartItem.expectedShipWindowDays,
                savedForLater = cartItem.savedForLater,
                selected = cartItem.selected,
                associatedCartItemTokens = cartItemTokensByGroupKeyNoShipWindow
                    .getValue(groupKeyWithOptionShipWindow.stripShippingWindow())
                    .filterNot { it == cartItem.token },
                createdAt = cartItem.createdAt,
                updatedAt = perStyleCartItems.maxOf { it.updatedAt ?: 0 },
                addedToCartAt = perStyleCartItems.maxAddedToCartAt(),
                brandCodes = filterBrandCodesFromProductOptions(cartItemProductOptions),
                badgeList = badgesByProduct[product.token],
            )
        }
    }

    private fun getOpenSizingPrice(cartItems: List<CartItem>, currency: CurrencyUnit): OpenSizingItemPrice {
        val totalPrice = cartItems.sumByFaireMoney(currency) { moneyChanger.convert(it.totalPrice!!, currency) }
        val totalQuantity = cartItems.sumOf { it.quantity ?: 1 }

        if (totalQuantity == 0L) {
            val zeroedPrice = moneyOf(0, currency)
            return OpenSizingItemPrice(price = zeroedPrice, retailPrice = zeroedPrice, totalPrice = zeroedPrice)
        }

        return OpenSizingItemPrice(
            price = totalPrice / totalQuantity,
            retailPrice = cartItems.sumByFaireMoney(currency) { moneyChanger.convert(it.retailPrice!!, currency) }
                / cartItems.size,
            totalPrice = totalPrice,
        )
    }

    private fun generateOpenSizingDescription(
        cartItems: List<CartItem>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): String {
        return cartItems
            .sortedBy { productOptions.getValue(it.productOptionToken!!.toToken()).sizeIndex }
            .joinToString(", ") { cartItem ->
                val styleName = productOptions.getValue(cartItem.productOptionToken!!.toToken()).styleGroupName
                "(${cartItem.quantity}) $styleName"
            }
    }

    private fun mergePrepackCartItemsToCartItemsV2(
        cartItemsByCollectionToken: Map<Token<PREPACK>, List<CartItem>>,
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        productOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        badgesByProduct: Map<Token<PRODUCT>, BadgeList>,
        currency: CurrencyUnit,
        optionImageCartItemTokens: MutableSet<String>,
    ): List<CartItemV2> {
        val cartPrepackDataByToken = cartPrepackDataFetcher.getPrepackDataForCartItems(
            cartItemsByCollectionToken = cartItemsByCollectionToken,
        )
        // Many of the fields for the prepack item should be the same for all the cart items composing it,
        // so we just take a single item here for convenience.
        return cartPrepackDataByToken.map { (collectionToken, prepackData) ->
            val cartItem = prepackData.cartItem
            val product = products.getValue(cartItem.productToken!!.toToken())
            val cartItemsForCollection = cartItemsByCollectionToken.getValue(collectionToken)
            val quantity = prepackData.quantity
            val prepackPrices = prepackPriceCalculator.compute(
                cartItemsForCollection = cartItemsForCollection,
                prepackQuantity = quantity,
                priceCurrency = cartItem.price!!.currency!!,
            )

            val nonReturnableReasonData = getNonReturnableReasonData(product)

            val prepackProductOptions = cartItemsByCollectionToken.getValue(collectionToken)
                .map { productOptions.getValue(it.productOptionToken!!.toToken()) }

            val availableUnits = prepackProductOptions
                .mapNotNull inner@{ cartProductOption ->
                    val availableUnitsPerOption = cartProductOption.availableUnits.coerceAtLeast(0L).asNullableLong
                        ?: return@inner null
                    val unitsOfProductOptionPerPrepack = prepackData.itemQuantities[cartProductOption.token]
                        ?: return@inner null
                    if (unitsOfProductOptionPerPrepack == 0L) return@inner null

                    availableUnitsPerOption / unitsOfProductOptionPerPrepack
                }
                .minOrNull()

            // prioritize productOption images, if none found then use product hero, or any product image if no hero
            val image = product.getPrepackImage(prepackProductOptions)
            if (prepackProductOptions.any { it.bestImage != null }) {
                cartItem.token?.let(optionImageCartItemTokens::add)
            }

            CartItemV2(
                token = cartItem.token,
                brandToken = product.brandToken.id,
                productToken = cartItem.productToken,
                productOptionToken = collectionToken.id,
                productCollectionToken = collectionToken.id,
                name = product.name,
                image = image,
                price = moneyChanger.convert(prepackPrices.price, currency),
                retailPrice = moneyChanger.convert(prepackPrices.retailPrice, currency),
                prepackUnitWholesalePrice = moneyChanger.convert(prepackPrices.perUnitWholesalePrice, currency),
                prepackUnitRetailPrice = moneyChanger.convert(prepackPrices.perUnitRetailPrice, currency),
                totalPrice = moneyChanger.convert(prepackPrices.totalPrice, currency),
                customizations = listOf(),
                issues = cartItem.cartItemIssues,
                styleName = productOptions.getValue(cartItem.productOptionToken!!.toToken()).styleName,
                styleGroupName = prepackData.description,
                type = CartItemV2.Type.PREPACK,
                availableUnits = availableUnits,
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
                minOrderQuantity = 1L,
                unitMultiplier = 1L,
                nonReturnableReason = product.nonReturnableReason,
                nonReturnableReasonData = nonReturnableReasonData,
                quantity = quantity,
                displayQuantity = quantity,
                itemsPerPrepack = prepackData.itemQuantities.values.sum().takeIf { it > 0L },
                includesTester = false,
                expectedShipDate = cartItem.expectedShipDate,
                expectedShipWindowDays = cartItem.expectedShipWindowDays,
                savedForLater = cartItem.savedForLater,
                selected = cartItem.selected,
                createdAt = cartItem.createdAt,
                updatedAt = cartItemsForCollection.maxOf { it.updatedAt ?: 0 },
                addedToCartAt = cartItemsForCollection.maxAddedToCartAt(),
                brandCodes = filterBrandCodesFromProductOptions(prepackProductOptions),
                badgeList = badgesByProduct[product.token],
            )
        }
    }

    private fun createCartItemV2(
        cartItem: CartItem,
        product: CartProductForCartRetrieval,
        productOption: CartProductOptionForCartRetrieval,
        badgesByProduct: Map<Token<PRODUCT>, BadgeList>,
        currency: CurrencyUnit,
    ): CartItemV2 {
        return CartItemV2(
            token = cartItem.token,
            brandToken = product.brandToken.id,
            productToken = cartItem.productToken,
            productOptionToken = cartItem.productOptionToken,
            name = product.name,
            image = product.getImage(listOf(productOption), cartItem.productOptionToken),
            price = cartItem.price?.let { moneyChanger.convert(it, currency) },
            retailPrice = cartItem.retailPrice?.let { moneyChanger.convert(it, currency) },
            totalPrice = moneyChanger.convertCartItemTotalPrice(cartItem, currency),
            customizations = cartItem.customizations.map { it.convertAdditionalCharge(moneyChanger, currency) },
            issues = cartItem.cartItemIssues,
            styleName = productOption.styleName,
            styleGroupName = productOption.styleGroupName,
            type = getTypeFromProductOrOption(product, productOption),
            availableUnits = productOption.availableUnits.coerceAtLeast(0L).asNullableLong,
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
            minOrderQuantity = minItemOrderQuantity(cartItem, product),
            unitMultiplier = product.unitMultiplier,
            nonReturnableReason = product.nonReturnableReason,
            nonReturnableReasonData = getNonReturnableReasonData(product),
            quantity = cartItem.quantity,
            displayQuantity = cartItem.quantity,
            includesTester = cartItem.includesTester,
            testerPrice = cartItem.testerPrice?.let { moneyChanger.convert(it, currency) },
            expectedShipDate = cartItem.expectedShipDate,
            expectedShipWindowDays = cartItem.expectedShipWindowDays,
            savedForLater = cartItem.savedForLater,
            selected = cartItem.selected,
            createdAt = cartItem.createdAt,
            updatedAt = cartItem.updatedAt,
            addedToCartAt = cartItem.addedToCartAt,
            brandCodes = filterBrandCodesFromProductOptions(listOf(productOption)),
            badgeList = badgesByProduct[product.token],
        )
    }

    // always return the customized MOQ if it exists, otherwise get MOQ from the product
    private fun minItemOrderQuantity(
        cartItem: CartItem,
        product: CartProductForCartRetrieval,
    ): Long {
        val customizedMOQ = cartItem.getCustomizationMinOrderQuantity(product)
        return customizedMOQ ?: maxOf(product.minOrderQuantity!!, product.unitMultiplier!!, 1L)
    }

    private fun filterBrandCodesFromProductOptions(
        productOptions: List<CartProductOptionForCartRetrieval>,
    ): List<String> {
        return productOptions.asSequence()
            .filter { !it.brandCode.isNullOrBlank() }
            .map { it.brandCode!! }
            .distinct()
            .toList()
    }

    private fun getTypeFromProductOrOption(
        product: CartProductForCartRetrieval,
        productOption: CartProductOptionForCartRetrieval,
    ): CartItemV2.Type {
        return when {
            product.perStyleMinOrderQuantity!! > 0 -> CartItemV2.Type.OPEN_SIZING
            productOption.isPrepack -> CartItemV2.Type.PREPACK
            product.merchandisingType == Product.MerchandisingType.DISPLAY -> CartItemV2.Type.DISPLAY
            else -> CartItemV2.Type.SINGLE_PRODUCT
        }
    }

    private fun getNonReturnableReasonData(product: CartProductForCartRetrieval): Product.NonReturnableReasonData? {
        val baseData = getNonReturnableReasonData(stringTranslator, product.nonReturnableReason) ?: return null
        return baseData.copy(shortMessage = stringTranslator.get("cart_redesign.not_returnable_reason.default_short"))
    }

    // If customization is present on the cart item, return product customization min order quantity, else return 0.
    private fun CartItem.getCustomizationMinOrderQuantity(product: CartProductForCartRetrieval): Long? {
        if (customizations.isEmpty()) {
            return null
        }
        return product.customizations.firstOrNull()?.minOrderQuantity
    }

    private fun List<CartItem>.openSizingMinOrderQuantity(product: CartProductForCartRetrieval): Long {
        val appliedCustomizationTokens = flatMap { it.customizations }.mapToSet { it.productCustomizationToken }
        return OpenSizingMinOrderQuantityResolver.resolve(
            perStyleMinOrderQuantity = product.perStyleMinOrderQuantity!!,
            appliedCustomizations = product.customizations.filter { it.token.id in appliedCustomizationTokens },
        )
    }

    private fun List<CartItem>.maxAddedToCartAt(): Long? {
        return mapNotNull { it.addedToCartAt }.maxOrNull()
    }

    private fun CartItemGroupKey.stripShippingWindow(): CartItemGroupKey {
        return this.copy(shippingWindow = null)
    }

    private fun CartProductForCartRetrieval.getImage(
        options: List<CartProductOptionForCartRetrieval>,
        productOptionToken: String?,
    ): Image? {
        return options.firstOrNull { it.token.id == productOptionToken }?.bestImage ?: bestImage
    }

    private fun CartProductForCartRetrieval.getPrepackImage(
        prepackProductOptions: List<CartProductOptionForCartRetrieval>,
    ): Image? {
        return prepackProductOptions.firstNotNullOfOrNull { it.bestImage } ?: bestImage
    }

    private data class OpenSizingItemPrice(
        val price: FaireMoney,
        val retailPrice: FaireMoney,
        val totalPrice: FaireMoney,
    )
}
