package com.faire.catalogs.pricing_parity.mispricing

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.pricing_parity.mispricing.endpoint.SeedMsrpViolationsAction
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.data.product.pricing.MispricingIssue.MispricingIssueStatus
import com.faire.proto.data.product.pricing.SeedMsrpViolationsRequest
import com.faire.proto.data.product.pricing.SeedMsrpViolationsRequest.Path.BRAND_BATCH
import com.faire.proto.data.product.pricing.SeedMsrpViolationsRequest.Path.STREAM
import com.faire.proto.data.product.pricing.SeedMsrpViolationsResponse
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val MISSING_CAPABILITY_MESSAGE = "Missing capabilities: [ADMIN_EDIT_PRODUCTS]"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SeedMsrpViolationsActionTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestCatalogsAppModule)
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandWithProductFactory: BrandWithProductTestScenario.Factory

    private lateinit var scenario: BrandWithProductTestScenario
    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(brandWithProductFactory)
        admin = adminUserTesterFactory.create(capabilities = setOf(CapabilityEnum.ADMIN_EDIT_PRODUCTS))
    }

    @Test
    fun `returns not found outside staging`() {
        env.of(PRODUCTION) {
            assertThatThrownBy { admin.seedMsrpViolations(request()) }.isNotFound()
        }
    }

    @Test
    fun `seeds issues in staging2`() {
        env.of(STAGING2) {
            assertThat(admin.seedMsrpViolations(request()).createdCount).isEqualTo(1)
        }
    }

    @Test
    fun `rejects a request without a brand token or path`() {
        env.of(STAGING2) {
            assertThatThrownBy { admin.seedMsrpViolations(request().copy(brandToken = null)) }.isBadRequest()
            assertThatThrownBy { admin.seedMsrpViolations(request().copy(path = null)) }.isBadRequest()
        }
    }

    @Test
    fun `rejects a seed status that is not a creation status`() {
        env.of(STAGING2) {
            assertThatThrownBy {
                admin.seedMsrpViolations(request().copy(seedStatus = MispricingIssueStatus.REJECTED))
            }.isBadRequest()
        }
    }

    @Test
    fun `rejects more egregious issues than the count`() {
        env.of(STAGING2) {
            assertThatThrownBy {
                admin.seedMsrpViolations(request().copy(count = 1, egregiousCount = 2))
            }.isBadRequest()
        }
    }

    @Test
    fun `rejects openCycle on the stream path`() {
        env.of(STAGING2) {
            assertThatThrownBy { admin.seedMsrpViolations(request().copy(openCycle = true)) }.isBadRequest()
        }
    }

    @Test
    fun `a default brand batch seed opens no cycle`() {
        env.of(STAGING2) {
            val response = admin.seedMsrpViolations(request().copy(path = BRAND_BATCH))

            assertThat(response.createdCount).isEqualTo(1)
            assertThat(response.cycleToken).isNull()
        }
    }

    @Test
    fun `rejects a deadline offset without openCycle`() {
        env.of(STAGING2) {
            assertThatThrownBy {
                admin.seedMsrpViolations(request().copy(path = BRAND_BATCH, actionDeadlineOffsetMinutes = 60))
            }.isBadRequest()
        }
    }

    @ParameterizedTest
    @ValueSource(longs = [5_256_001L, -5_256_001L, 4_294_967_356L])
    fun `rejects a deadline offset outside the supported range`(offset: Long) {
        env.of(STAGING2) {
            assertThatThrownBy {
                admin.seedMsrpViolations(
                    request().copy(path = BRAND_BATCH, openCycle = true, actionDeadlineOffsetMinutes = offset),
                )
            }.isBadRequest()
        }
    }

    @Test
    fun `is forbidden without the admin edit products capability`() {
        admin.withCapabilityRemoved(CapabilityEnum.ADMIN_EDIT_PRODUCTS) {
            env.of(STAGING2) {
                assertThatThrownBy { admin.seedMsrpViolations(request()) }.isForbidden(MISSING_CAPABILITY_MESSAGE)
            }
        }
    }

    @Test
    fun `is forbidden for a brand user session`() {
        admin.impersonate(scenario.brand)

        env.of(STAGING2) {
            assertThatThrownBy { admin.seedMsrpViolations(request()) }.isForbidden(MISSING_CAPABILITY_MESSAGE)
        }
    }

    private fun request(): SeedMsrpViolationsRequest = SeedMsrpViolationsRequest(
        brandToken = scenario.brandToken.id,
        path = STREAM,
    )
}

private fun AdminUserTester.seedMsrpViolations(request: SeedMsrpViolationsRequest): SeedMsrpViolationsResponse =
    action<SeedMsrpViolationsAction>().seedMsrpViolations(request)
