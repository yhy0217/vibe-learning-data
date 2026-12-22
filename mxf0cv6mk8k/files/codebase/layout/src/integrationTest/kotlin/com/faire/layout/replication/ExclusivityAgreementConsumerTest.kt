package com.faire.layout.replication

import com.faire.address.FaireEncodedH3Index
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.ExclusivityAgreementQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.ExclusivityAgreement
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class ExclusivityAgreementConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var expectedBrandToken: Token<BRAND>
    private lateinit var expectedRetailerToken: Token<RETAILER>
    private lateinit var expectedBrandCustomerToken: Token<BRAND_CUSTOMER>

    @BeforeEach
    fun setUp() {
        expectedBrandToken = Token.generate()
        expectedRetailerToken = Token.generate()
        expectedBrandCustomerToken = Token.generate()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a renewal agreement replicates its previous agreement token`() {
        val previousAgreementToken = Token.generate<EXCLUSIVITY_AGREEMENT>()
        val agreement = testSetupHelper.createExclusivityAgreement(
            brandToken = Token.generate(),
            retailerToken = Token.generate(),
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = clock.currentDateTime(),
            endAt = clock.currentDateTime().plusYears(1),
            applicableGeoIndex = FaireEncodedH3Index("1234567890"),
            previousAgreementToken = previousAgreementToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbAgreement = ExclusivityAgreementQueries.findByToken(session, agreement.token)
            assertThat(dbAgreement.previousAgreementToken).isEqualTo(previousAgreementToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `a concluded agreement replicates its concluded date`() {
        val concludedAt = clock.currentDateTime().minusDays(3)
        val agreement = testSetupHelper.createExclusivityAgreement(
            brandToken = Token.generate(),
            retailerToken = Token.generate(),
            state = ExclusivityAgreement.State.CONCLUDED,
            startAt = clock.currentDateTime().minusYears(1),
            endAt = clock.currentDateTime().minusDays(1),
            applicableGeoIndex = FaireEncodedH3Index("1234567890"),
            concludedAt = concludedAt,
        )

        transactor.callReplicaReadOnly { session ->
            val dbAgreement = ExclusivityAgreementQueries.findByToken(session, agreement.token)
            assertThat(dbAgreement.concludedAt).isEqualTo(concludedAt)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `publish create and update events`() {
        val testGeoIndex = FaireEncodedH3Index("1234567890")
        val testStartAt = clock.currentDateTime()
        val testEndAt = clock.currentDateTime().plusYears(1)
        val newTestEndAt = clock.currentDateTime().plusYears(2)
        val exclusivityAgreement = testSetupHelper.createExclusivityAgreement(
            brandToken = expectedBrandToken,
            retailerToken = expectedRetailerToken,
            state = ExclusivityAgreement.State.ACTIVE,
            startAt = testStartAt,
            endAt = testEndAt,
            applicableGeoIndex = testGeoIndex,
        )

        transactor.callReplicaReadOnly { session ->
            val dbAgreement = ExclusivityAgreementQueries.findByToken(session, exclusivityAgreement.token)
            with(dbAgreement) {
                assertThat(brandToken).isEqualTo(expectedBrandToken)
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(state).isEqualTo(ExclusivityAgreement.State.ACTIVE)
                assertThat(startAt).isEqualTo(testStartAt)
                assertThat(endAt).isEqualTo(testEndAt)
                assertThat(applicableGeoIndex).isEqualTo(testGeoIndex.h3Index)
                assertThat(resolution).isEqualTo(10)
                assertThat(layers).isEqualTo(7)
                assertThat(minimumSpendAmountCents).isEqualTo(200_00)
                assertThat(minimumSpendCurrency).isEqualTo(CurrencyUnit.USD)
                assertThat(previousAgreementToken).isNull()
                assertThat(concludedAt).isNull()
            }
        }

        // update exclusivity agreement
        testSetupHelper.updateExclusivityAgreement(exclusivityAgreement.token) { oldAgreement ->
            oldAgreement.copy(
                state = ExclusivityAgreement.State.CONCLUDED,
                endAt = newTestEndAt,
                resolution = 10,
                layers = 6,
                brandCustomerToken = expectedBrandCustomerToken,
            )
        }
        transactor.callReplicaReadOnly { session ->
            val dbAgreement = ExclusivityAgreementQueries.findByToken(session, exclusivityAgreement.token)
            with(dbAgreement) {
                assertThat(brandToken).isEqualTo(expectedBrandToken)
                assertThat(retailerToken).isEqualTo(expectedRetailerToken)
                assertThat(brandCustomerToken).isEqualTo(expectedBrandCustomerToken)
                assertThat(state).isEqualTo(ExclusivityAgreement.State.CONCLUDED)
                assertThat(startAt).isEqualTo(testStartAt)
                assertThat(endAt).isEqualTo(newTestEndAt)
                assertThat(applicableGeoIndex).isEqualTo(testGeoIndex.h3Index)
                assertThat(resolution).isEqualTo(10)
                assertThat(layers).isEqualTo(6)
            }
        }
    }
}
