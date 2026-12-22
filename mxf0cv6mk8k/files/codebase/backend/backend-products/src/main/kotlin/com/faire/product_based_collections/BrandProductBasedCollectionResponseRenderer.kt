package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.getSellingMethodsText
import com.faire.core.protos.isForSale
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.BaseProductPriceProvider.MinOrMax
import com.faire.product.BaseProductPriceProvider.PriceType
import com.faire.product.ProductPriceProvider
import com.faire.product_based_collections.ProductBasedCollectionEnrichmentHelper.getExpectedShippingDate
import com.faire.product_based_collections.ProductBasedCollectionEnrichmentHelper.getSku
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.video.product_based_collections.DbProductBasedCollectionVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandProductBasedCollectionResponseRenderer @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val productPriceProvider: ProductPriceProvider,
    private val productBasedCollectionProductsAdapter: ProductBasedCollectionProductsAdapter,
    private val collectionVideos: BrandProductBasedCollectionVideos,
    private val collectionWireRenderer: ProductBasedCollectionWireRenderer,
) {
    fun fetchEnrichedCollectionFromDatabase(
        createdToken: Token<PRODUCT_BASED_COLLECTION>,
    ): ProductBasedCollection {
        return transactor.callPrimaryReadOnly { session ->
            val dbProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, createdToken)
            val dbProductBasedCollectionVideos = collectionVideos.fetchActiveVideosForProductBasedCollection(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
            )

            enrichProductBasedCollectionProductsForBrandResponse(
                session = session,
                dbProductBasedCollection = dbProductBasedCollection,
                dbProductBasedCollectionVideos = dbProductBasedCollectionVideos,
                fetchItems = true,
            )
        }
    }

    fun enrichProductBasedCollectionProductsForBrandResponse(
        session: ReadSession,
        dbProductBasedCollection: DbProductBasedCollection,
        dbProductBasedCollectionVideos: List<DbProductBasedCollectionVideo>,
        fetchItems: Boolean,
    ): ProductBasedCollection {
        val productTokenProductMap = productBasedCollectionProductsAdapter.getWiredProducts(
            session,
            dbProductBasedCollection,
        ).associateBy { it.token!! }

        val productBasedCollection = collectionWireRenderer.wireProductBasedCollectionWithVideos(
            session = session,
            dbProductBasedCollection = dbProductBasedCollection,
            dbProductBasedCollectionVideos = dbProductBasedCollectionVideos,
            fetchItems = fetchItems,
        )

        val items = mutableListOf<ProductBasedCollectionItem>()
        for (productBasedCollectionItem in productBasedCollection.items) {
            val productBasedCollectionProduct = productBasedCollectionItem.product
            val newItem = productBasedCollectionItem.copy(
                product = productBasedCollectionProduct?.let {
                    val product = productTokenProductMap[productBasedCollectionProduct.productToken]

                    productBasedCollectionProduct.copy(
                        expectedShippingDate = getExpectedShippingDate(
                            product = product,
                            stringTranslator = stringTranslator,
                            dateFormatter = dateFormatter,
                        ),
                        minOptionWholesalePrice = getMinOrMaxOptionPrice(product, MinOrMax.MIN, PriceType.WHOLESALE),
                        maxOptionWholesalePrice = getMinOrMaxOptionPrice(product, MinOrMax.MAX, PriceType.WHOLESALE),
                        minOptionRetailPrice = getMinOrMaxOptionPrice(product, MinOrMax.MIN, PriceType.RETAIL),
                        maxOptionRetailPrice = getMinOrMaxOptionPrice(product, MinOrMax.MAX, PriceType.RETAIL),
                        brandCode = getSku(
                            numberOfOptions = productBasedCollectionProduct.numberOfOptions,
                            firstForSaleOption = product?.options?.firstOrNull { it.isForSale() },
                            stringTranslator = stringTranslator,
                        ),
                        sellingMethods = product?.getSellingMethodsText(stringTranslator),
                    )
                },
            )
            items.add(newItem)
        }
        return productBasedCollection.copy(items = items)
    }

    fun enrichProductBasedCollectionProductsItemsForBrandResponse(
        session: ReadSession,
        dbProductBasedCollectionItems: List<DbProductBasedCollectionItem>,
    ): List<ProductBasedCollectionItem> {
        val productTokenProductMap = productBasedCollectionProductsAdapter.getWiredProductsFromItems(
            session = session,
            dbProductBasedCollectionType = COLLECTION,
            dbProductBasedCollectionItems = dbProductBasedCollectionItems,
        ).associateBy { it.token!! }

        val productBasedCollectionItems = dbProductBasedCollectionItems.map { wireAdapter.toWire(it) }

        val items = mutableListOf<ProductBasedCollectionItem>()
        for (productBasedCollectionItem in productBasedCollectionItems) {
            val productBasedCollectionProduct = productBasedCollectionItem.product
            val newItem = productBasedCollectionItem.copy(
                product = productBasedCollectionProduct?.let {
                    val product = productTokenProductMap[productBasedCollectionProduct.productToken]

                    productBasedCollectionProduct.copy(
                        expectedShippingDate = getExpectedShippingDate(
                            product = product,
                            stringTranslator = stringTranslator,
                            dateFormatter = dateFormatter,
                        ),
                        minOptionWholesalePrice = getMinOrMaxOptionPrice(product, MinOrMax.MIN, PriceType.WHOLESALE),
                        maxOptionWholesalePrice = getMinOrMaxOptionPrice(product, MinOrMax.MAX, PriceType.WHOLESALE),
                        minOptionRetailPrice = getMinOrMaxOptionPrice(product, MinOrMax.MIN, PriceType.RETAIL),
                        maxOptionRetailPrice = getMinOrMaxOptionPrice(product, MinOrMax.MAX, PriceType.RETAIL),
                        brandCode = getSku(
                            numberOfOptions = productBasedCollectionProduct.numberOfOptions,
                            firstForSaleOption = product?.options?.firstOrNull { it.isForSale() },
                            stringTranslator = stringTranslator,
                        ),
                        sellingMethods = product?.getSellingMethodsText(stringTranslator),
                    )
                },
            )
            items.add(newItem)
        }

        return items
    }

    private fun getMinOrMaxOptionPrice(product: Product?, minOrMax: MinOrMax, priceType: PriceType): FaireMoney? {
        if (product == null) {
            return null
        }

        val option = productPriceProvider.getPublishedOptionAndPrice(
            product = product,
            minOrMax = minOrMax,
            priceType = priceType,
        )

        return when (priceType) {
            PriceType.RETAIL -> option?.price?.retailPrice
            PriceType.WHOLESALE -> option?.price?.wholesalePrice
        }
    }
}
