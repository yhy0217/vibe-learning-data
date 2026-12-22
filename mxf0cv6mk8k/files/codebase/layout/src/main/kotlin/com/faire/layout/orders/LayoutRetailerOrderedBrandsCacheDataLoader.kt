package com.faire.layout.orders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.common.mapNotNullToSet
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.orders.RetailerOrderedBrandsCache.BrandInfo
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Order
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
    val firstOrderedAt: DateTime?,
)

@Singleton
internal class LayoutRetailerOrderedBrandsCacheDataLoader @Inject constructor(
    private val transactor: Transactor,
) : RetailerOrderedBrandsCache.DataLoader {
    override fun computeRetailerBrands(
        retailerToken: Token<RETAILER>,
        cutoffDate: DateTime?,
    ): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
                val order = join(brandOrder.order)
                addEq(brandOrder.retailerToken, retailerToken)
                addEq(order.state, Order.State.PROCESSING)
                addNotEq(brandOrder.state, BrandOrder.State.CANCELED)
                addEq(brandOrder.isSampleOrder, false)
                applyIfNotNull(cutoffDate) { addLe(order.sourceCreatedAt, it) }

                project(brandOrder.brandToken)
            }.distinct().set()
        }
    }

    override fun computeRetailerBrandsInfo(
        retailerToken: Token<RETAILER>,
        cutoffDate: DateTime?,
    ): Set<BrandInfo> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrders ->
                val order = join(brandOrders.order)
                val brands = join(brandOrders.brand)
                addEq(brandOrders.retailerToken, retailerToken)
                addEq(order.state, Order.State.PROCESSING)
                addNotEq(brandOrders.state, BrandOrder.State.CANCELED)
                addEq(brandOrders.isSampleOrder, false)
                applyIfNotNull(cutoffDate) { addLe(order.sourceCreatedAt, it) }
                project(
                    BrandInfoProjectionProjection.create(
                        token = YawnProjections.groupBy(brandOrders.brandToken),
                        name = YawnProjections.groupBy(brands.name),
                        active = YawnProjections.groupBy(brands.active),
                        firstOrderedAt = YawnProjections.min(order.sourceCreatedAt),
                    ),
                )
            }.list()
                .mapNotNullToSet { projection ->
                    val firstOrderedAt = projection.firstOrderedAt ?: return@mapNotNullToSet null
                    BrandInfo().apply {
                        token = projection.token
                        name = projection.name
                        active = projection.active
                        this.firstOrderedAt = firstOrderedAt
                    }
                }
        }
    }
}
