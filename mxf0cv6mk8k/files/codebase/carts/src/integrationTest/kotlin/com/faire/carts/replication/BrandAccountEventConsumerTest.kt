package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.BrandAccountQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.ELIGIBLE_FOR_INCENTIVE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class BrandAccountEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `upserting brand account creates and updates the entity`() {
        val brandAccount = testSetupHelper.createBrandAccount()
        val createdAt = clock.currentDateTime()

        // advance time to assert entity creation time
        clock.advance(3, TimeUnit.HOURS)

        transactor.callReplicaReadOnly { session ->
            val dbBrandAccount = BrandAccountQueries.findByToken(session, brandAccount.token)
            with(dbBrandAccount) {
                assertThat(token).isEqualTo(brandAccount.token)
                assertThat(brandToken).isNull()
                assertThat(this.createdAt).isEqualTo(createdAt)
                assertThat(updatedAt).isEqualTo(createdAt)
                assertThat(featuredNewArrivalsStartAt).isNull()
                assertThat(fdAdoptionExperience).isNull()
                assertThat(fdAdoptionIncentiveCompletedAt).isNull()
            }
        }

        val brandToken = Token.generate<BRAND>()
        val updatedAt = clock.currentDateTime()
        val featuredAt = clock.currentDateTime().minusSeconds(10)
        val incentiveAt = clock.currentDateTime().minusSeconds(5)
        testSetupHelper.updateBrandAccount(token = brandAccount.token) { brandAccountEvent ->
            brandAccountEvent.copy(
                updatedAt = updatedAt,
                brandToken = brandToken,
                featuredNewArrivalsStartAt = featuredAt,
                fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
                fdAdoptionIncentiveCompletedAt = incentiveAt,
            )
        }

        // advance time to assert entity update time
        clock.advance(3, TimeUnit.HOURS)

        transactor.callReplicaReadOnly { session ->
            val dbBrandAccount = BrandAccountQueries.findByToken(session, brandAccount.token)
            with(dbBrandAccount) {
                assertThat(token).isEqualTo(brandAccount.token)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.createdAt).isEqualTo(createdAt)
                assertThat(this.updatedAt).isEqualTo(updatedAt)
                assertThat(featuredNewArrivalsStartAt).isEqualTo(featuredAt)
                assertThat(fdAdoptionExperience).isEqualTo(ELIGIBLE_FOR_INCENTIVE)
                assertThat(fdAdoptionIncentiveCompletedAt).isEqualTo(incentiveAt)
            }
        }
    }
}
