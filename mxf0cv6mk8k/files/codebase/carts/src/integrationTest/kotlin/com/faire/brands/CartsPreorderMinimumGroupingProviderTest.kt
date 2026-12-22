package com.faire.brands

import com.faire.brand.minimums.BrandMinimumPreferencesEvent
import com.faire.brand.minimums.PreorderMinimumGroupingProvider
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CrdbConstants
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsPreorderMinimumGroupingProviderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject private lateinit var provider: PreorderMinimumGroupingProvider
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var eventBus: TestEventBus

    @Test
    fun `empty input returns an empty map`() {
        assertThat(provider.getPreorderMinimumGroupings(setOf())).isEmpty()
    }

    @Test
    fun `every requested brand resolves to its replicated grouping or the combined default`() {
        val tokensByGrouping = PreorderMinimumGrouping.entries
            .filter { it != PreorderMinimumGrouping.PREORDER_MINIMUM_GROUPING_UNKNOWN }
            .associateWith { Token.generate<BRAND>() }
        for ((grouping, brandToken) in tokensByGrouping) {
            testSetupHelper.updateBrandMinimumPreferences(brandToken, grouping)
        }
        val missingBrand = Token.generate<BRAND>()

        val groupings = provider.getPreorderMinimumGroupings(tokensByGrouping.values.toSet() + missingBrand)

        assertThat(groupings).isEqualTo(
            tokensByGrouping.entries.associate { (grouping, brandToken) -> brandToken to grouping } +
                (missingBrand to WITH_ATS_ORDERS),
        )
    }

    @Test
    fun `inputs spanning more than one chunk resolve every brand`() {
        val perShipDateBrands = List(CrdbConstants.IN_CLAUSE_CHUNK_SIZE + 1) { Token.generate<BRAND>() }
        eventBus.simulatePublishBatch(
            perShipDateBrands.map {
                BrandMinimumPreferencesEvent(brandToken = it, version = 1L, preorderMinimumGrouping = PER_SHIP_DATE)
            },
        )
        val combinedBrand = Token.generate<BRAND>()
        testSetupHelper.updateBrandMinimumPreferences(combinedBrand, WITH_ATS_ORDERS)
        val missingBrand = Token.generate<BRAND>()

        val groupings = provider.getPreorderMinimumGroupings(perShipDateBrands.toSet() + combinedBrand + missingBrand)

        assertThat(groupings).hasSize(perShipDateBrands.size + 2)
        assertThat(perShipDateBrands.map { groupings.getValue(it) }).containsOnly(PER_SHIP_DATE)
        assertThat(groupings[combinedBrand]).isEqualTo(WITH_ATS_ORDERS)
        assertThat(groupings[missingBrand]).isEqualTo(WITH_ATS_ORDERS)
    }
}
