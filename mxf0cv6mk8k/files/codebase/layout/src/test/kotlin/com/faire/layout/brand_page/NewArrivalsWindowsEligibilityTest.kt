package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.ResultsSubsetCount
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.filters.brands.ResultsSubsetKeys
import com.faire.search.settings.BrandPageCategoryNavigationUxSetting.BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514
import com.faire.search.settings.BrandPageNewTabDateSectionsEnabledSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_ENABLED_261104
import com.faire.search.settings.BrandPageNewTabDateSectionsXpSetting.BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class NewArrivalsWindowsEligibilityTest {
    private val settings = mockk<Settings>()
    private val eligibility = NewArrivalsWindowsEligibility(settings)
    private val sessionData = mockk<RetailerSessionData> {
        every { retailerToken } returns Token.generate<RETAILER>()
    }

    @Test
    fun `assigns the XP and reports treatment for an eligible treatment retailer`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)

        val decision = eligibility.forTabRow(sessionData, weeklyCount(5))

        assertThat(decision).isEqualTo(NewArrivalsWindowsDecision.TREATMENT)
        assertThat(decision.settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
    }

    @Test
    fun `assigns the XP without treatment for an eligible control retailer`() {
        stubSettings(killSwitch = true, catnav = true, xp = false)

        val decision = eligibility.forTabRow(sessionData, weeklyCount(5))

        assertThat(decision).isEqualTo(NewArrivalsWindowsDecision.CONTROL)
        assertThat(decision.settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
    }

    @Test
    fun `is not eligible when the kill switch is off`() {
        stubSettings(killSwitch = false, catnav = true, xp = true)

        assertThat(eligibility.forTabRow(sessionData, weeklyCount(5))).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `is not eligible when category navigation is off`() {
        stubSettings(killSwitch = true, catnav = false, xp = true)

        assertThat(eligibility.forTabRow(sessionData, weeklyCount(5))).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `is not eligible when the weekly count is zero or missing`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)

        assertThat(eligibility.forTabRow(sessionData, weeklyCount(0))).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
        assertThat(eligibility.forTabRow(sessionData, null)).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `is not eligible when the subset is not the weekly count`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)

        val decision = eligibility.forTabRow(sessionData, ResultsSubsetCount(subsetKey = "other", count = 5))

        assertThat(decision).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `is not eligible without a retailer session`() {
        val nonRetailerSession = mockk<SessionData> { every { retailerToken } returns null }

        val decision = eligibility.forTabRow(nonRetailerSession, weeklyCount(5))

        assertThat(decision).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `assigns nothing when not eligible`() {
        assertThat(NewArrivalsWindowsDecision.NOT_ELIGIBLE.settingsToAssignOnView).isEmpty()
    }

    @Test
    fun `never records an assignment`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)

        eligibility.forTabRow(sessionData, weeklyCount(5))

        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104)
        }
    }

    @Test
    fun `grid assigns the XP in both arms for the New tab with a blank query`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)
        val treatment = eligibility.forGrid(sessionData, listOf(SearchFilterKeys.NEW_ARRIVALS_KEY), null)
        stubSettings(killSwitch = true, catnav = true, xp = false)
        val control = eligibility.forGrid(sessionData, listOf(SearchFilterKeys.NEW_ARRIVALS_KEY), " ")

        assertThat(treatment).isEqualTo(NewArrivalsWindowsDecision.TREATMENT)
        assertThat(control).isEqualTo(NewArrivalsWindowsDecision.CONTROL)
        assertThat(treatment.settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
        assertThat(control.settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
    }

    @Test
    fun `grid treats a date window key as the New tab`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)

        val decision = eligibility.forGrid(sessionData, listOf("${SearchFilterKeys.NEW_ARRIVALS_KEY}|this_week"), null)

        assertThat(decision.settingsToAssignOnView).containsExactly(BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104.name)
    }

    @Test
    fun `grid is not eligible when the kill switch or category navigation is off`() {
        val keys = listOf(SearchFilterKeys.NEW_ARRIVALS_KEY)
        stubSettings(killSwitch = false, catnav = true, xp = true)
        assertThat(eligibility.forGrid(sessionData, keys, null)).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
        stubSettings(killSwitch = true, catnav = false, xp = true)
        assertThat(eligibility.forGrid(sessionData, keys, null)).isEqualTo(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `grid is not eligible for another tab, a query or no retailer`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)
        val nonRetailerSession = mockk<SessionData> { every { retailerToken } returns null }

        val otherTab = eligibility.forGrid(sessionData, listOf(SearchFilterKeys.BESTSELLERS_KEY), null)
        val withQuery = eligibility.forGrid(sessionData, listOf(SearchFilterKeys.NEW_ARRIVALS_KEY), "mug")
        val loggedOut = eligibility.forGrid(nonRetailerSession, listOf(SearchFilterKeys.NEW_ARRIVALS_KEY), null)

        assertThat(listOf(otherTab, withQuery, loggedOut)).containsOnly(NewArrivalsWindowsDecision.NOT_ELIGIBLE)
    }

    @Test
    fun `grid never records an assignment`() {
        stubSettings(killSwitch = true, catnav = true, xp = true)

        eligibility.forGrid(sessionData, listOf(SearchFilterKeys.NEW_ARRIVALS_KEY), null)

        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104)
        }
    }

    private fun weeklyCount(count: Long): ResultsSubsetCount {
        return ResultsSubsetCount(subsetKey = ResultsSubsetKeys.DAYS_SINCE_FIRST_PURCHASABLE_UNDER_7, count = count)
    }

    private fun stubSettings(killSwitch: Boolean, catnav: Boolean, xp: Boolean) {
        every { settings.get(sessionData, BRAND_PAGE_NEW_TAB_DATE_SECTIONS_ENABLED_261104) } returns killSwitch
        every { settings.get(sessionData, BRAND_PAGE_CATEGORY_NAVIGATION_UX_260514) } returns catnav
        every { settings.get(sessionData, BRAND_PAGE_NEW_TAB_DATE_SECTIONS_XP_261104) } returns xp
    }
}
