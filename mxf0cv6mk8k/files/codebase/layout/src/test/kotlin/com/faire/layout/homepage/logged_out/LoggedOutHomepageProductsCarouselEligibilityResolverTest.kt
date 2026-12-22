package com.faire.layout.homepage.logged_out

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSessionLocation
import com.faire.layout.homepage.logged_out.LoggedOutHomepageProductsCarouselEligibilityResolver.resolveCarouselType
import com.faire.layout.homepage.logged_out.LoggedOutHomepageProductsCarouselType.GEO
import com.faire.layout.homepage.logged_out.LoggedOutHomepageProductsCarouselType.GLOBAL
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class LoggedOutHomepageProductsCarouselEligibilityResolverTest {
    @Test
    fun `returns GLOBAL for USA users`() {
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.USA))).isEqualTo(GLOBAL)
    }

    @Test
    fun `returns GLOBAL when country is null`() {
        assertThat(resolveCarouselType(UserSessionLocation(country = null))).isEqualTo(GLOBAL)
    }

    @Test
    fun `returns GLOBAL for unsupported countries`() {
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.MEX))).isEqualTo(GLOBAL)
    }

    @Test
    fun `returns GEO for European users`() {
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.GBR))).isEqualTo(GEO)
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.FRA))).isEqualTo(GEO)
    }

    @Test
    fun `returns GEO for Canada users`() {
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.CAN))).isEqualTo(GEO)
    }

    @Test
    fun `returns GEO for Australia and New Zealand users`() {
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.AUS))).isEqualTo(GEO)
        assertThat(resolveCarouselType(UserSessionLocation(country = Country.NZL))).isEqualTo(GEO)
    }
}
