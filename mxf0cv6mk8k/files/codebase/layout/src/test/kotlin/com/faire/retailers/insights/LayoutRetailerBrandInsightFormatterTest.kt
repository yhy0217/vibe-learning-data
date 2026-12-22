package com.faire.retailers.insights

import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.gson.adapters.TokenTypeAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.persistence.DbBrandPromoCollection
import com.faire.layout.persistence.DbProductBasedCollection
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.ProductBasedCollectionQueries
import com.faire.localization.NoopDateFormatter
import com.faire.localization.NoopStringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.retailer.RetailerBrandInsight.InsightType
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PRODUCT_BASED_COLLECTION
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_PROMOTION
import com.faire.proto.retailer.RetailerBrandInsight.InsightType.NEW_TO_FAIRE_SOURCE
import com.faire.retailers.insights.RetailerBrandInsightContent.NewProductBasedCollectionContent
import com.faire.retailers.insights.RetailerBrandInsightContent.NewPromotionContent
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.INSIGHTS_UPDATES_HUB)
internal class LayoutRetailerBrandInsightFormatterTest {

    private val brandPromoDescriptions: BrandPromoDescriptions = mockk()
    private val wireCache: WireCache = mockk()
    private val resolver: RetailerEligiblePromoCollectionResolver = mockk()
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider = mockk()
    private val wireAdapter: WireAdapter = mockk()
    private val transactor: Transactor = mockk()
    private val session: ReadSession = mockk()
    private val gson: Gson = GsonBuilder()
        .registerTypeHierarchyAdapter(TokenType::class.java, TokenTypeAdapter())
        .create()

    private lateinit var formatter: LayoutRetailerBrandInsightFormatter
    private lateinit var clock: TestClock
    private lateinit var currentTime: DateTime

    @BeforeEach
    fun setup() {
        clock = TestClock()
        currentTime = DateTime(2024, 1, 1, 12, 0, 0)
        clock.setNow(currentTime)

        every { transactor.callReplicaReadOnly<Any?>(any()) } answers {
            firstArg<(ReadSession) -> Any?>().invoke(session)
        }

        formatter = LayoutRetailerBrandInsightFormatter(
            clock = clock,
            stringTranslator = NoopStringTranslator(),
            urlFactoryBuilderProvider = urlFactoryBuilderProvider,
            brandPromoDescriptions = brandPromoDescriptions,
            wireCache = wireCache,
            gson = gson,
            dateFormatter = NoopDateFormatter(),
            transactor = transactor,
            retailerEligiblePromoCollectionResolver = resolver,
            wireAdapter = wireAdapter,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductBasedCollectionQueries)
    }

    @Test
    fun `getTimeSince returns correct format for each time bucket`() {
        assertThat(formatter.getTimeSince(currentTime.minusYears(2))).isEqualTo("retailer_brand_insights.time_since.year:2")
        assertThat(formatter.getTimeSince(currentTime.minusMonths(3))).isEqualTo("retailer_brand_insights.time_since.month:3")
        assertThat(formatter.getTimeSince(currentTime.minusWeeks(2))).isEqualTo("retailer_brand_insights.time_since.week:2")
        assertThat(formatter.getTimeSince(currentTime.minusDays(3))).isEqualTo("retailer_brand_insights.time_since.day:3")
        assertThat(formatter.getTimeSince(currentTime.minusHours(6))).isEqualTo("retailer_brand_insights.time_since.hour:6")
    }

    @Test
    fun `getTimeSince rounds up to 1 hour for sub-hour durations`() {
        assertThat(formatter.getTimeSince(currentTime.minusMinutes(30))).isEqualTo("retailer_brand_insights.time_since.hour:1")
        assertThat(formatter.getTimeSince(currentTime.minusSeconds(1))).isEqualTo("retailer_brand_insights.time_since.hour:1")
        assertThat(formatter.getTimeSince(currentTime.plusHours(1))).isEqualTo("retailer_brand_insights.time_since.hour:1")
    }

    @Test
    fun `getFormattedTimeSince returns minute format for sub-hour durations`() {
        assertThat(formatter.getFormattedTimeSince(currentTime)).isEqualTo("retailer_brand_insights.time_since.minute:1")
        assertThat(formatter.getFormattedTimeSince(currentTime.minusMinutes(30))).isEqualTo("retailer_brand_insights.time_since.minute:30")
        assertThat(formatter.getFormattedTimeSince(currentTime.minusMinutes(59))).isEqualTo("retailer_brand_insights.time_since.minute:59")
    }

    @Test
    fun `getFormattedTimeSince returns hour and day formats`() {
        assertThat(formatter.getFormattedTimeSince(currentTime.minusHours(1))).isEqualTo("retailer_brand_insights.time_since.hour:1")
        assertThat(formatter.getFormattedTimeSince(currentTime.minusHours(23))).isEqualTo("retailer_brand_insights.time_since.hour:23")
        assertThat(formatter.getFormattedTimeSince(currentTime.minusDays(1))).isEqualTo("retailer_brand_insights.time_since.day:1")
        assertThat(formatter.getFormattedTimeSince(currentTime.minusDays(2))).isEqualTo("retailer_brand_insights.time_since.day:2")
    }

    @Test
    fun `getFormattedTimeSince returns long date format for 3 or more days ago`() {
        assertThat(formatter.getFormattedTimeSince(currentTime.minusDays(3))).isEqualTo("2023-12-29T12:00:00.000Z")
        assertThat(formatter.getFormattedTimeSince(currentTime.minusWeeks(1))).isEqualTo("2023-12-25T12:00:00.000Z")
    }

    @Test
    fun `getFormattedTimeSince returns 1 minute for future dates`() {
        assertThat(formatter.getFormattedTimeSince(currentTime.plusMinutes(30))).isEqualTo("retailer_brand_insights.time_since.minute:1")
    }

    @Test
    fun `getFormattedBrandName wraps in bold tags`() {
        assertThat(formatter.getFormattedBrandName("Short Brand", false)).isEqualTo("<b>Short Brand</b>")
        assertThat(formatter.getFormattedBrandName("Short Brand", false, true)).isEqualTo("<b>Short Brand:</b>")
        assertThat(formatter.getFormattedBrandName("", false)).isEqualTo("<b></b>")
    }

    @Test
    fun `getFormattedBrandName truncates names over 20 characters`() {
        assertThat(formatter.getFormattedBrandName("Exactly 20 chars!!!!", true)).isEqualTo("<b>Exactly 20 chars!!!!</b>")
        assertThat(formatter.getFormattedBrandName("Exactly 21 chars!!!!!", true)).isEqualTo("<b>Exactly 21 chars!...</b>")
        assertThat(
            formatter.getFormattedBrandName("This is a very long brand name that exceeds the limit", true, true),
        ).isEqualTo("<b>This is a very lo...:</b>")
    }

    @Test
    fun `getFormattedBrandName collapses trailing space before ellipsis`() {
        assertThat(formatter.getFormattedBrandName("Really long name for brand", true)).isEqualTo("<b>Really long name...</b>")
    }

    @Test
    fun `getSubtitle returns localized string for NEW_TO_FAIRE_SOURCE`() {
        val result = formatter.getSubtitle(
            type = NEW_TO_FAIRE_SOURCE,
            content = "",
            retailerToken = Token.generate<RETAILER>(),
            productCount = 0,
        )

        assertThat(result).isEqualTo("retailer_brand_insights.new_to_faire_source.short.title")
    }

    @ParameterizedTest
    @EnumSource(value = InsightType::class, names = ["NEW_TO_FAIRE_SOURCE", "BACK_IN_STOCK"])
    fun `getCtaLink returns brand link`(type: InsightType) {
        val brandToken = Token.generate<BRAND>()
        val expectedUrl = "https://www.faire.com/brand/$brandToken".toHttpUrl()
        val urlFactory = mockk<UrlFactory>()
        val urlFactoryBuilder = mockk<UrlFactory.Builder>()
        every { urlFactoryBuilderProvider.get() } returns urlFactoryBuilder
        every { urlFactoryBuilder.build(viewOnTheWeb = true) } returns urlFactory
        every { urlFactory.brandPage(brandToken) } returns expectedUrl

        val result = formatter.getCtaLink(
            type = type,
            brandToken = brandToken,
            content = "",
            isMobileApp = false,
        )

        assertThat(result).isEqualTo(expectedUrl.encodedPath)
    }

    @ParameterizedTest
    @EnumSource(value = InsightType::class, names = ["ZIPCODE_PROTECTION_EXPIRING", "INSIGHT_TYPE_UNKNOWN"])
    fun `getCtaLink returns null for types without a destination`(type: InsightType) {
        val result = formatter.getCtaLink(
            type = type,
            brandToken = Token.generate<BRAND>(),
            content = "",
            isMobileApp = false,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getSubtitle uses eligible collection when resolver returns one`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val storedCollectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
        val targetedPromo = BrandPromo(discountBps = 1800)
        val targetedCollection = BrandPromoCollection(
            token = Token.generate<BRAND_PROMO_COLLECTION>().id,
            brandToken = brandToken.id,
            type = BrandPromoCollection.Type.TIERED,
            promos = listOf(targetedPromo),
        )

        every { resolver.resolve(brandToken, retailerToken) } returns targetedCollection
        every { wireCache.getRetailer(retailerToken) } returns LayoutRetailer(token = retailerToken.id)
        every { brandPromoDescriptions.getDescription(any(), listOf(targetedPromo), null, false, false) } returns
            "18% off + Free Shipping"

        val content = gson.toJson(NewPromotionContent(brandPromoCollectionToken = storedCollectionToken))
        val result = formatter.getSubtitle(
            type = NEW_PROMOTION,
            content = content,
            retailerToken = retailerToken,
            productCount = 0,
            brandToken = brandToken,
        )

        assertThat(result).isEqualTo("18% off + Free Shipping")
    }

    @Test
    fun `getSubtitle falls back to stored collection when resolver returns null`() {
        val brandToken = Token.generate<BRAND>()
        val retailerToken = Token.generate<RETAILER>()
        val storedCollectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
        val broadPromo = BrandPromo(discountBps = 1000)
        val storedCollection = BrandPromoCollection(
            token = storedCollectionToken.id,
            brandToken = brandToken.id,
            type = BrandPromoCollection.Type.TIERED,
            promos = listOf(broadPromo),
        )

        every { resolver.resolve(brandToken, retailerToken) } returns null
        every {
            wireCache.getEntitiesBatchedString<BRAND_PROMO_COLLECTION, BrandPromoCollection, DbBrandPromoCollection>(
                eq(DbBrandPromoCollection.WIRE_CACHE_NAME),
                any(),
                any(),
                any(),
            )
        } returns mapOf(storedCollectionToken.id to storedCollection)
        every { wireCache.getRetailer(retailerToken) } returns LayoutRetailer(token = retailerToken.id)
        every { brandPromoDescriptions.getDescription(any(), listOf(broadPromo), null, false, false) } returns
            "Free Shipping"

        val content = gson.toJson(NewPromotionContent(brandPromoCollectionToken = storedCollectionToken))
        val result = formatter.getSubtitle(
            type = NEW_PROMOTION,
            content = content,
            retailerToken = retailerToken,
            productCount = 0,
            brandToken = brandToken,
        )

        assertThat(result).isEqualTo("Free Shipping")
    }

    @Test
    fun `getSubtitle for NEW_PRODUCT_BASED_COLLECTION uses the retailer-locale name, not just the first row`() {
        mockkObject(ProductBasedCollectionQueries)

        val collectionToken = Token.generate<PRODUCT_BASED_COLLECTION>()
        val collection = mockk<DbProductBasedCollection>()
        val localizedDataForRetailerLocale = mockk<DbProductBasedCollection.DbLocalizedData>()

        every {
            ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session,
                collectionToken,
                listOf(ProductBasedCollectionState.PUBLISHED),
            )
        } returns collection
        every { wireAdapter.getDataForLocale(collection) } returns localizedDataForRetailerLocale
        every { localizedDataForRetailerLocale.name } returns "Fraser Fir Luxe Edition Holiday Candles"

        val content = gson.toJson(NewProductBasedCollectionContent(productBasedCollectionToken = collectionToken))
        val result = formatter.getSubtitle(
            type = NEW_PRODUCT_BASED_COLLECTION,
            content = content,
            retailerToken = Token.generate<RETAILER>(),
            productCount = 0,
        )

        assertThat(result).isEqualTo("Fraser Fir Luxe Edition Holiday Candles")
    }

    @Test
    fun `getSubtitle for NEW_PRODUCT_BASED_COLLECTION falls back to an available row when the retailer locale is missing a translation`() {
        mockkObject(ProductBasedCollectionQueries)

        val collectionToken = Token.generate<PRODUCT_BASED_COLLECTION>()
        val collection = mockk<DbProductBasedCollection>()
        val fallbackLocalizedData = mockk<DbProductBasedCollection.DbLocalizedData>()

        every {
            ProductBasedCollectionQueries.singleOrNullByTokenAndStates(
                session,
                collectionToken,
                listOf(ProductBasedCollectionState.PUBLISHED),
            )
        } returns collection
        every { wireAdapter.getDataForLocale(collection) } returns null
        every { collection.localizedData } returns mutableListOf(fallbackLocalizedData)
        every { fallbackLocalizedData.name } returns "Fraser Fir Luxe Edition Holiday Candles"

        val content = gson.toJson(NewProductBasedCollectionContent(productBasedCollectionToken = collectionToken))
        val result = formatter.getSubtitle(
            type = NEW_PRODUCT_BASED_COLLECTION,
            content = content,
            retailerToken = Token.generate<RETAILER>(),
            productCount = 0,
        )

        assertThat(result).isEqualTo("Fraser Fir Luxe Edition Holiday Candles")
    }
}
