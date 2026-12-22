package com.faire.pdp.margin_flag

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GoodMarginFlagMarketResolverTest {
    @Test
    fun `maps single-country price regions to their own market`() {
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.USA)).isEqualTo(GoodMarginFlagMarket.USA)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.CAN)).isEqualTo(GoodMarginFlagMarket.CAN)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.MEX)).isEqualTo(GoodMarginFlagMarket.MEX)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.GBR)).isEqualTo(GoodMarginFlagMarket.GBR)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.AUS)).isEqualTo(GoodMarginFlagMarket.AUS)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.NZL)).isEqualTo(GoodMarginFlagMarket.NZL)
    }

    @Test
    fun `maps EU countries to the European Union market`() {
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.FRA)).isEqualTo(GoodMarginFlagMarket.EUROPEAN_UNION)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.SWE)).isEqualTo(GoodMarginFlagMarket.EUROPEAN_UNION)
    }

    @Test
    fun `maps Norway and Switzerland to the NOR_CHE market`() {
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.NOR)).isEqualTo(GoodMarginFlagMarket.NOR_CHE)
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.CHE)).isEqualTo(GoodMarginFlagMarket.NOR_CHE)
    }

    @Test
    fun `has no market for countries outside the eight markets`() {
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.JPN)).isNull()
        assertThat(GoodMarginFlagMarketResolver.resolve(Country.ISL)).isNull()
    }
}
