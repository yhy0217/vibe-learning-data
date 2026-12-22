package com.faire.catalogs.products.admin

import com.faire.api.isNotFound
import com.faire.brands.BrandEvent
import com.faire.capabilities.FakeCapabilitiesClient
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.endpoint.AdminRecomputeBrandInventorySignalsAction
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.admin.RecomputeBrandInventorySignalsResponse
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class AdminRecomputeBrandInventorySignalsApiTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var capabilitiesClient: FakeCapabilitiesClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var admin: AdminUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        capabilitiesClient.reset()
        brand = brandBuilderProvider.get().build()
        admin = adminUserTesterFactory.create()
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `admin with ADMIN_EDIT_PRODUCTS returns 200 and enqueues job`() {
        capabilitiesClient.addUserCapability(
            admin.basicUser.token!!.toToken<USER>(),
            CapabilityEnum.ADMIN_EDIT_PRODUCTS,
        )

        admin.recomputeBrandInventorySignals(brand.token.id)

        assertThat(jobPublisher.publishedJobs<RecomputeBrandInventorySignalsJob>()).hasSize(1)
        val job = jobPublisher.publishedJobs<RecomputeBrandInventorySignalsJob>().single()
        assertThat(job.brandToken).isEqualTo(brand.token)
    }

    @Test
    fun `admin gets 404 for non-existent brand`() {
        capabilitiesClient.addUserCapability(
            admin.basicUser.token!!.toToken<USER>(),
            CapabilityEnum.ADMIN_EDIT_PRODUCTS,
        )
        val unknownBrandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            admin.recomputeBrandInventorySignals(unknownBrandToken.id)
        }.isNotFound()
    }
}

private fun AdminUserTester.recomputeBrandInventorySignals(
    brandToken: String,
): RecomputeBrandInventorySignalsResponse {
    return action<AdminRecomputeBrandInventorySignalsAction>().recomputeBrandInventorySignals(
        brandToken = brandToken,
    )
}
