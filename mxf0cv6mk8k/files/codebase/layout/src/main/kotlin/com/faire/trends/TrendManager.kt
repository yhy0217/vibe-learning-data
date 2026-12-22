package com.faire.trends

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbTrend
import com.faire.layout.persistence.DbTrendImage
import com.faire.layout.persistence.DbTrendProduct
import com.faire.layout.persistence.DbTrendQuote
import com.faire.layout.persistence.DbTrendStat
import com.faire.layout.persistence.TrendQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Trend
import com.faire.proto.data.TrendImage
import com.faire.proto.data.TrendProduct
import com.faire.proto.data.TrendQuote
import com.faire.proto.data.TrendStat
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class TrendManager @Inject constructor(
    private val transactor: Transactor,
    private val dbTrendFactory: DbTrend.Factory,
    private val dbTrendQuoteFactory: DbTrendQuote.Factory,
    private val dbTrendStatFactory: DbTrendStat.Factory,
    private val dbTrendImageFactory: DbTrendImage.Factory,
    private val dbTrendProductFactory: DbTrendProduct.Factory,
    private val wireAdapter: WireAdapter,
) {
    fun createTrend(trend: Trend): Trend {
        val trendToken = Token.Companion.generate<TokenType.TREND>()

        return transactor.callPrimary { session ->
            dbTrendFactory.create(
                session = session,
                token = trendToken,
                title = trend.title,
                description = trend.description,
                headerImageUrl = trend.headerImage?.url,
                headerImageWidth = trend.headerImage?.width,
                headerImageHeight = trend.headerImage?.height,
                headerImageAltText = trend.headerImage?.altText,
                imageCaption = trend.imageCaption,
                descriptionTitle = trend.descriptionTitle,
                descriptionBody = trend.descriptionBody,
                headlineDataTitle = trend.headlineDataTitle,
                headlineDataBody = trend.headlineDataBody,
                statsSource = trend.statsSource,
                isActive = trend.isActive ?: false,
                quotes = trend.quotes,
                stats = trend.stats,
                images = trend.images,
                products = trend.products,
            )

            val createdTrend = TrendQueries.findByToken(session, trendToken)
            // Force loading of child entities
            createdTrend.quotes.size
            createdTrend.stats.size
            createdTrend.images.size
            createdTrend.products.size
            wireAdapter.toWire(createdTrend)
        }
    }

    fun updateTrend(token: Token<TokenType.TREND>, newTrend: Trend): Trend {
        return transactor.callPrimary { session ->
            val dbTrend = TrendQueries.findByToken(session, token)

            // Update main trend properties
            dbTrend.title = newTrend.title
            dbTrend.description = newTrend.description
            dbTrend.headerImageUrl = newTrend.headerImage?.url
            dbTrend.headerImageWidth = newTrend.headerImage?.width
            dbTrend.headerImageHeight = newTrend.headerImage?.height
            dbTrend.headerImageAltText = newTrend.headerImage?.altText
            dbTrend.imageCaption = newTrend.imageCaption
            dbTrend.descriptionTitle = newTrend.descriptionTitle
            dbTrend.descriptionBody = newTrend.descriptionBody
            dbTrend.headlineDataTitle = newTrend.headlineDataTitle
            dbTrend.headlineDataBody = newTrend.headlineDataBody
            dbTrend.statsSource = newTrend.statsSource
            dbTrend.isActive = newTrend.isActive ?: false

            // Check if child entities have fundamentally changed
            val quotesChanged = hasQuotesChanged(session, dbTrend.quotes, newTrend.quotes)
            val statsChanged = hasStatsChanged(session, dbTrend.stats, newTrend.stats)
            val imagesChanged = hasImagesChanged(session, dbTrend.images, newTrend.images)
            val productsChanged = hasProductsChanged(session, dbTrend.products, newTrend.products)

            // Only perform soft deletion if content has actually changed
            if (quotesChanged) {
                // Soft delete existing quotes
                dbTrend.quotes.forEach { quote ->
                    quote.deleted = true
                    session.update(quote)
                }
                // Create new quotes
                val newQuotes = mutableListOf<DbTrendQuote>()
                for ((index, quoteProto) in newTrend.quotes.withIndex()) {
                    val newQuote = dbTrendQuoteFactory.create(
                        session = session,
                        trend = dbTrend,
                        title = quoteProto.title,
                        description = quoteProto.description,
                        orderIndex = index,
                    )
                    newQuotes.add(newQuote)
                }
                dbTrend.quotes = newQuotes
            }

            if (statsChanged) {
                // Soft delete existing stats
                dbTrend.stats.forEach { stat ->
                    stat.deleted = true
                    session.update(stat)
                }
                // Create new stats
                val newStats = mutableListOf<DbTrendStat>()
                for ((index, statProto) in newTrend.stats.withIndex()) {
                    val newStat = dbTrendStatFactory.create(
                        session = session,
                        trend = dbTrend,
                        bigNumber = statProto.bigNumber,
                        direction = statProto.direction,
                        description = statProto.description,
                        orderIndex = index,
                    )
                    newStats.add(newStat)
                }
                dbTrend.stats = newStats
            }

            if (imagesChanged) {
                // Soft delete existing images
                dbTrend.images.forEach { image ->
                    image.deleted = true
                    session.update(image)
                }
                // Create new images
                val newImages = mutableListOf<DbTrendImage>()
                for ((index, imageProto) in newTrend.images.withIndex()) {
                    val newImage = dbTrendImageFactory.create(
                        session = session,
                        trend = dbTrend,
                        url = imageProto.url,
                        caption = imageProto.caption,
                        orderIndex = index,
                    )
                    newImages.add(newImage)
                }
                dbTrend.images = newImages
            }

            if (productsChanged) {
                // Soft delete existing products
                dbTrend.products.forEach { product ->
                    product.deleted = true
                    session.update(product)
                }
                // Create new products
                val newProducts = mutableListOf<DbTrendProduct>()
                for ((index, productProto) in newTrend.products.withIndex()) {
                    val newProduct = dbTrendProductFactory.create(
                        session = session,
                        trend = dbTrend,
                        productToken = productProto.productToken?.toToken(),
                        orderIndex = index,
                    )
                    newProducts.add(newProduct)
                }
                dbTrend.products = newProducts
            }

            session.update(dbTrend)
            wireAdapter.toWire(dbTrend)
        }
    }

    fun deleteTrend(token: Token<TokenType.TREND>): Boolean {
        return transactor.callPrimary { session ->
            val dbTrend = TrendQueries.findActiveByToken(session, token) ?: return@callPrimary false
            dbTrend.quotes.forEach { quote ->
                quote.deleted = true
                session.update(quote)
            }
            dbTrend.stats.forEach { stat ->
                stat.deleted = true
                session.update(stat)
            }
            dbTrend.images.forEach { image ->
                image.deleted = true
                session.update(image)
            }
            dbTrend.products.forEach { product ->
                product.deleted = true
                session.update(product)
            }
            dbTrend.isActive = false
            session.update(dbTrend)

            return@callPrimary true
        }
    }

    private fun hasQuotesChanged(session: ReadSession, existing: List<DbTrendQuote>, new: List<TrendQuote>): Boolean {
        if (existing.size != new.size) return true
        return existing.zip(new).any { (db, proto) ->
            db.title != proto.title || db.description != proto.description
        }
    }

    private fun hasStatsChanged(session: ReadSession, existing: List<DbTrendStat>, new: List<TrendStat>): Boolean {
        if (existing.size != new.size) return true
        return existing.zip(new).any { (db, proto) ->
            db.bigNumber != proto.bigNumber ||
                db.direction != proto.direction ||
                db.description != proto.description
        }
    }

    private fun hasImagesChanged(session: ReadSession, existing: List<DbTrendImage>, new: List<TrendImage>): Boolean {
        if (existing.size != new.size) return true
        return existing.zip(new).any { (db, proto) ->
            db.url != proto.url || db.caption != proto.caption
        }
    }

    private fun hasProductsChanged(session: ReadSession, existing: List<DbTrendProduct>, new: List<TrendProduct>): Boolean {
        if (existing.size != new.size) return true
        return existing.zip(new).any { (db, proto) ->
            db.productToken?.id != proto.productToken
        }
    }
}
