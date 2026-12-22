package com.faire.layout.actions

import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderType
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.misk.TestEndpointInvoker
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.ProductPageLayoutResponse
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageLayoutPostHttpTest {
    @MiskTestModule
    private val module = TestLayoutAppModule(testSessionDataProviderType = TestSessionDataProviderType.GLOBAL)

    @Inject private lateinit var endpointInvoker: TestEndpointInvoker
    @Inject private lateinit var sessionDataProvider: TestSessionDataProvider
    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var taskRunner: TestTaskRunner

    @AfterEach
    fun clearSession() {
        sessionDataProvider.remove()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `visitor with a logged out session can POST the legacy request to Layout`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        sessionDataProvider.setLoggedOutUser()

        val response = endpointInvoker.post<ProductPageLayoutResponse>(
            path = "/api/v3/layout/product-page",
            request = ProductPageLayoutRequest(productToken = product.token.id),
            sessionHeaderValue = null,
        )

        assertThat(response?.requestId).isNotBlank()
    }
}
