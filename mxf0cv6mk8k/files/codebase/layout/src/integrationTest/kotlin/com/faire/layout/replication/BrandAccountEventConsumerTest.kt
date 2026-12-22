package com.faire.layout.replication
import com.faire.brand.createBrandAccount
import com.faire.brand.updateBrandAccount
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbBrandAccountTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.ELIGIBLE_FOR_INCENTIVE
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience.Experience.NOT_ELIGIBLE_FOR_INCENTIVE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class BrandAccountEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `syncing brand account works correctly`() {
        val brandToken = Token.generate<BRAND>()
        val token = serviceEventFixture.createBrandAccount(
            brandAccountToken = Token.generate(),
            brandToken = brandToken,
            estimatedSkuCount = 10L,
            featuredNewArrivalsStartAt = DateTime(2020, 1, 1, 0, 0),
            fdAdoptionExperience = ELIGIBLE_FOR_INCENTIVE,
            fdAdoptionIncentiveCompletedAt = DateTime(2020, 2, 1, 0, 0),
        ).token

        transactor.callPrimaryReadOnly { session ->
            val dbBrandAccount = session.createYawnCriteria(DbBrandAccountTable) { row ->
                addEq(row.token, token)
            }.uniqueResult()!!

            with(dbBrandAccount) {
                assertThat(this.token).isEqualTo(token)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(estimatedSkuCount).isEqualTo(10L)
                assertThat(version).isEqualTo(0L)
                assertThat(featuredNewArrivalsStartAt).isEqualTo(DateTime(2020, 1, 1, 0, 0))
                assertThat(fdAdoptionExperience).isEqualTo(ELIGIBLE_FOR_INCENTIVE)
                assertThat(fdAdoptionIncentiveCompletedAt).isEqualTo(DateTime(2020, 2, 1, 0, 0))
            }
        }

        val brandToken2 = Token.generate<BRAND>()
        serviceEventFixture.updateBrandAccount(brandAccountToken = token) { brandAccountEvent ->
            brandAccountEvent.copy(
                brandToken = brandToken2,
                estimatedSkuCount = 11L,
                featuredNewArrivalsStartAt = DateTime(2020, 1, 3, 0, 0),
                fdAdoptionExperience = NOT_ELIGIBLE_FOR_INCENTIVE,
                fdAdoptionIncentiveCompletedAt = DateTime(2020, 2, 3, 0, 0),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandAccount = session.createYawnCriteria(DbBrandAccountTable) { row ->
                addEq(row.token, token)
            }.uniqueResult()!!

            with(dbBrandAccount) {
                assertThat(this.token).isEqualTo(token)
                assertThat(this.brandToken).isEqualTo(brandToken2)
                assertThat(estimatedSkuCount).isEqualTo(11L)
                assertThat(version).isEqualTo(1)
                assertThat(featuredNewArrivalsStartAt).isEqualTo(DateTime(2020, 1, 3, 0, 0))
                assertThat(fdAdoptionExperience).isEqualTo(NOT_ELIGIBLE_FOR_INCENTIVE)
                assertThat(fdAdoptionIncentiveCompletedAt).isEqualTo(DateTime(2020, 2, 3, 0, 0))
            }
        }

        serviceEventFixture.updateBrandAccount(brandAccountToken = token) { brandAccountEvent ->
            brandAccountEvent.copy(
                brandToken = brandToken2,
                estimatedSkuCount = null,
                featuredNewArrivalsStartAt = null,
                fdAdoptionExperience = null,
                fdAdoptionIncentiveCompletedAt = null,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbBrandAccount = session.createYawnCriteria(DbBrandAccountTable) { row ->
                addEq(row.token, token)
            }.uniqueResult()!!

            with(dbBrandAccount) {
                assertThat(this.token).isEqualTo(token)
                assertThat(this.brandToken).isEqualTo(brandToken2)
                assertThat(estimatedSkuCount).isNull()
                assertThat(version).isEqualTo(2)
                assertThat(featuredNewArrivalsStartAt).isNull()
                assertThat(fdAdoptionExperience).isNull()
                assertThat(fdAdoptionIncentiveCompletedAt).isNull()
            }
        }
    }
}
