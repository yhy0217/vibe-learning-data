package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_FORECAST
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireForecast
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Where
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "faire_forecasts")
@Table(name = "faire_forecasts")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbFaireForecast : DbTimestampedEntity, Wireable<FaireForecast>, DbExposedEntity<FAIRE_FORECAST> {
    @javax.persistence.Id
    @Column
    override lateinit var id: Id<DbFaireForecast>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(unique = true, nullable = false)
    override lateinit var token: Token<FAIRE_FORECAST>
        protected set

    @Column
    var title: String = ""

    @Column
    var edition: String = ""

    @Column
    var forecastDescription: String? = ""

    @Column
    var forecastBody: String? = ""

    @OneToMany(mappedBy = "faireForecast", fetch = FetchType.LAZY)
    @OrderBy("order_index")
    @Where(clause = "deleted = false")
    var faireForecastTrends: MutableList<DbFaireForecastTrend> = mutableListOf()

    @Column
    var deleted: Boolean = false

    val trends: List<DbTrend>
        get() = faireForecastTrends.map { it.trend }

    private constructor(
        token: Token<FAIRE_FORECAST>,
        title: String,
        edition: String,
        forecastDescription: String?,
        forecastBody: String?,
    ) : super() {
        id = Id.generate()
        this.token = token
        this.edition = edition
        this.title = title
        this.forecastDescription = forecastDescription
        this.forecastBody = forecastBody
    }

    override fun toWire(wireAdapter: WireAdapter): FaireForecast {
        return FaireForecast(
            title = title,
            token = token.id,
            edition = edition,
            trends = faireForecastTrends.map { wireAdapter.toWire(it.trend) },
            forecastDescription = forecastDescription,
            forecastBody = forecastBody,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val faireForecastTrendFactory: DbFaireForecastTrend.Factory,
    ) {
        fun create(
            session: WriteSession,
            token: Token<FAIRE_FORECAST>,
            title: String,
            edition: String,
            forecastDescription: String? = null,
            forecastBody: String? = null,
            trends: List<DbTrend> = listOf(),
        ): Id<DbFaireForecast> {
            val savedForecast = session.save(
                DbFaireForecast(
                    token = token,
                    title = title,
                    edition = edition,
                    forecastDescription = forecastDescription,
                    forecastBody = forecastBody,
                ),
            )
            for ((order, trend) in trends.withIndex()) {
                faireForecastTrendFactory.create(session, savedForecast, trend, order)
            }
            return savedForecast.id
        }
    }
}
