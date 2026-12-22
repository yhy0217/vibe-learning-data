@file:TagProductArea(ProductArea.CORE_COLLECTIONS)

package com.faire.catalogs.bulk_products.bulk_add_products_match.service

import com.faire.catalogs.brand.api.BrandsCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.isForSale
import com.faire.money.MoneyChanger
import com.faire.product.ProductOptionPriceProvider
import com.faire.products.ProductDetailConverter
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionItem.ProductBasedCollectionProduct
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Converts matched products to the product-based collection items returned to the brand portal.
 */
@Singleton
internal class BulkAddCollectionProductConverter @Inject constructor(
    private val productDetailConverter: ProductDetailConverter,
    private val moneyChanger: MoneyChanger,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    private val brandsCache: BrandsCache,
) {
    fun convert(brandToken: Token<BRAND>, products: Collection<Product>): List<ProductBasedCollectionProduct> {
        val shopCurrency = brandsCache.getBrand(brandToken).shopCurrency
        return products.map { product ->
            val productDetail = productDetailConverter.productToProductSearchResult(
                product = product,
                preorderFilter = PreorderFilter.ALL,
                shippingWindow = null,
                excludeNotForSaleProducts = true,
                enableOptionLevelFiltering = true,
                getProductOptionWholesalePrice = { option ->
                    productOptionPriceProvider.get(option)?.wholesalePrice?.let {
                        moneyChanger.convert(it, shopCurrency)
                    }
                },
            )
            val firstOption = productDetail.optionDetails.firstOrNull()
            val numberOfOptions = product.options.count { it.isForSale() }.toLong()
            ProductBasedCollectionProduct(
                productToken = productDetail.productToken,
                name = productDetail.productName,
                image = firstOption?.image,
                expectedShippingDate = productDetail.expectedShippingDateMessage,
                numberOfOptions = numberOfOptions,
                minOptionWholesalePrice = firstOption?.wholesalePrice,
                brandCode = product.options.firstOrNull { it.isForSale() }?.brandCode.takeIf { numberOfOptions == 1L },
                sellingMethods = productDetail.productSellingMethodsCsv,
                brandAvailability = productDetail.brandAvailability,
            )
        }
    }
}
