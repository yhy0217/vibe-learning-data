package com.faire.layout.persistence

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Trend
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
@Entity(name = "faire_forecast_trends")
@Table(name = "faire_forecast_trends")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbFaireForecastTrend : DbTimestampedEntity, Wireable<Trend> {
    @javax.persistence.Id
    override lateinit var id: Id<DbFaireForecastTrend>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "faire_forecast_id", nullable = false)
    lateinit var faireForecast: DbFaireForecast
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "trend_id", nullable = false)
    lateinit var trend: DbTrend
        protected set

    @Column
    var orderIndex: Int = 0

    @Column
    var deleted: Boolean = false

    private constructor(faireForecast: DbFaireForecast, trend: DbTrend, orderIndex: Int) : super() {
        id = Id.generate()
        this.faireForecast = faireForecast
        this.trend = trend
        this.orderIndex = orderIndex
    }

    override fun toWire(wireAdapter: WireAdapter): Trend {
        return wireAdapter.toWire(trend)
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            faireForecast: DbFaireForecast,
            trend: DbTrend,
            orderIndex: Int = 0,
        ): DbFaireForecastTrend {
            return session.save(
                DbFaireForecastTrend(
                    faireForecast = faireForecast,
                    trend = trend,
                    orderIndex = orderIndex,
                ),
            )
        }
    }
}
