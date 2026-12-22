package com.faire.carts.replication

import com.faire.carts.CartSetting.ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class CartsBrandFbfStatusListenerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    @RunJobs
    fun `brand FBF status change publishes a single sync job for the brand`() {
        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        jobPublisher.clearAllJobs()

        testSetupHelper.updateBrand(brand.token) {
            it.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED)
        }

        val publishedJobs = jobPublisher.publishedJobs<SyncBrandCartFbfBenefitsForBrandJob>()
        assertThat(publishedJobs).singleElement()
            .satisfies({ assertThat(it.brandToken).isEqualTo(brand.token) })
    }

    @Test
    @RunJobs
    fun `brand update that leaves FBF status unchanged does not publish a sync job`() {
        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        jobPublisher.clearAllJobs()

        testSetupHelper.updateBrand(brand.token) { brandEvent ->
            brandEvent.copy(isCurrentlyTopShop = true)
        }

        assertThat(jobPublisher.publishedJobs<SyncBrandCartFbfBenefitsForBrandJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `brand FBF status change does not publish job when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_BRAND_CART_FBF_STATUS_SYNC_260603, false)

        val brand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )

        jobPublisher.clearAllJobs()

        testSetupHelper.updateBrand(brand.token) {
            it.copy(fulfilledByFaireStatus = FulfilledByFaireStatusType.NOT_ENROLLED)
        }

        assertThat(jobPublisher.publishedJobs<SyncBrandCartFbfBenefitsForBrandJob>()).isEmpty()
    }
}
