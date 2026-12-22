package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.BrandReviewQueries
import com.faire.layout.persistence.DbProductTable
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val IMAGE_SIZE = 48L

@Singleton
internal class BrandReviewBannerDataFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {
    fun getBrandOrderDetails(brandOrderToken: Token<BRAND_ORDER>): BrandOrderDetails {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = BrandOrderQueries.findByToken(session, brandOrderToken)
            val brandName = dbBrandOrder.brand!!.name
            val productTokens = dbBrandOrder.orderItems.map { it.productToken }
            val images = if (productTokens.isNotEmpty()) {
                session.createYawnCriteria(DbProductTable) { product ->
                    addIn(product.token, productTokens)
                }.list().asSequence().flatMap { product ->
                    product.getWiredSortedImages(wireAdapter).take(1)
                }.map { image: Image -> image.copy(width = IMAGE_SIZE, height = IMAGE_SIZE) }.take(5).toList()
            } else {
                listOf()
            }

            BrandOrderDetails(
                brandName = brandName,
                productImages = images,
                deliveredAt = dbBrandOrder.deliveredAt,
            )
        }
    }

    fun isOrderAlreadyReviewed(brandOrderToken: Token<BRAND_ORDER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandReviewQueries.singleOrNullByBrandOrderToken(session, brandOrderToken) != null
        }
    }

    fun getUserTokensBelongingToRetailer(retailerToken: Token<RETAILER>): Set<Token<USER>> {
        return transactor.callReplicaReadOnly { session ->
            RetailerQueries.getUserTokensBelongingToRetailer(session, retailerToken)
        }
    }

    data class BrandOrderDetails(
        val brandName: String,
        val productImages: List<Image>,
        val deliveredAt: DateTime?,
    )
}
