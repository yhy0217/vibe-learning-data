package com.faire.layout.persistence

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.TrendQuote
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
@Entity(name = "trend_quotes")
@Table(name = "trend_quotes")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbTrendQuote : DbTimestampedEntity, Wireable<TrendQuote> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTrendQuote>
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
    var title: String? = null

    @Column(columnDefinition = "TEXT")
    var description: String? = null

    @Column
    var orderIndex: Int = 0

    @Column
    var deleted: Boolean = false

    private constructor(trend: DbTrend, title: String?, description: String?, orderIndex: Int) : super() {
        id = Id.generate()
        this.trend = trend
        this.title = title
        this.description = description
        this.orderIndex = orderIndex
    }

    override fun toWire(wireAdapter: WireAdapter): TrendQuote {
        return TrendQuote(
            title = title,
            description = description,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            trend: DbTrend,
            title: String? = null,
            description: String? = null,
            orderIndex: Int = 0,
        ): DbTrendQuote {
            return session.save(
                DbTrendQuote(
                    trend = trend,
                    title = title,
                    description = description,
                    orderIndex = orderIndex,
                ),
            )
        }
    }
}
