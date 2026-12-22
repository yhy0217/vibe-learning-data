package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.brand.BrandQueries
import com.faire.common.Either
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.images.ImageQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.prepack.DbBackendProductCollection
import com.faire.prepack.ProductCollectionQueries
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductOption
import com.faire.product.ProductQueries
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandProductBasedCollectionPersistence @Inject constructor(
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val dbProductBasedCollectionFactory: DbProductBasedCollection.Factory,
    private val dbProductBasedCollectionItemFactory: DbProductBasedCollectionItem.Factory,
) {
    fun saveNewProductBasedCollection(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productBasedCollection: ProductBasedCollection,
    ): DbProductBasedCollection {
        val dbProductsToOptions = extractDbProductsToTokens(session, brandToken, productBasedCollection.items)

        val dbBrand = BrandQueries.findByToken(session, brandToken)

        val dbImage = productBasedCollection.image?.token?.let { ImageQueries.findByToken(session, it) }
        val dbBannerImage = productBasedCollection.bannerImage?.token?.let { ImageQueries.findByToken(session, it) }
        val state = productBasedCollection.state!!
        val type = productBasedCollection.type ?: COLLECTION

        val dbProductBasedCollection = dbProductBasedCollectionFactory.create(
            session = session,
            state = state,
            type = type,
            brand = dbBrand,
            name = productBasedCollection.name,
            description = productBasedCollection.description,
            image = dbImage,
            bannerImage = dbBannerImage,
            localeKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKey(brandToken),
        )

        createItemsAndSyncToProductBasedCollection(session, dbProductBasedCollection, dbProductsToOptions)
        if (type == COLLECTION) {
            updateOrderingsUponCreateOrUpdate(session, dbBrand.token, state, dbProductBasedCollection)
        }

        return dbProductBasedCollection
    }

    fun extractDbProductsToTokens(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productBasedCollectionItems: List<ProductBasedCollectionItem>,
    ): List<Pair<DbBackendProduct, List<Token<PRODUCT_OPTION>>>> {
        val productTokensToOptions = productBasedCollectionItems.map { item ->
            val product = item.product ?: throw badRequest("product inside collection item is mandatory")
            val token = product.productToken?.toToken<PRODUCT>()
                ?: throw badRequest("productToken inside collection item product is mandatory")
            val options = product.productOptionTokens.map { it.toToken<PRODUCT_OPTION>() }
            token to options
        }

        val productsMap = productTokensToOptions.asSequence()
            .map { it.first }
            .distinct()
            .chunked(ReadSession.BATCH_FETCH_CHUNK_SIZE)
            .flatMap { productTokens -> ProductQueries.findByTokensForBrand(session, productTokens, brandToken) }
            .associateBy { it.token }

        return productTokensToOptions.map { (token, options) ->
            val dbProduct = productsMap[token] ?: throw badRequest("Invalid product token $token")
            dbProduct to options
        }
    }

    fun createProductBasedCollectionItem(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
        dbProduct: DbBackendProduct,
        optionTokens: List<Token<PRODUCT_OPTION>>,
        itemIndex: Int,
    ): DbProductBasedCollectionItem {
        val optionsOrPrepacks = optionTokens.map { optionToken ->
            if (optionToken.id.isFakeProductOptionToken()) {
                val prepack = ProductCollectionQueries.findByToken(session, optionToken.id.toToken())
                Either.Right(prepack)
            } else {
                val option = dbProduct.optionsIncludingDeleted
                    .singleOrNull { it.token == optionToken }
                    ?: throw badRequest("Invalid option token specified $optionToken")
                Either.Left<DbBackendProductOption, DbBackendProductCollection>(option)
            }
        }
        return dbProductBasedCollectionItemFactory.create(
            session,
            dbProductBasedCollection,
            dbProduct,
            itemIndex,
            optionsOrPrepacks,
        )
    }

    private fun createItemsAndSyncToProductBasedCollection(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
        dbProductsToOptions: List<Pair<DbBackendProduct, List<Token<PRODUCT_OPTION>>>>,
    ) {
        val items = dbProductsToOptions.mapIndexed { index, (dbProduct, optionTokens) ->
            createProductBasedCollectionItem(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
                dbProduct = dbProduct,
                optionTokens = optionTokens,
                itemIndex = index,
            )
        }
        dbProductBasedCollection.addItems(items)
        session.update(dbProductBasedCollection)
    }

    fun updateOrderingsUponCreateOrUpdate(
        session: WriteSession,
        brandToken: Token<BRAND>,
        state: ProductBasedCollectionState,
        dbProductBasedCollection: DbProductBasedCollection,
        oldState: ProductBasedCollectionState? = null,
    ) {
        val dbProductBasedCollections = ProductBasedCollectionQueries.findByBrandTokenAndTypeAndStates(
            session = session,
            brandToken = brandToken,
            type = COLLECTION,
            states = listOf(state),
        ).filter { it.token != dbProductBasedCollection.token }

        dbProductBasedCollection.ordering = 0
        for (i in dbProductBasedCollections.indices) {
            val collection = dbProductBasedCollections[i]
            collection.ordering = i + 1
            session.update(collection)
        }

        // Update the ordering of the old state collections
        if (oldState != null) {
            resetProductBasedCollectionOrderings(
                session = session,
                brandToken = brandToken,
                state = oldState,
            )
        }

        session.update(dbProductBasedCollection)
    }

    fun resetProductBasedCollectionOrderings(
        session: WriteSession,
        brandToken: Token<BRAND>,
        state: ProductBasedCollectionState,
    ) {
        val dbProductBasedCollections = ProductBasedCollectionQueries.findByBrandTokenAndTypeAndStates(
            session = session,
            brandToken = brandToken,
            type = COLLECTION,
            states = listOf(state),
        )

        for (i in dbProductBasedCollections.indices) {
            val collection = dbProductBasedCollections[i]
            collection.ordering = i
            session.update(collection)
        }
    }
}
