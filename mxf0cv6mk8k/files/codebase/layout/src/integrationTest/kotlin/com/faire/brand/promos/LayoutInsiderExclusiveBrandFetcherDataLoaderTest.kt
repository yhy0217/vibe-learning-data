package com.faire.brand.promos

import com.faire.brand.InsiderExclusiveBrandFetcher
import com.faire.common.toJodaDuration
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class LayoutInsiderExclusiveBrandFetcherDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var insiderExclusiveBrandFetcherDataLoader: InsiderExclusiveBrandFetcher.DataLoader

    @Test
    fun `loadInsiderExclusiveBrands fetches the correct brands for the window `() {
        val window = InsiderExclusiveBrandFetcher.DataLoader.InsiderWindow(duration = Duration.ofDays(2).toJodaDuration())

        val insiderExclusiveBrand = testSetupHelper.createBrand(firstActiveAt = clock.currentDateTime().plusDays(3))
        // nonInsiderExclusiveBrand, firstActiveAt is outside the window
        testSetupHelper.createBrand(firstActiveAt = clock.currentDateTime().minusDays(10))
        // inactive brand
        testSetupHelper.createBrand(active = false, firstActiveAt = clock.currentDateTime().plusDays(3))
        // vacationing brand
        testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime().plusDays(3),
            vacationStartAt = clock.currentDateTime().minusDays(2),
            vacationEndAt = clock.currentDateTime().plusDays(10),
        )
        // back from vacation brand
        val backToWork = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime().plusDays(3),
            vacationStartAt = clock.currentDateTime().minusDays(2),
            vacationEndAt = clock.currentDateTime(),
        )

        val result = insiderExclusiveBrandFetcherDataLoader.loadInsiderExclusiveBrands(setOf(window))
        with(result) {
            assertThat(keys).containsExactly(window)
            assertThat(values).containsExactlyInAnyOrder(listOf(insiderExclusiveBrand.token, backToWork.token))
        }
    }
}
