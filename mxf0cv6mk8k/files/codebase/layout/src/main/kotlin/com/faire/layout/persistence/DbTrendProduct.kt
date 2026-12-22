package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.TrendProduct
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "trend_products")
@Table(name = "trend_products")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbTrendProduct : DbTimestampedEntity, Wireable<TrendProduct> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTrendProduct>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trend_id", nullable = false)
    lateinit var trend: DbTrend
        protected set

    @Column
    var productToken: Token<PRODUCT>? = null

    @Column
    var orderIndex: Int = 0

    @Column
    var deleted: Boolean = false

    private constructor(trend: DbTrend, productToken: Token<PRODUCT>?, orderIndex: Int) : super() {
        id = Id.generate()
        this.trend = trend
        this.productToken = productToken
        this.orderIndex = orderIndex
    }

    override fun toWire(wireAdapter: WireAdapter): TrendProduct {
        return TrendProduct(
            productToken = productToken?.id,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            trend: DbTrend,
            productToken: Token<PRODUCT>? = null,
            orderIndex: Int = 0,
        ): DbTrendProduct {
            return session.save(
                DbTrendProduct(
                    trend = trend,
                    productToken = productToken,
                    orderIndex = orderIndex,
                ),
            )
        }
    }
}
