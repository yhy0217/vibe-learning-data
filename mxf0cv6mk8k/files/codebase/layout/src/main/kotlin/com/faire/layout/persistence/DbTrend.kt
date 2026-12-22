package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.RETAILER_LAYOUT_ELEMENTS
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.Trend
import com.faire.proto.data.TrendImage
import com.faire.proto.data.TrendProduct
import com.faire.proto.data.TrendQuote
import com.faire.proto.data.TrendStat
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
@Entity(name = "trends")
@Table(name = "trends")
@TagProductArea(RETAILER_LAYOUT_ELEMENTS)
internal class DbTrend : DbTimestampedEntity, DbExposedEntity<TREND>, Wireable<Trend> {
    @javax.persistence.Id
    @Column
    override lateinit var id: Id<DbTrend>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(unique = true, nullable = false)
    override lateinit var token: Token<TREND>
        protected set

    @Column
    var title: String? = null

    @Column(columnDefinition = "TEXT")
    var description: String? = null

    @Column
    var headerImageUrl: String? = null

    @Column
    var headerImageWidth: Long? = null

    @Column
    var headerImageHeight: Long? = null

    @Column
    var headerImageAltText: String? = null

    @Column
    var imageCaption: String? = null

    @Column
    var descriptionTitle: String? = null

    @Column
    var descriptionBody: String? = null

    @Column
    var headlineDataTitle: String? = null

    @Column
    var headlineDataBody: String? = null

    @Column
    var statsSource: String? = null

    @Column
    var isActive: Boolean = false

    @OneToMany(mappedBy = "trend", fetch = FetchType.LAZY)
    @Where(clause = "deleted = false")
    @OrderBy("order_index")
    var quotes: MutableList<DbTrendQuote> = mutableListOf()

    @OneToMany(mappedBy = "trend", fetch = FetchType.LAZY)
    @Where(clause = "deleted = false")
    @OrderBy("order_index")
    var stats: MutableList<DbTrendStat> = mutableListOf()

    @OneToMany(mappedBy = "trend", fetch = FetchType.LAZY)
    @Where(clause = "deleted = false")
    @OrderBy("order_index")
    var images: MutableList<DbTrendImage> = mutableListOf()

    @OneToMany(mappedBy = "trend", fetch = FetchType.LAZY)
    @Where(clause = "deleted = false")
    @OrderBy("order_index")
    var products: MutableList<DbTrendProduct> = mutableListOf()

    private constructor(
        token: Token<TREND>,
        title: String?,
        description: String?,
        headerImageUrl: String?,
        headerImageWidth: Long?,
        headerImageHeight: Long?,
        headerImageAltText: String?,
        imageCaption: String?,
        descriptionTitle: String?,
        descriptionBody: String?,
        headlineDataTitle: String?,
        headlineDataBody: String?,
        statsSource: String?,
        isActive: Boolean,
    ) : super() {
        id = Id.generate()
        this.token = token
        this.title = title
        this.description = description
        this.headerImageUrl = headerImageUrl
        this.headerImageWidth = headerImageWidth
        this.headerImageHeight = headerImageHeight
        this.headerImageAltText = headerImageAltText
        this.imageCaption = imageCaption
        this.descriptionTitle = descriptionTitle
        this.descriptionBody = descriptionBody
        this.headlineDataTitle = headlineDataTitle
        this.headlineDataBody = headlineDataBody
        this.statsSource = statsSource
        this.isActive = isActive
    }

    override fun toWire(wireAdapter: WireAdapter): Trend {
        return Trend(
            token = token.id,
            title = title,
            description = description,
            headerImage = if (headerImageUrl != null) {
                Image(
                    url = headerImageUrl,
                    width = headerImageWidth,
                    height = headerImageHeight,
                    altText = headerImageAltText,
                )
            } else {
                null
            },
            imageCaption = imageCaption,
            descriptionTitle = descriptionTitle,
            descriptionBody = descriptionBody,
            headlineDataTitle = headlineDataTitle,
            headlineDataBody = headlineDataBody,
            isActive = isActive,
            quotes = quotes.map { wireAdapter.toWire(it) },
            stats = stats.map { wireAdapter.toWire(it) },
            images = images.map { wireAdapter.toWire(it) },
            products = products.map { wireAdapter.toWire(it) },
            statsSource = statsSource,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val dbTrendQuoteFactory: DbTrendQuote.Factory,
        private val dbTrendStatFactory: DbTrendStat.Factory,
        private val dbTrendImageFactory: DbTrendImage.Factory,
        private val dbTrendProductFactory: DbTrendProduct.Factory,
    ) {

        fun create(
            session: WriteSession,
            token: Token<TREND>,
            title: String? = null,
            description: String? = null,
            headerImageUrl: String? = null,
            headerImageWidth: Long? = null,
            headerImageHeight: Long? = null,
            headerImageAltText: String? = null,
            imageCaption: String? = null,
            descriptionTitle: String? = null,
            descriptionBody: String? = null,
            headlineDataTitle: String? = null,
            headlineDataBody: String? = null,
            statsSource: String? = null,
            isActive: Boolean = false,
            quotes: List<TrendQuote> = listOf(),
            stats: List<TrendStat> = listOf(),
            images: List<TrendImage> = listOf(),
            products: List<TrendProduct> = listOf(),
        ): Id<DbTrend> {
            val savedTrend = session.save(
                DbTrend(
                    token = token,
                    title = title,
                    description = description,
                    headerImageUrl = headerImageUrl,
                    headerImageWidth = headerImageWidth,
                    headerImageHeight = headerImageHeight,
                    headerImageAltText = headerImageAltText,
                    imageCaption = imageCaption,
                    descriptionTitle = descriptionTitle,
                    descriptionBody = descriptionBody,
                    headlineDataTitle = headlineDataTitle,
                    headlineDataBody = headlineDataBody,
                    statsSource = statsSource,
                    isActive = isActive,
                ),
            )

            // Create quotes
            for ((index, quoteProto) in quotes.withIndex()) {
                dbTrendQuoteFactory.create(
                    session = session,
                    trend = savedTrend,
                    title = quoteProto.title,
                    description = quoteProto.description,
                    orderIndex = index,
                )
            }

            // Create stats
            for ((index, statProto) in stats.withIndex()) {
                dbTrendStatFactory.create(
                    session = session,
                    trend = savedTrend,
                    bigNumber = statProto.bigNumber,
                    direction = statProto.direction,
                    description = statProto.description,
                    orderIndex = index,
                )
            }

            // Create images
            for ((index, imageProto) in images.withIndex()) {
                dbTrendImageFactory.create(
                    session = session,
                    trend = savedTrend,
                    url = imageProto.url,
                    caption = imageProto.caption,
                    orderIndex = index,
                )
            }

            // Create products
            for ((index, productProto) in products.withIndex()) {
                dbTrendProductFactory.create(
                    session = session,
                    trend = savedTrend,
                    productToken = productProto.productToken?.toToken(),
                    orderIndex = index,
                )
            }

            return savedTrend.id
        }
    }
}
