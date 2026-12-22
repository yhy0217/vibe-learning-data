// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.address.Country
import com.faire.brand.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.prepack.ProductCollectionQueries
import com.faire.product.delisting.AdminDelistedProductQueries
import com.faire.product_based_collections.ProductBasedCollectionItemQueries
import com.faire.products.inventory.BackendInventoryServiceRouter
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.ProductCollection
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class BackendEnhancedProductFetcherDataLoader @Inject constructor(
    private val preorderableProductUtils: PreorderableProductUtils,
    private val preorderableProductUtilsUserProvider: ActionScoped<PreorderableProductUtilsUser>,
    private val wireAdapter: WireAdapter,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val inventoryServiceRouter: BackendInventoryServiceRouter,
) : EnhancedProductFetcher.DataLoader {
    override fun getProductCreatedWith(session: ReadSession, productToken: Token<PRODUCT>): Product.CreatedWith? {
        return ProductCreationSourceQueries.findCreationSourceForProductToken(
            session,
            productToken,
        )?.createdWith
    }

    override fun getProductOptionAndPrepackTokensForLineSheet(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productBasedCollectionItemToken: Token<PRODUCT_BASED_COLLECTION_ITEM>,
    ): List<Token<PRODUCT_OPTION>> {
        val dbProductBasedCollectionItem = ProductBasedCollectionItemQueries.findByToken(
            session = session,
            token = productBasedCollectionItemToken,
        )

        if (dbProductBasedCollectionItem.productBasedCollection?.type != ProductBasedCollectionType.LINE_SHEET
            || dbProductBasedCollectionItem.product.token != productToken
        ) {
            return listOf()
        }

        return dbProductBasedCollectionItem.getProductOptionAndPrepackOptionTokens()
    }

    private fun isProductDelisted(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return AdminDelistedProductQueries.isProductDelisted(session, productToken)
    }

    override fun isSwatchPromotionBannerDismissed(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        val dbProduct = ProductQueries.findByToken(session, productToken)
        return ProductSwatchPromotionBannerDismissedQueries.dismissed(session, dbProduct.id)
    }

    override fun shouldHidePreorderProductForBrandAndUserSession(brandToken: Token<BRAND>): Boolean {
        return !preorderableProductUtils.currentSessionCanViewPreorderableProducts(
            preorderProductsUtilsUser = preorderableProductUtilsUserProvider.get(),
            brandToken = brandToken.id,
        )
    }

    override fun getBrandMadeIn(session: ReadSession, brandToken: Token<BRAND>): Country? {
        return BrandQueries.getMadeIn(session, brandToken)
    }

    override fun fetchProductContext(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        localeKey: LocaleKey?,
    ): ProductWithContext? {
        val dbProduct = ProductQueries.findByTokenOrNull(session, productToken)
            ?: return null

        val adapter = localeKey?.let {
            dynamoLocalizableWireAdapterFactory.create(it)
        } ?: wireAdapter

        val product = adapter.toWire(dbProduct)

        val nonDeletedOptions = dbProduct.getNonDeletedOptions()
        val quantitiesByOption = inventoryServiceRouter.getBrandLocationQuantitiesInSession(
            session = session,
            productOptionTokens = nonDeletedOptions.mapToSet { it.token },
        )

        val productOptionInventoryQuantities = nonDeletedOptions.associate { option ->
            val optionQuantities = quantitiesByOption[option.token]
            option.token.id to resolveProductOptionInventoryQuantities(
                onHand = optionQuantities?.onHand,
                committed = optionQuantities?.committed,
                available = optionQuantities?.available,
            )
        }

        return ProductWithContext(
            product = product,
            brandName = dbProduct.brand.name,
            originalLocaleKey = dbProduct.getOriginalLocaleKey(),
            isDeleted = dbProduct.states.isDeleted,
            isDelisted = isProductDelisted(session, productToken),
            isOnlyPreorders = dbProduct.orderability.productOrderabilityCounts?.isOnlyPreorders == true,
            productOptionInventoryQuantities = productOptionInventoryQuantities,
        )
    }

    override fun fetchPrePacks(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        publishedOnly: Boolean,
    ): List<ProductCollection> {
        val prePacks = if (publishedOnly) {
            ProductCollectionQueries.findPublishedPrePacksByProductToken(session, productToken)
        } else {
            ProductCollectionQueries.findNonDeletedPrePacksByProductToken(session, productToken)
        }
        return prePacks.map { wireAdapter.toWire(it) }
    }
}
