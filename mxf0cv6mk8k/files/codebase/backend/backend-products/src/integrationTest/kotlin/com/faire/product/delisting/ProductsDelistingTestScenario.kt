package com.faire.product.delisting

import com.faire.category.CategoryTestUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ReportingPartyTestUtils
import com.faire.proto.product_delisting.ReportingParty
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.BrandBuilder
import com.faire.users.AdminUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class ProductsDelistingTestScenario(
    val brandUserTester: BrandUserTester,
    val retailerUserTester: RetailerUserTester,
    val adminUserTester: AdminUserTester,
    val anonymousUserTester: AnonymousUserTester,
    val reportingParties: List<ReportingParty>,
) : TestScenario {

    @Singleton
    class Factory @Inject internal constructor(
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val anonymousUserTesterFactory: AnonymousUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val categoryTestUtils: CategoryTestUtils,
        private val reportingPartyTestUtils: ReportingPartyTestUtils,
    ) : TestScenarioFactory<ProductsDelistingTestScenario>() {
        override fun create(): ProductsDelistingTestScenario {
            categoryTestUtils.createCategoriesForTest()

            val reportingParties = reportingPartyTestUtils.createReportingParties()

            val brand = brandBuilderProvider.get().build()

            return ProductsDelistingTestScenario(
                brandUserTester = brandUserTesterFactory.signUp(brand.token!!),
                retailerUserTester = retailerUserTesterFactory.signUp(),
                adminUserTester = adminUserTesterFactory.create(),
                anonymousUserTester = anonymousUserTesterFactory.create(),
                reportingParties = reportingParties,
            )
        }
    }
}
