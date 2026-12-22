package com.faire.catalogs.brand.actions

import com.faire.api.isForbidden
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.CatalogEventSubscriptionTestScenario
import com.faire.catalogs.products.getBackInStockSubscribedUsersCount
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class GetBackInStockSubscribedUsersCountActionTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: CatalogEventSubscriptionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var scenario: CatalogEventSubscriptionTestScenario

    @BeforeEach
    fun setup() {
        scenario = testScenarioRunner.setup(testScenarioFactory)
    }

    @Test
    fun `throws forbidden when accessed by unauthorized brand users`() {
        val bookBrandUser = brandUserTesterFactory.signUp(scenario.bookProductData.brand)

        assertThatThrownBy {
            bookBrandUser.getBackInStockSubscribedUsersCount(
                brandToken = scenario.shirtProductData.brand.token,
            )
        }.isForbidden()
    }

    @Test
    @RunJobs
    fun `returns the back-in-stock subscribed users count through the live endpoint`() {
        val shirtBrandUser = brandUserTesterFactory.signUp(scenario.shirtProductData.brand)
        testScenarioFactory.createNEventSubscriptions(
            productOptionToken = scenario.shirtProductData.product1SmallOptionToken,
            n = 1,
        )

        val userCount = shirtBrandUser.getBackInStockSubscribedUsersCount(
            brandToken = scenario.shirtProductData.brand.token,
        )

        assertThat(userCount).isEqualTo(1)
    }
}
