package com.faire.layout.persistence

import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.TrendImage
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
@Entity(name = "trend_images")
@Table(name = "trend_images")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbTrendImage : DbTimestampedEntity, Wireable<TrendImage> {
    @javax.persistence.Id
    override lateinit var id: Id<DbTrendImage>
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
    var url: String? = null

    @Column(columnDefinition = "TEXT")
    var caption: String? = null

    @Column
    var orderIndex: Int = 0

    @Column
    var deleted: Boolean = false

    private constructor(trend: DbTrend, url: String?, caption: String?, orderIndex: Int) : super() {
        id = Id.generate()
        this.trend = trend
        this.url = url
        this.caption = caption
        this.orderIndex = orderIndex
    }

    override fun toWire(wireAdapter: WireAdapter): TrendImage {
        return TrendImage(
            url = url,
            caption = caption,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            trend: DbTrend,
            url: String? = null,
            caption: String? = null,
            orderIndex: Int = 0,
        ): DbTrendImage {
            return session.save(
                DbTrendImage(
                    trend = trend,
                    url = url,
                    caption = caption,
                    orderIndex = orderIndex,
                ),
            )
        }
    }
}
