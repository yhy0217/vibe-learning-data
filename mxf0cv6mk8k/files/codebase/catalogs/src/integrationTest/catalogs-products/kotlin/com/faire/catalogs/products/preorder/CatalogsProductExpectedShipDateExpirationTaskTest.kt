package com.faire.catalogs.products.preorder

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.TestImmediatelyConsistentFollowerReadModule
import com.faire.catalogs.products.preorder.jobs.DeactivateExpiredPreorderProductsByBrandJob
import com.faire.catalogs.products.preorder.jobs.ExpiredProductPreorderDateJob
import com.faire.catalogs.products.preorder.service.CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader
import com.faire.catalogs.products.preorder.task.ProductExpectedShipDateExpirationTask
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * Verifies the real end-to-end wiring of [ProductExpectedShipDateExpirationTask]: the task's registration, the
 * [BatchExpiredProductPreorderDateJob] -> [DeactivateExpiredPreorderProductsByBrandJob] -> [ExpiredProductPreorderDateJob]
 * job-handler dispatch, and that brands are processed independently. This dispatch wiring is runtime-configured
 * (job handlers are resolved by queue name), so a component test that calls a handler directly would pass even if the
 * real registration were broken; this is kept as an integration test for that reason. The selection logic (which
 * products qualify for deactivation/conversion) and the per-handler processing logic are covered by component tests
 * on [CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader] and [ExpiredProductPreorderDateJobHandler].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class CatalogsProductExpectedShipDateExpirationTaskTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(TestImmediatelyConsistentFollowerReadModule)

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @BeforeEach
    fun setup() {
        clock.setNow(DateTime(2020, 1, 1, 12, 0, DateTimeZone.UTC))
    }

    @Test
    @RunJobs
    fun `deactivates products across multiple brands`() {
        val brand1 = brandBuilderProvider.get().build()
        val brand2 = brandBuilderProvider.get().build()
        val product1Token = productBuilderProvider.get()
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(5))
            .build(brand1)
            .token!!.toToken<PRODUCT>()
        val product2Token = productBuilderProvider.get()
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(5))
            .build(brand2)
            .token!!.toToken<PRODUCT>()

        clock.advance(Duration.ofDays(6))
        taskRunner.runTask<ProductExpectedShipDateExpirationTask>()

        assertThat(jobPublisher.takePublishedJobs<ExpiredProductPreorderDateJob>().map { it.productTokens })
            .containsExactlyInAnyOrder(listOf(product1Token), listOf(product2Token))
    }
}
