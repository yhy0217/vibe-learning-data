package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryPathIdentifiers
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.CatNavLayoutSetting.SCROLL_AWAY_FILTER_BAR_MOBILE_261201
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ELIGIBLE_CATEGORY_PATH_IDENTIFIER = "women"

@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class ScrollAwayFilterBarModeResolverTest {
    private val requestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns true
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getIfInScope() } returns requestInformation
    }
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
    private val settings = mockk<Settings> {
        every { getAndRecordAssignment(retailerSessionData, SCROLL_AWAY_FILTER_BAR_MOBILE_261201) } returns true
    }
    private val resolver = ScrollAwayFilterBarModeResolver(
        actionScopedRequestInformation = actionScopedRequestInformation,
        settings = settings,
    )

    @Test
    fun `mobile retailer in treatment gets SCROLL_AWAY and is assigned`() {
        assertThat(resolver.resolve(retailerSessionData)).isEqualTo(FilterBarMode.SCROLL_AWAY)
        verify(exactly = 1) { settings.getAndRecordAssignment(retailerSessionData, SCROLL_AWAY_FILTER_BAR_MOBILE_261201) }
    }

    @Test
    fun `mobile retailer in control leaves the mode unset`() {
        every { settings.getAndRecordAssignment(retailerSessionData, SCROLL_AWAY_FILTER_BAR_MOBILE_261201) } returns false

        assertThat(resolver.resolve(retailerSessionData)).isNull()
    }

    @Test
    fun `web leaves the mode unset without reading the setting`() {
        every { requestInformation.isMobileApp } returns false

        assertThat(resolver.resolve(retailerSessionData)).isNull()
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), SCROLL_AWAY_FILTER_BAR_MOBILE_261201) }
    }

    @Test
    fun `logged out mobile request leaves the mode unset without reading the setting`() {
        val loggedOutSessionData = mockk<SessionData> {
            every { retailerToken } returns null
        }

        assertThat(resolver.resolve(loggedOutSessionData)).isNull()
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), SCROLL_AWAY_FILTER_BAR_MOBILE_261201) }
    }

    @Test
    fun `eligible category page in treatment gets SCROLL_AWAY`() {
        val filterBarMode = resolver.resolveForCategoryPage(retailerSessionData, ELIGIBLE_CATEGORY_PATH_IDENTIFIER)

        assertThat(filterBarMode).isEqualTo(FilterBarMode.SCROLL_AWAY)
    }

    @Test
    fun `reorder hub category page leaves the mode unset without reading the setting`() {
        val filterBarMode = resolver.resolveForCategoryPage(retailerSessionData, CategoryPathIdentifiers.REORDER_HUB)

        assertThat(filterBarMode).isNull()
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), SCROLL_AWAY_FILTER_BAR_MOBILE_261201) }
    }

    @Test
    fun `faire source category page leaves the mode unset without reading the setting`() {
        val filterBarMode = resolver.resolveForCategoryPage(retailerSessionData, CategoryPathIdentifiers.FAIRE_SOURCE)

        assertThat(filterBarMode).isNull()
        verify(exactly = 0) { settings.getAndRecordAssignment(any<RetailerSessionData>(), SCROLL_AWAY_FILTER_BAR_MOBILE_261201) }
    }
}
