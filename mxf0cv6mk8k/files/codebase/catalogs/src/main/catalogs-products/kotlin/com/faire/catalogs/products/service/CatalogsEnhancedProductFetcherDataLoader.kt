package com.faire.catalogs.products.service

import com.faire.address.Country
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.persistence.delisting.queries.AdminDelistedProductQueries
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductCreationSourceQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.ProductSwatchPromotionBannerDismissedQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.session.SessionDataProvider
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.product.EnhancedProductFetcher
import com.faire.product.ProductWithContext
import com.faire.product.resolveProductOptionInventoryQuantities
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsEnhancedProductFetcherDataLoader @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val wireAdapter: WireAdapter,
    private val dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory,
    private val inventoryQuantityReader: InventoryQuantityReader,
) : EnhancedProductFetcher.DataLoader {
    override fun getProductCreatedWith(session: ReadSession, productToken: Token<PRODUCT>): Product.CreatedWith? {
        return ProductCreationSourceQueries.singleOrNullByProductToken(session, productToken)?.createdWith
    }

    override fun getProductOptionAndPrepackTokensForLineSheet(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        productBasedCollectionItemToken: Token<PRODUCT_BASED_COLLECTION_ITEM>,
    ): List<Token<PRODUCT_OPTION>> {
        TODO("implement just like BackendProductEnhancerDataLoader")
    }

    private fun isProductDelisted(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return AdminDelistedProductQueries.isProductDelisted(session, productToken)
    }

    override fun isSwatchPromotionBannerDismissed(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return ProductSwatchPromotionBannerDismissedQueries.dismissed(session, productToken)
    }

    override fun shouldHidePreorderProductForBrandAndUserSession(brandToken: Token<BRAND>): Boolean {
        // catalogs service only serves brand traffic, therefore we only need to check if the
        // current user is an employee
        // or owns the brand. We do not need the logic for retailers/logged out retailers.
        return !sessionDataProvider.getOrThrow().isEmployeeOrUserOf(brandToken)
    }

    override fun getBrandMadeIn(session: ReadSession, brandToken: Token<BRAND>): Country? {
        return BrandQueries.findByToken(session, brandToken).madeIn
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
        val quantitiesByOption = inventoryQuantityReader.getQuantitiesInSession(
            session = session,
            productOptionTokens = nonDeletedOptions.mapTo(mutableSetOf()) { it.token },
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
