package com.faire.product.delisting

import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.brand.getBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.exclusivity_agreement.BackendExclusivityAgreementModule
import com.faire.pdp.BackendProductPageModule
import com.faire.product.ProductBuilder
import com.faire.product.delistProduct
import com.faire.product.getDelistedProducts
import com.faire.product.getPaginatedDelistedProducts
import com.faire.product.getProduct
import com.faire.product.getReportingParties
import com.faire.product.getRetailerPdpResponseByToken
import com.faire.product.relistProduct
import com.faire.proto.data.Product
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import com.faire.proto.product_delisting.AdminGetDelistedProductsRequest
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_delisting.DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.proto.product_delisting.DelistedProduct.Reason.TRADEMARK_INFRINGEMENT
import com.faire.proto.product_delisting.FetchDelistedProductsRequest
import com.faire.proto.product_delisting.ReportingParty
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.users.AdminUserTester
import com.faire.users.AnonymousUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.faire.users.impersonate
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit.MINUTES

@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class ProductsDelistingIntegrationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .extraModules(BackendProductDelistingModule)
        .addOverrideModules(
            BackendExclusivityAgreementModule,
            BackendProductPageModule,
        )
        .withMySql() // Keep MySQL: H2 compatibility issue
        .build()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: ProductsDelistingTestScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>
    private lateinit var productGenerator: Iterator<Product>
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var adminUserTester: AdminUserTester
    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var existingReportingParty: ReportingParty

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUserTester = testScenario.brandUserTester
        retailerUserTester = testScenario.retailerUserTester
        adminUserTester = testScenario.adminUserTester
        anonymousUserTester = testScenario.anonymousUserTester
        brandToken = brandUserTester.getBrandToken()
        productGenerator = iterator {
            val brand = brandUserTester.getBrand()
            while (true) {
                yield(productBuilderProvider.get().setTaxonomyType("Coffee Beans").build(brand))
            }
        }
        existingReportingParty = testScenario.reportingParties.first()
    }

    @Test
    fun `deprecated endpoint to fetch delisted products can still be called by the clients`() {
        val delistedProducts = productGenerator.asSequence().take(8).toList().reversed()
        delistProducts(delistedProducts)

        val delistedProductsResponse = brandUserTester.getDelistedProducts()
        assertThat(delistedProductsResponse.delistedProductsWithReason.map { it.product!!.token })
            .containsExactlyInAnyOrderElementsOf(delistedProducts.map { it.token })
    }

    @Test
    fun `can get delisted products by brand token with null paginationData`() {
        val delistedProducts = productGenerator.asSequence().take(5).toList().reversed()
        delistProducts(delistedProducts)

        val delistedProductsResponse = brandUserTester.getPaginatedDelistedProducts(
            request = FetchDelistedProductsRequest(paginationData = null),
        )
        assertThat(delistedProductsResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            delistedProducts[0].token,
            delistedProducts[1].token,
            delistedProducts[2].token,
            delistedProducts[3].token,
            delistedProducts[4].token,
        )
    }

    @Test
    fun `can get delisted products by brand token`() {
        val delistedProducts = productGenerator.asSequence().take(6).toList().reversed()
        delistProducts(delistedProducts)

        // Page One
        val delistedProductsResponsePageOne = brandUserTester.getPaginatedDelistedProducts(
            request = FetchDelistedProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
            ),
        )
        assertThat(delistedProductsResponsePageOne.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            delistedProducts[0].token,
            delistedProducts[1].token,
            delistedProducts[2].token,
        )
        with(delistedProductsResponsePageOne.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(3)
            assertThat(pageCount).isEqualTo(2)
            assertThat(totalResults).isEqualTo(6)
        }

        // Page Two
        val delistedProductsResponsePageTwo = brandUserTester.getPaginatedDelistedProducts(
            request = FetchDelistedProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 2, pageSize = 3),
            ),
        )
        assertThat(delistedProductsResponsePageTwo.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            delistedProducts[3].token,
            delistedProducts[4].token,
            delistedProducts[5].token,
        )
        with(delistedProductsResponsePageTwo.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2)
            assertThat(pageSize).isEqualTo(3)
            assertThat(pageCount).isEqualTo(2)
            assertThat(totalResults).isEqualTo(6)
        }

        // Page Three
        val delistedProductsResponsePageThree = brandUserTester.getPaginatedDelistedProducts(
            request = FetchDelistedProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 3, pageSize = 3),
            ),
        )
        assertThat(delistedProductsResponsePageThree.delistedProductsWithReason).isEmpty()

        with(delistedProductsResponsePageThree.paginationData!!) {
            assertThat(pageNumber).isEqualTo(3)
            assertThat(pageSize).isEqualTo(3)
            assertThat(pageCount).isEqualTo(2)
            assertThat(totalResults).isEqualTo(6)
        }
    }

    @Test
    fun `impersonating admins can get delisted products by brand token`() {
        val delistedProducts = productGenerator.asSequence().take(6).toList().reversed()
        delistProducts(delistedProducts)

        val impersonatedBrandUserTester = adminUserTester.impersonate(brandUserTester)

        // Page One
        val delistedProductsResponsePageOne = impersonatedBrandUserTester.getPaginatedDelistedProducts(
            request = FetchDelistedProductsRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 3),
            ),
        )
        assertThat(delistedProductsResponsePageOne.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            delistedProducts[0].token,
            delistedProducts[1].token,
            delistedProducts[2].token,
        )
        with(delistedProductsResponsePageOne.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(3)
            assertThat(pageCount).isEqualTo(2)
            assertThat(totalResults).isEqualTo(6)
        }
    }

    @Test
    fun `error is thrown when a brand or retailer fetches a delisted product by token`() {
        val product = productGenerator.next()
        assertEveryoneCanFetchProductByToken(product.token!!)

        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Delisted",
        )
        assertOnlyAdminCanFetchProductByToken(product.token!!)
    }

    @Test
    fun `delisted product is returned after relisting`() {
        val product = productGenerator.next()
        assertEveryoneCanFetchProductByToken(product.token!!)

        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Delisted",
        )
        assertOnlyAdminCanFetchProductByToken(product.token!!)

        adminUserTester.relistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            comment = "Delisted",
        )
        assertEveryoneCanFetchProductByToken(product.token!!)
    }

    @Test
    fun `delisted product is not found after delisting, relisting, and delisting again`() {
        val product = productGenerator.next()
        assertEveryoneCanFetchProductByToken(product.token!!)

        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Delisted",
        )
        assertOnlyAdminCanFetchProductByToken(product.token!!)

        adminUserTester.relistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            comment = "Delisted",
        )
        assertEveryoneCanFetchProductByToken(product.token!!)

        // advance the time to bypass the unique index on the productId and delistedAt
        clock.advance(10, MINUTES)
        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Delisted",
        )
        assertOnlyAdminCanFetchProductByToken(product.token!!)
    }

    @Test
    fun `delisted product is not viewable for logged out users`() {
        val product = productGenerator.next()

        // Verify anonymous user can access product before delisting
        assertThat(anonymousUserTester.getRetailerPdpResponseByToken(product.token!!).product).isNotNull()

        // Delist the product
        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Delisted",
        )

        // Verify anonymous user gets 404 after delisting
        assertThatThrownBy {
            anonymousUserTester.getRetailerPdpResponseByToken(product.token!!)
        }.isNotFound()

        // Verify admin can still access it
        assertThat(adminUserTester.getRetailerPdpResponseByToken(product.token!!).product).isNotNull()
    }

    @Test
    fun `admin can filter delisted products by query`() {
        val product1 = productBuilderProvider.get().setName("Special Coffee Beans").build(brandUserTester.getBrand())
        val product2 = productBuilderProvider.get().setName("Regular Tea Leaves").build(brandUserTester.getBrand())
        val product3 = productBuilderProvider.get().setName("Coffee Grinder Special").build(brandUserTester.getBrand())

        delistProducts(listOf(product1, product2, product3))

        val coffeeResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            query = "Coffee",
        )
        assertThat(coffeeResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactlyInAnyOrder(
            product1.token,
            product3.token,
        )

        val specialResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            query = "Special",
        )
        assertThat(specialResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactlyInAnyOrder(
            product1.token,
            product3.token,
        )

        val tokenResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            query = product2.token,
        )
        assertThat(tokenResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            product2.token,
        )
    }

    @Test
    fun `admin can filter delisted products by reason`() {
        val product1 = productGenerator.next()
        val product2 = productGenerator.next()
        val product3 = productGenerator.next()

        delistProducts(listOf(product1, product2), MISPRICED_RESOLD_PRODUCT)
        delistProducts(listOf(product3), COPYRIGHT_INFRINGEMENT, existingReportingParty)

        val mispricedResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            reasonFilter = MISPRICED_RESOLD_PRODUCT,
        )
        assertThat(mispricedResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactlyInAnyOrder(
            product1.token,
            product2.token,
        )

        val copyrightResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            reasonFilter = COPYRIGHT_INFRINGEMENT,
        )
        assertThat(copyrightResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            product3.token,
        )
    }

    @Test
    fun `admin can sort delisted products`() {
        val product1 = productBuilderProvider.get().setName("Apple Product").build(brandUserTester.getBrand())
        val product2 = productBuilderProvider.get().setName("Zebra Product").build(brandUserTester.getBrand())
        val product3 = productBuilderProvider.get().setName("Beta Product").build(brandUserTester.getBrand())

        delistProductsWithDelay(listOf(product1, product2, product3))

        val nameAscResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            sortBy = AdminGetDelistedProductsRequest.SortBy.NAME,
            sortOrder = SortOrder.ASC,
        )
        assertThat(nameAscResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            product1.token,
            product3.token,
            product2.token,
        )

        val nameDescResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            sortBy = AdminGetDelistedProductsRequest.SortBy.NAME,
            sortOrder = SortOrder.DESC,
        )
        assertThat(nameDescResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            product2.token,
            product3.token,
            product1.token,
        )

        val delistedAtDescResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            sortBy = AdminGetDelistedProductsRequest.SortBy.DELISTED_AT,
            sortOrder = SortOrder.DESC,
        )
        assertThat(delistedAtDescResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactly(
            product3.token,
            product2.token,
            product1.token,
        )
    }

    @Test
    fun `admin can paginate delisted products`() {
        val delistedProducts = productGenerator.asSequence().take(8).toList()
        delistProductsWithDelay(delistedProducts.reversed())

        val pageOneResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            pageNumber = 1,
            pageSize = 3,
        )
        assertThat(pageOneResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactlyInAnyOrder(
            delistedProducts[0].token,
            delistedProducts[1].token,
            delistedProducts[2].token,
        )
        with(pageOneResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(3)
            assertThat(pageCount).isEqualTo(3)
            assertThat(totalResults).isEqualTo(8)
        }

        val pageTwoResponse = adminUserTester.getDelistedProducts(
            brandToken = brandToken,
            pageNumber = 2,
            pageSize = 3,
        )
        assertThat(pageTwoResponse.delistedProductsWithReason.map { it.product!!.token }).containsExactlyInAnyOrder(
            delistedProducts[3].token,
            delistedProducts[4].token,
            delistedProducts[5].token,
        )
        with(pageTwoResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2)
            assertThat(pageSize).isEqualTo(3)
            assertThat(pageCount).isEqualTo(3)
            assertThat(totalResults).isEqualTo(8)
        }
    }

    @Test
    fun `only admins can access admin delisted products endpoint`() {
        val product = productGenerator.next()
        delistProducts(listOf(product))

        adminUserTester.getDelistedProducts(brandToken)

        assertThatThrownBy {
            brandUserTester.api<AdminProductsDelistingApi>().getDelistedProducts(
                brandToken = brandToken,
                pageNumber = null,
                pageSize = null,
                query = null,
                reasonFilter = null,
                sortBy = null,
                sortOrder = null,
            )
        }.isForbidden()

        assertThatThrownBy {
            retailerUserTester.api<AdminProductsDelistingApi>().getDelistedProducts(
                brandToken = brandToken,
                pageNumber = null,
                pageSize = null,
                query = null,
                reasonFilter = null,
                sortBy = null,
                sortOrder = null,
            )
        }.isForbidden()
    }

    @Test
    fun `query reporting party created from product delisting`() {
        val product = productGenerator.next()
        assertEveryoneCanFetchProductByToken(product.token!!)

        val newReportingPartyName = "The LEGO Group"
        val reportingParty = ReportingParty(
            name = newReportingPartyName,
        )

        // Step 1: Create a new reporting party by delisting a product
        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = TRADEMARK_INFRINGEMENT,
            comment = "Test creating and querying new reporting party",
            reportingParty = reportingParty,
        )

        // Step 2: Query for the newly created reporting party using the getReportingParties endpoint
        val reportingPartiesResponse = adminUserTester.getReportingParties(
            query = "lego", // Partial name search
            pageNumberParam = 1L,
            pageSizeParam = 10L,
        )

        // Step 3: Verify the new reporting party can be found and has correct data
        assertThat(reportingPartiesResponse.reportingParties).isNotEmpty()

        val foundReportingParty = reportingPartiesResponse.reportingParties.first {
            it.name == newReportingPartyName
        }
        assertThat(foundReportingParty.name).isEqualTo(newReportingPartyName)
        assertThat(foundReportingParty.token).isNotNull()

        // Step 4: Verify pagination data is correct
        with(reportingPartiesResponse.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1L)
            assertThat(pageSize).isEqualTo(10L)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isGreaterThanOrEqualTo(1)
        }
    }

    @Test
    fun `delisting product with existing reporting party should not change reporting party query`() {
        val product = productGenerator.next()
        assertEveryoneCanFetchProductByToken(product.token!!)

        // Step 1: Can query existing reporting party
        val initialReportingPartiesResponse = adminUserTester.getReportingParties(
            query = existingReportingParty.name!!,
            pageNumberParam = 1L,
            pageSizeParam = 10L,
        )
        assertThat(initialReportingPartiesResponse.reportingParties).hasSize(1)
        assertThat(initialReportingPartiesResponse.reportingParties.first().name).isEqualTo(existingReportingParty.name)
        assertThat(initialReportingPartiesResponse.reportingParties.first().token).isEqualTo(existingReportingParty.token)

        // Step 2: Delist product with existing reporting party
        adminUserTester.delistProduct(
            productToken = product.token!!.toToken(),
            brandToken = brandToken,
            delistingReason = TRADEMARK_INFRINGEMENT,
            comment = "Test delisting with existing reporting party",
            reportingParty = existingReportingParty,
        )

        // Step 3: Can still query existing reporting party
        val finalReportingPartiesResponse = adminUserTester.getReportingParties(
            query = existingReportingParty.name!!,
            pageNumberParam = 1L,
            pageSizeParam = 10L,
        )
        assertThat(finalReportingPartiesResponse.reportingParties).hasSize(1)
        assertThat(finalReportingPartiesResponse.reportingParties.first().name).isEqualTo(existingReportingParty.name)
        assertThat(finalReportingPartiesResponse.reportingParties.first().token).isEqualTo(existingReportingParty.token)
    }

    private fun delistProducts(products: List<Product>, reason: DelistedProduct.Reason = MISPRICED_RESOLD_PRODUCT, reportingParty: ReportingParty? = null) {
        products.mapIndexed { idx, product ->
            adminUserTester.delistProduct(
                productToken = product.token!!.toToken(),
                brandToken = brandToken,
                delistingReason = reason,
                comment = "Delisting product $idx",
                reportingParty = reportingParty,
            )
        }
    }

    private fun delistProductsWithDelay(
        products: List<Product>,
        reason: DelistedProduct.Reason = MISPRICED_RESOLD_PRODUCT,
        reportingParty: ReportingParty? = null,
    ) {
        products.mapIndexed { idx, product ->
            adminUserTester.delistProduct(
                productToken = product.token!!.toToken(),
                brandToken = brandToken,
                delistingReason = reason,
                comment = "Delisting product $idx",
                reportingParty = reportingParty,
            )
            clock.advance(1, MINUTES)
        }
    }

    private fun assertEveryoneCanFetchProductByToken(productToken: String) {
        assertThat(brandUserTester.getProduct(productToken)).isNotNull()
        assertThat(adminUserTester.getRetailerPdpResponseByToken(productToken).product).isNotNull()
        assertThat(retailerUserTester.getRetailerPdpResponseByToken(productToken).product).isNotNull()
    }

    private fun assertOnlyAdminCanFetchProductByToken(productToken: String) {
        assertThat(adminUserTester.getRetailerPdpResponseByToken(productToken).product).isNotNull()
        assertThatThrownBy {
            brandUserTester.getProduct(productToken)
        }.isNotFound()
        assertThatThrownBy {
            retailerUserTester.getRetailerPdpResponseByToken(productToken)
        }.isNotFound()
    }
}
