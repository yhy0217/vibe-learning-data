package com.faire.layout.stores_like_yours

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursLocationKeyBuilderTest {
    @Test
    fun `lists city, state and country keys most specific first`() {
        val keys = StoresLikeYoursLocationKeyBuilder.build("San Francisco", "CA", Country.USA)

        assertThat(keys).containsExactly("san_francisco/ca/usa", "ca/usa", "usa")
    }

    @Test
    fun `keys a known state by its abbreviation whether given long or short`() {
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Austin", "Texas", Country.USA))
            .containsExactly("austin/tx/usa", "tx/usa", "usa")
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Austin", "tx", Country.USA))
            .containsExactly("austin/tx/usa", "tx/usa", "usa")
    }

    @Test
    fun `normalizes casing, accents and whitespace`() {
        val keys = StoresLikeYoursLocationKeyBuilder.build("  Montréal ", "Québec", Country.CAN)

        assertThat(keys).containsExactly("montreal/qc/can", "qc/can", "can")
    }

    @Test
    fun `snake_cases multi-word cities and states`() {
        assertThat(StoresLikeYoursLocationKeyBuilder.build("  Salt   Lake City ", "Utah", Country.USA))
            .containsExactly("salt_lake_city/ut/usa", "ut/usa", "usa")
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Ho Chi Minh City", "Southern Vietnam", Country.VNM))
            .containsExactly("ho_chi_minh_city/southern_vietnam/vnm", "southern_vietnam/vnm", "vnm")
    }

    @Test
    fun `never lets a part add a key level or hold a non-breaking space`() {
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Dubai / Sharjah", "Dubai", Country.ARE))
            .containsExactly("dubai_sharjah/dubai/are", "dubai/are", "are")
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Las\u00A0Vegas", "NV", Country.USA))
            .containsExactly("las_vegas/nv/usa", "nv/usa", "usa")
    }

    @Test
    fun `keeps the normalized state when the country has no state data`() {
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Aarhus", " Midtjylland ", Country.DNK))
            .containsExactly("aarhus/midtjylland/dnk", "midtjylland/dnk", "dnk")
    }

    @Test
    fun `leaves out the levels that lack a part`() {
        assertThat(StoresLikeYoursLocationKeyBuilder.build(null, "CA", Country.USA))
            .containsExactly("ca/usa", "usa")
        assertThat(StoresLikeYoursLocationKeyBuilder.build("Paris", " ", Country.FRA))
            .containsExactly("fra")
        assertThat(StoresLikeYoursLocationKeyBuilder.build(null, null, Country.FRA))
            .containsExactly("fra")
    }
}
