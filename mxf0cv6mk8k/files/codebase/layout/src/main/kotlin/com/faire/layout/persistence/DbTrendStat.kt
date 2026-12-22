package com.faire.layout.persistence

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.TrendStat
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "trend_stats")
@Table(name = "trend_stats")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbTrendStat : DbTimestampedEntity, Wireable<TrendStat> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTrendStat>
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
    var bigNumber: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var direction: TrendStat.Direction? = null

    @Column(columnDefinition = "TEXT")
    var description: String? = null

    @Column
    var orderIndex: Int = 0

    @Column
    var deleted: Boolean = false

    private constructor(
        trend: DbTrend,
        bigNumber: String?,
        direction: TrendStat.Direction?,
        description: String?,
        orderIndex: Int,
    ) : super() {
        id = Id.generate()
        this.trend = trend
        this.bigNumber = bigNumber
        this.direction = direction
        this.description = description
        this.orderIndex = orderIndex
    }

    override fun toWire(wireAdapter: WireAdapter): TrendStat {
        return TrendStat(
            bigNumber = bigNumber,
            direction = direction,
            description = description,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            trend: DbTrend,
            bigNumber: String? = null,
            direction: TrendStat.Direction? = null,
            description: String? = null,
            orderIndex: Int = 0,
        ): DbTrendStat {
            return session.save(
                DbTrendStat(
                    trend = trend,
                    bigNumber = bigNumber,
                    direction = direction,
                    description = description,
                    orderIndex = orderIndex,
                ),
            )
        }
    }
}
