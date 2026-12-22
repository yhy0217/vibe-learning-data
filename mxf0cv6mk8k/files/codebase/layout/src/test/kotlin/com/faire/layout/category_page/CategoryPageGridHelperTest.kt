package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.FAIRE_SOURCE
import com.faire.category.CategoryPathIdentifiers.FALL_SHOP
import com.faire.common.RetailerToken
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REGULAR_PATH_IDENTIFIER = "home_living"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridHelperTest {
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val retailerTokenProvider = mockk<ActionScopedOptional<RetailerToken>>()
    private val helper = CategoryPageGridHelper(
        retailerTokenProvider = retailerTokenProvider,
    )

    @BeforeEach
    fun setUp() {
        every { retailerTokenProvider.getIfInScope() } returns RetailerToken(retailerToken)
    }

    @Test
    fun `the retailer token comes from the action scope`() {
        assertThat(helper.getRetailerToken()).isEqualTo(retailerToken)
    }

    @Test
    fun `there is no retailer token outside a retailer session`() {
        every { retailerTokenProvider.getIfInScope() } returns null

        assertThat(helper.getRetailerToken()).isNull()
    }

    @Test
    fun `the top section is extra large on web and unset in the apps`() {
        assertThat(helper.getTopSectionContentWidth(isWeb = true)).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        assertThat(helper.getTopSectionContentWidth(isWeb = false)).isNull()
    }

    @Test
    fun `the FPS section width is unset in the apps`() {
        assertThat(helper.getFpsSectionContentWidth(isWeb = false, categoryPathIdentifier = FAIRE_SOURCE)).isNull()
    }

    @Test
    fun `the FPS section is large on Faire Source on web`() {
        assertThat(helper.getFpsSectionContentWidth(isWeb = true, categoryPathIdentifier = FAIRE_SOURCE))
            .isEqualTo(ContentWidth.DESKTOP_LARGE)
    }

    @Test
    fun `the FPS section is extra large on a seasonal hub on web`() {
        assertThat(helper.getFpsSectionContentWidth(isWeb = true, categoryPathIdentifier = FALL_SHOP))
            .isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `the FPS section is extra large on a regular category on web`() {
        assertThat(helper.getFpsSectionContentWidth(isWeb = true, categoryPathIdentifier = REGULAR_PATH_IDENTIFIER))
            .isEqualTo(ContentWidth.DESKTOP_XLARGE)
    }

    @Test
    fun `the FPS section is padded on a seasonal hub on iOS`() {
        assertThat(helper.getFpsSectionTopPadding(requestInformation(isIos = true), FALL_SHOP))
            .isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.XL))
    }

    @Test
    fun `the FPS section is not padded on a regular category on iOS`() {
        assertThat(helper.getFpsSectionTopPadding(requestInformation(isIos = true), REGULAR_PATH_IDENTIFIER)).isNull()
    }

    @Test
    fun `the FPS section is not padded on a seasonal hub off iOS`() {
        assertThat(helper.getFpsSectionTopPadding(requestInformation(isIos = false), FALL_SHOP)).isNull()
        assertThat(helper.getFpsSectionTopPadding(null, FALL_SHOP)).isNull()
    }

    @Test
    fun `filter bar logging data carries the request id`() {
        assertThat(helper.getFilterBarLoggingData("request-id")).isEqualTo(
            ComponentLoggingData(
                componentType = "FILTER_BAR_COMPONENT",
                componentName = "FilterBarComponent",
                requestId = "request-id",
                componentContainerDefinition = null,
            ),
        )
    }

    private fun requestInformation(isIos: Boolean): RequestInformation = mockk {
        every { isIosApp } returns isIos
    }
}
