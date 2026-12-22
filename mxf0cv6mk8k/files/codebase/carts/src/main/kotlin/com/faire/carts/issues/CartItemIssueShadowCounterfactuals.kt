package com.faire.carts.issues

import com.faire.address.Country
import com.faire.address.toGeoConstraint
import com.faire.carts.exceptions.CartServiceException
import com.faire.carts.persistence.ProductOptionPriceQueries
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.ProductOptionForPriceProvider
import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.InsufficientStockCartItemValidator
import com.faire.carts.validators.OutOfStockCartItemValidator
import com.faire.carts.validators.ProductForValidation
import com.faire.carts.validators.ProductOptionForValidation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.product.PriceRegion
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemIssueShadowCounterfactuals @Inject constructor(
    private val priceProvider: CartItemPriceProvider,
    private val outOfStockValidator: OutOfStockCartItemValidator,
    private val insufficientStockValidator: InsufficientStockCartItemValidator,
) {
    fun findUnchangedPriceCountries(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
        change: CartItemIssuePriceChange,
        retailerCountries: Collection<Country>,
    ): Set<Country> {
        if (retailerCountries.isEmpty() || change.priceRegion == PriceRegion.PRICE_REGION_UNKNOWN) return setOf()

        val persistedRows = ProductOptionPriceQueries
            .getProductOptionPricesForCartItemIssuesValidation(session, listOf(productOptionToken))[productOptionToken]
            .orEmpty()
            .associate { price ->
                price.priceRegion to CartItemIssuePriceRow(
                    price.wholesalePriceCents,
                    price.retailPriceCents,
                    price.currency?.code,
                )
            }
        return findUnchangedPriceCountries(productOptionToken, brandToken, change, retailerCountries, persistedRows)
    }

    fun findUnchangedPriceCountries(
        productOptionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
        change: CartItemIssuePriceChange,
        retailerCountries: Collection<Country>,
        persistedRows: Map<PriceRegion, CartItemIssuePriceRow>,
    ): Set<Country> {
        if (persistedRows[change.priceRegion] != change.newRow) return setOf()
        if (change.priceRegion == PriceRegion.PRICE_REGION_UNKNOWN ||
            PriceRegion.PRICE_REGION_UNKNOWN in persistedRows
        ) {
            return setOf()
        }

        val oldRows = if (change.oldRow == null) {
            persistedRows - change.priceRegion
        } else {
            persistedRows + (change.priceRegion to change.oldRow)
        }
        if (oldRows.values.any { it.wholesaleCents == null || it.currencyCode == null } ||
            persistedRows.values.any { it.wholesaleCents == null || it.currencyCode == null }
        ) {
            return setOf()
        }

        val oldOption = ProductOptionForPriceProvider(productOptionToken, brandToken, toPrices(oldRows))
        val newOption = ProductOptionForPriceProvider(productOptionToken, brandToken, toPrices(persistedRows))
        return retailerCountries.toSet().filterTo(mutableSetOf()) { country ->
            val newPrice = effectiveWholesalePrice(newOption, country) ?: return@filterTo false
            newPrice == effectiveWholesalePrice(oldOption, country)
        }
    }

    fun hasUnchangedInventoryState(
        change: CartItemIssueInventoryChange,
        subject: InventorySubject,
        cartItemToken: Token<CART_ITEM>,
        cartToken: Token<CART>,
        quantity: Long,
        isPrePack: Boolean?,
    ): Boolean {
        if (subject.isOpenSizing || isPrePack != false || quantity <= 0) return false

        val oldItem = subject.toStockValidationItem(cartItemToken, cartToken, quantity, change.oldAvailableUnits)
        val newItem = oldItem.copy(productOption = oldItem.productOption.copy(availableUnits = change.newAvailableUnits))
        return outOfStockValidator.match(oldItem, null) == outOfStockValidator.match(newItem, null) &&
            insufficientStockValidator.match(oldItem, null) == insufficientStockValidator.match(newItem, null)
    }

    private fun toPrices(rows: Map<PriceRegion, CartItemIssuePriceRow>): List<ProductOption.Price> {
        return rows.map { (region, row) ->
            ProductOption.Price(
                geoConstraint = region.toGeoConstraint(),
                wholesalePrice = FaireMoney(amountCents = row.wholesaleCents, currency = row.currencyCode),
                retailPrice = FaireMoney(amountCents = row.retailCents, currency = row.currencyCode),
            )
        }
    }

    private fun effectiveWholesalePrice(option: ProductOptionForPriceProvider, country: Country): FaireMoney? {
        return try {
            priceProvider.getPrice(
                productOption = option,
                productCustomizations = listOf(),
                retailerCountry = country,
            ).wholesalePrice?.takeIf { it.amountCents != null && it.currency != null }
        } catch (_: CartServiceException) {
            null
        }
    }

    internal data class InventorySubject(
        val brandToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productSalesPaused: Boolean,
        val optionSalesPaused: Boolean,
        val allowSalesWhenOutOfStock: Boolean,
        val isOpenSizing: Boolean = false,
    ) {
        fun toStockValidationItem(
            cartItemToken: Token<CART_ITEM>,
            cartToken: Token<CART>,
            quantity: Long,
            availableUnits: Long?,
        ): CartItemForValidation {
            return CartItemForValidation(
                token = cartItemToken,
                version = 0,
                cartToken = cartToken,
                brandToken = brandToken,
                brandCartToken = null,
                retailerToken = null,
                brandIsActive = true,
                brandShipsFromCountry = Country.USA,
                product = ProductForValidation(
                    token = productToken,
                    name = "",
                    isForSale = !productSalesPaused,
                    isSalesPaused = productSalesPaused,
                    isOpenSizing = false,
                    allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                    unitMultiplier = 0,
                    requiredCustomizationTokens = listOf(),
                    taxonomyTypeToken = null,
                    taxonomyTypeName = null,
                    minOrderQuantity = 0,
                    perStyleMinOrderQuantity = 0,
                    testerPrices = listOf(),
                    merchandisingType = null,
                ),
                productOption = ProductOptionForValidation(
                    token = productOptionToken,
                    brandToken = brandToken,
                    isForSale = !optionSalesPaused,
                    isSalesPaused = optionSalesPaused,
                    isPreorder = false,
                    availableUnits = availableUnits,
                    hasTesters = false,
                    prices = listOf(),
                    styleKey = null,
                ),
                productCollectionToken = null,
                isPartOfCollection = false,
                isPrePack = false,
                quantity = quantity,
                includesTester = false,
                testerPriceCents = null,
                customizations = listOf(),
                appliedCustomizations = listOf(),
                answeredCustomizationContentHashes = mapOf(),
                singleItemPrice = FaireMoney(),
                savedForLater = false,
                hasPositiveQuantity = true,
                staleEntityToken = productOptionToken,
                staleEntityVersion = 0,
            )
        }
    }
}
