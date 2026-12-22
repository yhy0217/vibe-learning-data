package com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders

import com.faire.category.CategoryTreeProviderUtils
import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flash_sales.WarehouseSaleManager
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.proto.data.UserGroup
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BROWSE_IDENTIFIER = "women|apparel"
private const val GENERIC_PATH = "flash-sale?seasonal-warehouse-sales=1"
private const val APPAREL_PATH = "flash-sale?filters=category:apparel&seasonal-warehouse-sales=1"
private val RETAILER_TOKEN = "r_retailer".toToken<RETAILER>()

@TagProductArea(ProductArea.FLASH_SALES)
internal class BrowseWarehouseSaleRecommenderTest {
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val browseConfigFetcher = mockk<BrowseConfigFetcher>()
    private val warehouseSaleManager = mockk<WarehouseSaleManager>()
    private val urlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val genericFlashSaleTokenRecommenderFactory = mockk<GenericRecommender.Factory<Token<FLASH_SALE>>>()
    private val categoryTreeProviderUtils = mockk<CategoryTreeProviderUtils>()

    private val recommender = BrowseWarehouseSaleRecommender(
        layoutEntitiesProvider = layoutEntitiesProvider,
        browseConfigFetcher = browseConfigFetcher,
        layoutElementTranslator = mockk<LayoutElementTranslator>(relaxed = true),
        warehouseSaleManager = warehouseSaleManager,
        urlFactoryBuilderProvider = urlFactoryBuilderProvider,
        genericFlashSaleTokenRecommenderFactory = genericFlashSaleTokenRecommenderFactory,
        categoryTreeProviderUtils = categoryTreeProviderUtils,
    )

    @BeforeEach
    fun setUp() {
        mockkStatic("com.faire.recommendations.LayoutRecommenderRetailerExtensionsKt")
        every { RecommenderRetailer.fromLayoutRetailer(any()) } returns mockk(relaxed = true)
        every { layoutEntitiesProvider.getLayoutRetailer(RETAILER_TOKEN) } returns LayoutRetailer()
        every {
            browseConfigFetcher.getRecommendation(
                audience = any(),
                browseIdentifier = BROWSE_IDENTIFIER,
                componentIdentifier = any(),
                genericRecommenderFactory = genericFlashSaleTokenRecommenderFactory,
            )
        } returns listOf(Token.generate<FLASH_SALE>())
        every { warehouseSaleManager.warehouseSalePath() } returns GENERIC_PATH
        every { warehouseSaleManager.warehouseSaleApparelPath() } returns APPAREL_PATH
        val urlFactory = mockk<UrlFactory> {
            every { warehouseSale(any()) } answers { "https://faire.com/${firstArg<String>()}".toHttpUrl() }
        }
        every { urlFactoryBuilderProvider.get().build(viewOnTheWeb = true) } returns urlFactory
    }

    @AfterEach
    fun tearDown() {
        unmockkStatic("com.faire.recommendations.LayoutRecommenderRetailerExtensionsKt")
    }

    @Test
    fun `apparel tree retailer gets the apparel warehouse sale link`() {
        every { categoryTreeProviderUtils.getRetailerUserGroup(RETAILER_TOKEN) } returns UserGroup.APPAREL

        val elements = recommender.recommendBrowseLayout(RETAILER_TOKEN.id, BROWSE_IDENTIFIER)

        assertThat(elements).extracting<String> { it.ctaLink }.containsOnly("https://faire.com/$APPAREL_PATH")
    }

    @Test
    fun `core tree retailer gets the generic warehouse sale link`() {
        every { categoryTreeProviderUtils.getRetailerUserGroup(RETAILER_TOKEN) } returns UserGroup.CORE

        val elements = recommender.recommendBrowseLayout(RETAILER_TOKEN.id, BROWSE_IDENTIFIER)

        assertThat(elements).extracting<String> { it.ctaLink }.containsOnly("https://faire.com/$GENERIC_PATH")
    }
}
