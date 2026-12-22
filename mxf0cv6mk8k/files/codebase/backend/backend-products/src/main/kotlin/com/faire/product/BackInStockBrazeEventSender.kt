// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.backend.braze.eventsender.BrazeEventSender
import com.faire.brand.BrandMinimums
import com.faire.brand.BrandQueries
import com.faire.brand.DbBrand
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.common.UrlFactory
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.localization.DynamoLocalizedFieldFetcher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.email.marketing.providers.product.EmailProductProviderCaller
import com.faire.email.marketing.providers.product.EmailProductProviderName.SIMILAR_PRODUCTS_SAME_BRAND
import com.faire.email.marketing.providers.product.filters.SimilarProductsFromSameBrandProductProviderFilter
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.BackInStockBrazeProductUrl.withOptionalNotificationToken
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.retailers.DbRetailer
import com.faire.retailers.RetailerQueries
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.BrazeBackInStockData
import com.faire.vendor.braze.client_data.common.BrazeBrandData
import com.faire.vendor.braze.client_data.common.BrazeProductData
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_NUMBER_OF_SIMILAR_PRODUCTS = 5

@Singleton
@TagProductArea(ProductArea.BRAZE)
internal class BackInStockBrazeEventSender @Inject internal constructor(
    private val transactor: Transactor,
    private val brandMinimums: BrandMinimums,
    private val wireAdapter: WireAdapter,
    private val emailProductProviderCaller: EmailProductProviderCaller,
    private val urlFactoryBuilder: UrlFactory.Builder.Provider,
    private val dynamoLocalizedFieldFetcher: DynamoLocalizedFieldFetcher,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
) : BrazeEventSender<BackInStockBrazeEventParameters>() {
    override fun compile(eventParameters: BackInStockBrazeEventParameters): BrazeCompilationResult {
        val similarProducts = emailProductProviderCaller.getProductsFromProvider(
            providerName = SIMILAR_PRODUCTS_SAME_BRAND,
            retailerToken = eventParameters.retailerToken,
            numberOfProductsRange = 0..MAX_NUMBER_OF_SIMILAR_PRODUCTS,
            filter = SimilarProductsFromSameBrandProductProviderFilter(
                seedProductToken = eventParameters.productToken,
            ),
        ) ?: listOf()
        return transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, eventParameters.productToken)
            val dbProductOption = eventParameters.productOptionToken?.let { productOptionToken ->
                dbProduct.optionsIncludingDeleted.firstOrNull { it.token == productOptionToken }
            }
            val dbRetailer = RetailerQueries.findByToken(session, eventParameters.retailerToken)
            val dbBrand = BrandQueries.findByToken(session, dbProduct.brandToken)
            val retailerLocaleKey = dbRetailer.getOriginalLocaleKey() ?: LocaleKey.ENGLISH
            val dbSimilarProducts = similarProducts.map { product ->
                ProductQueries.findByToken(session, product.token!!)
            }
            val localizedProductNames = dynamoLocalizedFieldFetcher.fetchLocalizedFieldsFromDynamo(
                entities = (listOf(dbProduct) + dbSimilarProducts).distinctBy { it.token },
                sourceProperty = DbBackendProduct::name,
                localeKey = retailerLocaleKey,
            )
            val productUrl = urlFactoryBuilder.get().build(viewOnTheWeb = false)
                .productPage(
                    productToken = dbProduct.token,
                    productOptionToken = eventParameters.productOptionToken,
                )
            val url = withOptionalNotificationToken(productUrl, eventParameters.notificationToken)
            val localizedProductOptionName = dbProductOption
                ?.let { productOption ->
                    dynamoLocalizableWireAdapterFactory.create(retailerLocaleKey).toWire(productOption).displayName
                }
                ?.ifEmpty { null }
            BrazeCompilationResult.Success(
                properties = BrazeEventProperties(
                    url = url.toString(),
                    brazeBackInStockData = BrazeBackInStockData(
                        product = BrazeProductData(
                            productToken = dbProduct.token.id,
                            productName = localizedProductNames[dbProduct.token]
                                ?: dbProduct.getNameForLocale(retailerLocaleKey),
                            heroImageUrl = dbProduct.getBestImage()?.url,
                            variation = localizedProductOptionName,
                            quantity = null,
                        ),
                        brand = BrazeBrandData(
                            brandToken = dbProduct.brandToken.id,
                            brandName = dbBrand.name,
                            brandImageUrl = null,
                            brandUrl = null,
                            brandDescription = dbBrand.getDescriptionForLocale(retailerLocaleKey),
                            isTopShop = dbBrand.isCurrentlyTopShop,
                            minimumOrderAmount = brandMinimums.getEffectiveBrandMinimum(
                                retailer = getBrandMinimumsRetailer(session, dbRetailer),
                                brand = getBrandMinimumsBrand(session, dbBrand),
                                currencyUnit = dbRetailer.currency,
                            ),
                        ),
                        otherProducts = dbSimilarProducts.map { product ->
                            BrazeProductData(
                                productToken = product.token.id,
                                productName = localizedProductNames[product.token]
                                    ?: product.getNameForLocale(retailerLocaleKey),
                                heroImageUrl = product.getBestImage()?.url,
                                variation = null,
                                quantity = null,
                            )
                        },
                    ),
                ),
            )
        }
    }

    private fun getBrandMinimumsRetailer(
        session: ReadSession,
        dbRetailer: DbRetailer,
    ): BrandMinimums.BrandMinimumsRetailer {
        return BrandMinimums.BrandMinimumsRetailer(
            token = dbRetailer.token,
            orderMinimumOverrides = dbRetailer.orderMinimumOverrideBrands.map {
                RetailerOrderMinimumOverride(brandToken = it.token.id, brandName = it.name)
            },
            country = dbRetailer.country,
            state = if (dbRetailer.address?.postalCode != null) {
                dbRetailer.address?.state
            } else {
                dbRetailer.userShippingAddress?.state
            },
            lastOrderAt = dbRetailer.lastOrderAt?.millis,
            prioritizeReorderMin = false,
        )
    }

    private fun getBrandMinimumsBrand(
        session: ReadSession,
        dbBrand: DbBrand,
    ): BrandMinimums.BrandMinimumsBrand {
        return BrandMinimums.BrandMinimumsBrand(
            token = dbBrand.token,
            firstOrderMinimumAmountCents = dbBrand.firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = dbBrand.reorderMinimumAmountCents,
            minimums = dbBrand.minimums.map { wireAdapter.toWire(it) },
            shopCurrency = dbBrand.shopCurrency,
        )
    }
}

internal data class BackInStockBrazeEventParameters(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val retailerToken: Token<RETAILER>,
    val notificationToken: Token<RETAILER_USER_NOTIFICATION>? = null,
) : BrazeEventParameters
