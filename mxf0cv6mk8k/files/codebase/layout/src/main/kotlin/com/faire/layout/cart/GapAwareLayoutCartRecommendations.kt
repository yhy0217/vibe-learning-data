package com.faire.layout.cart

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.BrandMinimums.BrandMinimumsBrand
import com.faire.brand.fromLayoutBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.protos.MinimumGapProductRanker
import com.faire.core.protos.MinimumPurchaseCalculator.PricingContext
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.persistence.CartItemQueries
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.toRetailerProto
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.persistence.Transactor
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductProto
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.augmentProductOptionsWithAvailableUnits
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.RpcProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.CART_RECOMMENDATIONS))

@Singleton
@TagProductArea(ProductArea.CART_RECOMMENDATIONS)
internal class GapAwareLayoutCartRecommendations @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val moneyChanger: MoneyChanger,
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val transactor: Transactor,
    private val wireCache: WireCache,
) {
    fun rankRpcProducts(
        rpcProducts: List<RpcProduct>,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        cartToken: Token<CART>,
    ): List<RpcProduct> {
        val productTokens = rpcProducts.mapNotNull { it.token?.toToken<PRODUCT>() }
        if (productTokens.isEmpty()) return rpcProducts

        val gapUsd = try {
            brandCartGapUsd(retailerToken, brandToken, cartToken)
        } catch (e: Exception) {
            logGapAwareRankingSkipped(
                stage = GapAwareRankingSkipStage.GAP,
                throwable = e,
                retailerToken = retailerToken,
                brandToken = brandToken,
                cartToken = cartToken,
            )
            return rpcProducts
        } ?: return rpcProducts

        return try {
            val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return rpcProducts
            val pricingContext = PricingContext(
                retailerCountry = Country.from(layoutRetailer.toRetailerProto().country),
                convertToUsd = { money -> moneyChanger.convert(money, CurrencyUnit.USD) },
            )

            val layoutProductsByToken = wireCache.getProductsByTokens(productTokens)
            val searchOrderedProducts = transactor.callReplicaReadOnly { session ->
                val orderabilityCountsByToken = ProductsQueries.getOrderabilityCountsByTokens(
                    session = session,
                    productTokens = productTokens.toSet(),
                )
                productTokens.mapNotNull { productToken ->
                    val orderabilityCounts = orderabilityCountsByToken[productToken]
                        ?.let { counts ->
                            ProductOrderabilityCounts(
                                preorderableOptionsCount = counts.preorderableOptionsCount,
                                immediatelyOrderableOptionsCount = counts.immediatelyOrderableOptionsCount,
                            )
                        }
                    layoutProductsByToken[productToken]?.toProductProto(orderabilityCounts)
                }
            }
            if (searchOrderedProducts.size != productTokens.size) return rpcProducts

            val productsWithInventory = productOptionAvailableInventoryFetcher
                .augmentProductOptionsWithAvailableUnits(searchOrderedProducts)
            val rankedProducts = MinimumGapProductRanker.rank(
                products = productsWithInventory,
                gapUsd = gapUsd,
                pricingContext = pricingContext,
            ).products
            val rpcProductByToken = rpcProducts.associateBy { it.token }
            val rankedRpcProducts = rankedProducts.mapNotNull { rpcProductByToken[it.token] }
            if (rankedRpcProducts.size != productTokens.size) return rpcProducts

            rankedRpcProducts
        } catch (e: Exception) {
            logGapAwareRankingSkipped(
                stage = GapAwareRankingSkipStage.RANK,
                throwable = e,
                retailerToken = retailerToken,
                brandToken = brandToken,
                cartToken = cartToken,
            )
            rpcProducts
        }
    }

    private fun brandCartGapUsd(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        cartToken: Token<CART>,
    ): FaireMoney? {
        val layoutRetailer = layoutEntitiesProvider.getLayoutRetailer(retailerToken) ?: return null
        if (layoutRetailer.activeCartToken != cartToken.id) return null

        val layoutBrand = layoutEntitiesProvider.getLayoutBrand(brandToken)
        val retailer = layoutRetailer.toRetailerProto()
        val brandMinimumUsd = brandMinimums.getEffectiveBrandMinimum(
            retailer = layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(brandToken)),
            brand = BrandMinimumsBrand.fromLayoutBrand(layoutBrand),
            currencyUnit = CurrencyUnit.USD,
        )
        val cartTotalUsd = brandCartTotalUsdFromReplica(
            cartToken = cartToken,
            brandToken = brandToken,
        )
        val minimumCents = brandMinimumUsd.amountCents ?: return null
        val cartCents = cartTotalUsd.amountCents ?: return null
        if (cartCents >= minimumCents) return null

        return moneyOf(minimumCents - cartCents, CurrencyUnit.USD)
    }

    private fun brandCartTotalUsdFromReplica(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ): FaireMoney {
        val cartItems = transactor.callReplicaReadOnly { session ->
            CartItemQueries.cartItemPromoDetailsForBrand(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
            )
        }
        return cartItems.fold(moneyOf(amount = 0L, currency = CurrencyUnit.USD)) { totalUsd, cartItem ->
            val priceCents = cartItem.priceCents ?: return@fold totalUsd
            val currency = cartItem.currency ?: return@fold totalUsd
            val quantity = cartItem.quantity ?: return@fold totalUsd
            val singleItemPrice = moneyOf(amount = priceCents, currency = currency)
            val testerPrice = if (cartItem.includesTester == true) {
                val testerCents = cartItem.testerPriceCents
                val testerCurrency = cartItem.testerPriceCurrency
                if (testerCents != null && testerCurrency != null) {
                    moneyOf(amount = testerCents, currency = testerCurrency)
                } else {
                    moneyOf(amount = 0L, currency = currency)
                }
            } else {
                null
            }
            totalUsd + moneyChanger.convertCartItemTotalPrice(
                singleItemPrice = singleItemPrice,
                quantity = quantity,
                testerPrice = testerPrice,
                currency = CurrencyUnit.USD,
            )
        }
    }

    private fun logGapAwareRankingSkipped(
        stage: GapAwareRankingSkipStage,
        throwable: Throwable?,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        cartToken: Token<CART>,
    ) {
        slowLogger.warn(
            key = stage.throttleKey,
            throwable = throwable,
            messageSupplier = {
                "Skipping gap-aware CYC ranking at ${stage.name.lowercase()} stage; using search order"
            },
            metadataSupplier = {
                CustomLogDetails.metadata(
                    "stage" to stage.name.lowercase(),
                    "brandToken" to brandToken,
                    "cartToken" to cartToken,
                    "retailerToken" to retailerToken,
                )
            },
        )
    }

    private enum class GapAwareRankingSkipStage(val throttleKey: String) {
        GAP("gap-aware-cyc-gap-failed"),
        RANK("gap-aware-cyc-rank-failed"),
    }
}
