package com.faire.brands

import com.faire.brand.InsiderExclusiveBrandFetcher
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.toJodaDuration
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsInsiderExclusiveBrandFetcherDataLoaderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var insiderExclusiveBrandFetcherDataLoader: InsiderExclusiveBrandFetcher.DataLoader

    @Test
    fun `loadInsiderExclusiveBrands fetches the correct brands for the window`() {
        val window = InsiderExclusiveBrandFetcher.DataLoader.InsiderWindow(duration = Duration.ofDays(2).toJodaDuration())

        val insiderExclusiveBrand = testSetupHelper.createBrand(firstActiveAt = clock.currentDateTime().minusDays(1))
        testSetupHelper.createBrand(firstActiveAt = clock.currentDateTime().minusDays(10))
        testSetupHelper.createBrand(
            active = false,
            firstActiveAt = clock.currentDateTime().minusDays(1),
        )
        testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime().minusDays(1),
            vacationStartAt = clock.currentDateTime().minusDays(2),
            vacationEndAt = clock.currentDateTime().plusDays(10),
        )
        val backToWork = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime().minusDays(1),
            vacationStartAt = clock.currentDateTime().minusDays(2),
            vacationEndAt = clock.currentDateTime(),
        )

        val result = insiderExclusiveBrandFetcherDataLoader.loadInsiderExclusiveBrands(setOf(window))
        with(result) {
            assertThat(keys).containsExactly(window)
            assertThat(values.single()).containsExactlyInAnyOrder(insiderExclusiveBrand.token, backToWork.token)
        }
    }

    @Test
    fun `loadInsiderExclusiveBrands excludes brands with future firstActiveAt`() {
        val window = InsiderExclusiveBrandFetcher.DataLoader.InsiderWindow(duration = Duration.ofDays(2).toJodaDuration())

        testSetupHelper.createBrand(firstActiveAt = clock.currentDateTime().plusDays(3))

        val result = insiderExclusiveBrandFetcherDataLoader.loadInsiderExclusiveBrands(setOf(window))
        with(result) {
            assertThat(keys).containsExactly(window)
            assertThat(values.single()).isEmpty()
        }
    }
}
