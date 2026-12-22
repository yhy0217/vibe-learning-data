package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextAccessibilityAttribute.TEXT_ACCESSIBILITY_ATTRIBUTE_H1
import com.faire.proto.data.TextStyleType
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.ResponsePaginationData
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageResultsHeaderProducerTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()
    private val headerCommunityComponentResolver = mockk<HeaderCommunityComponentResolver>()
    private val producer = producer(isDualWriteEnabled = false)

    @Test
    fun `builds results header when query is present on page 1 with results`() {
        val sessionData = navUxTreatmentSessionData()
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData) } returns false
        every {
            stringTranslator.get("layout.brand_page.query_results_message.v2", mapOf("query" to "candles"))
        } returns "Results for \"candles\""

        val searchResponse = searchResponse(totalResults = 1)

        val resultsHeader = producer.produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse,
            requestId = "req-id",
            sessionData = sessionData,
        )

        with(resultsHeader!!) {
            assertThat(headerComponent!!.title!!.text).isEqualTo("Results for \"candles\"")
            assertThat(loggingData!!.componentName).isEqualTo("brand_page_results_header")
            assertThat(loggingData!!.requestId).isEqualTo("req-id")
            assertThat(loggingData!!.componentContainerDefinition).isNull()
            assertThat(style!!.responsiveHorizontalSpacing!!.mobileAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(style!!.responsiveBottomSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        }
    }

    @Test
    fun `sends the results header title as SDUIText when dual write is enabled`() {
        val sessionData = navUxTreatmentSessionData()
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData) } returns false
        every {
            stringTranslator.get("layout.brand_page.query_results_message.v2", mapOf("query" to "candles"))
        } returns "Results for \"candles\""

        val resultsHeader = producer(isDualWriteEnabled = true).produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse(totalResults = 1),
            requestId = "req-id",
            sessionData = sessionData,
        )

        with(resultsHeader!!.headerComponent!!) {
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(titleElement)
                .isEqualTo(SDUITextFactory.convertTextElementToSDUIText(title!!, TEXT_ACCESSIBILITY_ATTRIBUTE_H1))
        }
    }

    @Test
    fun `builds community results header when header community component is enabled`() {
        val sessionData = navUxTreatmentSessionData()
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData) } returns true
        every {
            stringTranslator.get("layout.brand_page.query_results_message.v2", mapOf("query" to "candles"))
        } returns "Results for \"candles\""

        val resultsHeader = producer.produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse(totalResults = 1),
            requestId = "req-id",
            sessionData = sessionData,
        )

        with(resultsHeader!!) {
            assertThat(headerComponent).isNull()
            val titleSegment = headerCommunityComponent!!.text!!.title!!.slateTextSegments.single()
            assertThat(titleSegment.content).isEqualTo("Results for \"candles\"")
            assertThat(titleSegment.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(loggingData!!.componentName).isEqualTo("brand_page_results_header")
            assertThat(loggingData!!.requestId).isEqualTo("req-id")
            assertThat(style!!.responsiveTopSpacing!!.mobileAndAbove).isEqualTo(Spacing.S)
        }
    }

    @Test
    fun `community results header is unchanged when dual write is enabled`() {
        val sessionData = navUxTreatmentSessionData()
        every { headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionData) } returns true
        every {
            stringTranslator.get("layout.brand_page.query_results_message.v2", mapOf("query" to "candles"))
        } returns "Results for \"candles\""

        val disabledHeader = producer.produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse(totalResults = 1),
            requestId = "req-id",
            sessionData = sessionData,
        )
        val enabledHeader = producer(isDualWriteEnabled = true).produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse(totalResults = 1),
            requestId = "req-id",
            sessionData = sessionData,
        )

        assertThat(enabledHeader!!.headerComponent).isNull()
        assertThat(enabledHeader.headerCommunityComponent).isEqualTo(disabledHeader!!.headerCommunityComponent)
    }

    @Test
    fun `omits results header when query is blank`() {
        val sessionData = navUxTreatmentSessionData()
        val searchResponse = searchResponse(totalResults = 1)

        val resultsHeader = producer.produces(
            query = "   ",
            pageNumber = 1L,
            searchResponse = searchResponse,
            requestId = "req-id",
            sessionData = sessionData,
        )

        assertThat(resultsHeader).isNull()
    }

    @Test
    fun `omits results header on page 2 even when query is present`() {
        val sessionData = navUxTreatmentSessionData()
        val searchResponse = searchResponse(totalResults = 50)

        val resultsHeader = producer.produces(
            query = "candles",
            pageNumber = 2L,
            searchResponse = searchResponse,
            requestId = "req-id",
            sessionData = sessionData,
        )

        assertThat(resultsHeader).isNull()
    }

    @Test
    fun `omits results header when there are zero total results`() {
        val sessionData = navUxTreatmentSessionData()
        val searchResponse = searchResponse(totalResults = 0)

        val resultsHeader = producer.produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse,
            requestId = "req-id",
            sessionData = sessionData,
        )

        assertThat(resultsHeader).isNull()
    }

    @Test
    fun `omits results header when retailer is not in nav ux treatment`() {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514) } returns false

        val searchResponse = searchResponse(totalResults = 1)

        val resultsHeader = producer.produces(
            query = "candles",
            pageNumber = 1L,
            searchResponse = searchResponse,
            requestId = "req-id",
            sessionData = sessionData,
        )

        assertThat(resultsHeader).isNull()
    }

    private fun producer(isDualWriteEnabled: Boolean): BrandPageResultsHeaderProducer {
        return BrandPageResultsHeaderProducer(
            stringTranslator = stringTranslator,
            settings = settings,
            headerCommunityComponentResolver = headerCommunityComponentResolver,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(isEnabled = isDualWriteEnabled),
        )
    }

    private fun navUxTreatmentSessionData(): RetailerSessionData {
        val sessionData = mockk<RetailerSessionData> {
            every { retailerToken } returns Token.generate<RETAILER>()
        }
        every { settings.get(sessionData, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514) } returns true
        every { settings.get(sessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103) } returns false
        return sessionData
    }

    private fun searchResponse(totalResults: Long): SearchBrandProductsClient.SearchBrandProductResponse {
        return SearchBrandProductsClient.SearchBrandProductResponse(
            productTokens = listOf(),
            paginationData = ResponsePaginationData(
                pageNumber = 1,
                pageSize = 24,
                pageCount = 1,
                totalResults = totalResults,
            ),
            requestId = "req-id",
            cachedRequestId = null,
        )
    }
}
