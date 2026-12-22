package com.faire.orders

import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.common.mapToSet
import com.faire.orders.RetailerOrderedBrandsCache.BrandInfo
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder.State.CANCELED
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@YawnProjection
internal data class BrandInfoProjection(
    val token: Token<BRAND>,
    val name: String,
    val active: Boolean,
    val firstOrderedAt: DateTime,
)

@Singleton
internal class CartsRetailerOrderedBrandsCacheDataLoader @Inject constructor(
    private val transactor: Transactor,
) : RetailerOrderedBrandsCache.DataLoader {
    override fun computeRetailerBrands(retailerToken: Token<RETAILER>, cutoffDate: DateTime?): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.cid.retailerToken, retailerToken)
                addNotEq(brandOrders.state, CANCELED)
                addEq(brandOrders.isSampleOrder, false)
                applyIfNotNull(cutoffDate) { addLe(brandOrders.createdAt, it) }
                project(brandOrders.brandToken)
            }.set()
        }
    }

    override fun computeRetailerBrandsInfo(retailerToken: Token<RETAILER>, cutoffDate: DateTime?): Set<BrandInfo> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
                val brands = join(brandOrders.brand)
                addEq(brandOrders.cid.retailerToken, retailerToken)
                addNotEq(brandOrders.state, CANCELED)
                addEq(brandOrders.isSampleOrder, false)
                applyIfNotNull(cutoffDate) { addLe(brandOrders.createdAt, it) }
                project(
                    BrandInfoProjectionProjection.create(
                        token = YawnProjections.groupBy(brandOrders.brandToken),
                        name = YawnProjections.groupBy(brands.name),
                        active = YawnProjections.groupBy(brands.active),
                        firstOrderedAt = YawnProjections.min(brandOrders.createdAt),
                    ),
                )
            }.list()
                .mapToSet { projection ->
                    BrandInfo().apply {
                        token = projection.token
                        name = projection.name
                        active = projection.active
                        firstOrderedAt = projection.firstOrderedAt
                    }
                }
        }
    }
}
