package com.faire.product.delisting

import com.faire.api.BadRequestException
import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isMultipleBadRequest
import com.faire.api.isMultipleNotFound
import com.faire.api.isNotFound
import com.faire.brand.admin.getAdminBrandComments
import com.faire.brand.getBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_DELISTING_REPORTING_PARTY
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED_DMCA
import com.faire.email.TestOutgoingEmailService
import com.faire.email_renderer.templates.RenderBrandProductsDelistedDmcaRequest
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.delistProduct
import com.faire.product.delistProducts
import com.faire.product.delisting.ProductDelistingSetting.BULK_PRODUCT_DELISTING_MAX_BATCH_SIZE_082322
import com.faire.product.getDelistedProducts
import com.faire.product.getReportingParties
import com.faire.product.relistProducts
import com.faire.products.AdminDelistedProductEvent
import com.faire.proto.admin.AdminComment.Reason.BRAND_PRODUCTS_DELISTED
import com.faire.proto.admin.AdminComment.Reason.BRAND_PRODUCTS_RELISTED
import com.faire.proto.data.Product
import com.faire.proto.product_delisting.DelistProductsRequest
import com.faire.proto.product_delisting.DelistedProduct.Reason.COPYRIGHT_INFRINGEMENT
import com.faire.proto.product_delisting.DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT
import com.faire.proto.product_delisting.DelistedProduct.Reason.REASON_UNKNOWN
import com.faire.proto.product_delisting.DelistedProduct.Reason.TRADEMARK_INFRINGEMENT
import com.faire.proto.product_delisting.RelistProductsRequest
import com.faire.proto.product_delisting.ReportingParty
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.TimeUnit.HOURS

@TagProductArea(ProductArea.PRODUCT_DELISTING)
internal class BackendAdminProductsDelistingApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .extraModules(BackendProductDelistingModule)
        .withRealEmailSender()
        .withMySql() // Keep MySQL: H2 compatibility issue
        .build()

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: ProductsDelistingTestScenario.Factory

    @Inject
    private lateinit var outgoingEmailService: TestOutgoingEmailService

    private lateinit var product: Product
    private lateinit var adminUserTester: AdminUserTester
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var existingReportingParty: ReportingParty

    @Before
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUserTester = testScenario.brandUserTester
        adminUserTester = testScenario.adminUserTester
        brandToken = brandUserTester.getBrandToken()
        product = productBuilderProvider.get().build(brandUserTester.getBrand())
        productToken = product.token!!.toToken()
        existingReportingParty = testScenario.reportingParties.first()
    }

    @Test
    fun `only admin can delist products`() {
        assertThatThrownBy {
            brandUserTester.api<AdminProductsDelistingApi>().delistProducts(
                DelistProductsRequest(
                    productTokens = listOf(productToken.id),
                    brandToken = brandToken.id,
                    reason = REASON_UNKNOWN,
                    comment = "test",
                ),
            )
        }.isForbidden()
        assertThat(adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)).isEmpty()
    }

    @Test
    fun `only admin can relist products`() {
        assertThatThrownBy {
            brandUserTester.api<AdminProductsDelistingApi>().relistProducts(
                RelistProductsRequest(
                    productTokens = listOf(productToken.id),
                    comment = "test",
                ),
            )
        }.isForbidden()
        assertThat(adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)).isEmpty()
    }

    @Test
    fun `all products should belong to the same brand`() {
        val otherBrand = brandBuilderProvider.get().build()
        val productNotBelongingToBrand = productBuilderProvider.get().build(otherBrand)

        assertThatThrownBy {
            adminUserTester.delistProducts(
                productTokens = listOf(productToken, productNotBelongingToBrand.token!!.toToken()),
                brandToken = brandToken,
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "Test",
            )
        }.isBadRequest(
            "Every product should belong to the same brand. " +
                "Products not belonging to brand $brandToken: [${productNotBelongingToBrand.token}]",
        )
        assertThat(adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)).isEmpty()

        assertThatThrownBy {
            adminUserTester.relistProducts(
                productTokens = listOf(productToken, productNotBelongingToBrand.token!!.toToken()),
                brandToken = brandToken,
                comment = "Test",
            )
        }.isBadRequest(
            "Every product should belong to the same brand. " +
                "Products not belonging to brand $brandToken: [${productNotBelongingToBrand.token}]",
        )
        assertThat(adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)).isEmpty()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `product is delisted and relisted if it has never been delisted before`() {
        val productDelistedAt = clock.currentDateTime()
        adminUserTester.delistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Test",
        )

        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isTrue()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(productDelistedAt)
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isNull()
                assertThat(relistComment).isNull()
            }
        }

        // Verify AdminDelistedProductEvent was emitted, so that catalogs will update the FOR_SALE state
        val delistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(delistEvents.single().productToken).isEqualTo(productToken)

        val adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }

        // assert that any one of the testinfo appender entries is the delisting log
        assertThat(
            TestInfoAppender.takeEntries(),
        ).anyMatch { entry ->
            entry.message.startsWith("Delisting products") &&
                entry.metadata["brandToken"] == brandToken &&
                entry.metadata["numberOfProductTokens"].toString().toInt() == 1
        }

        clock.advance(1, HOURS)
        val productRelistedAt = clock.currentDateTime()
        adminUserTester.relistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            comment = "Relist",
        )

        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isFalse()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(productDelistedAt)
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isEqualTo(productRelistedAt)
                assertThat(relistComment).isEqualTo("Relist")
            }
        }

        // Verify AdminDelistedProductEvent was emitted for relisting
        val relistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(relistEvents.single().productToken).isEqualTo(productToken)

        assertThat(
            TestInfoAppender.takeEntries(),
        ).anyMatch { entry ->
            entry.message.startsWith("Relisting products") &&
                entry.metadata["brandToken"] == brandToken &&
                entry.metadata["numberOfProductTokens"].toString().toInt() == 1
        }
    }

    @Test
    fun `product delisting and relisting supports partial success and returns appropriate status code for failures`() {
        val nonExistingProductToken = "p_12345".toToken<PRODUCT>()
        val delistedAt = clock.currentDateTime()

        // Delist products
        assertThatThrownBy {
            adminUserTester.delistProducts(
                productTokens = listOf(productToken, nonExistingProductToken),
                brandToken = brandToken,
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "Test Delist",
            )
        }.isMultipleNotFound("Failed to delist some products.")

        // valid product still got delisted
        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isTrue()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(delistedAt)
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test Delist")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isNull()
                assertThat(relistComment).isNull()
            }
        }

        // Verify AdminDelistedProductEvent was emitted, so that catalogs will update the FOR_SALE state
        val delistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(delistEvents.single().productToken).isEqualTo(productToken)

        var adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test Delist")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }

        clock.advance(5, HOURS)
        val relistedAt = clock.currentDateTime()

        // Relist products
        assertThatThrownBy {
            adminUserTester.relistProducts(
                productTokens = listOf(productToken, nonExistingProductToken),
                brandToken = brandToken,
                comment = "Test Relist",
            )
        }.isMultipleNotFound("Failed to relist some products.")

        // valid product still got relisted
        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isFalse()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(delistedAt)
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test Delist")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isEqualTo(relistedAt)
                assertThat(relistComment).isEqualTo("Test Relist")
            }
        }

        // Verify AdminDelistedProductEvent was emitted for the relisted product
        val relistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(relistEvents.single().productToken).isEqualTo(productToken)

        adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test Relist")
            assertThat(actionDescription).isEqualTo("1 product relisted")
        }
    }

    @Test
    fun `upper bound on product tokens is respected when delisting or relisting products`() {
        settingsMutator.writeSingleValue(BULK_PRODUCT_DELISTING_MAX_BATCH_SIZE_082322, 1)

        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()

        assertThatThrownBy {
            adminUserTester.delistProducts(
                productTokens = listOf(productToken1, productToken2),
                brandToken = brandToken,
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "Test",
            )
        }.isBadRequest("Cannot delist more than 1 product tokens.")
        assertThat(adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)).isEmpty()

        assertThatThrownBy {
            adminUserTester.relistProducts(
                productTokens = listOf(productToken1, productToken2),
                brandToken = brandToken,
                comment = "Test",
            )
        }.isBadRequest("Cannot relist more than 1 product tokens.")
        assertThat(adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)).isEmpty()
    }

    @Test
    fun `product can be delisted more than once`() {
        val delistTime = clock.currentDateTime()
        adminUserTester.delistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Test",
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(AdminDelistedProductQueries.isProductDelisted(session, productToken)).isTrue()
        }

        // Verify AdminDelistedProductEvent was emitted, so that catalogs will update the FOR_SALE state
        val delistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(delistEvents.single().productToken).isEqualTo(productToken)

        var adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }

        clock.advance(12, HOURS)

        adminUserTester.relistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            comment = "Test Relisting",
        )

        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isFalse()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(delistTime)
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isEqualTo(clock.currentDateTime())
                assertThat(relistComment).isEqualTo("Test Relisting")
                assertThat(relistedByUser!!.token.id).isEqualTo(adminUserTester.userToken)
            }
        }

        // Verify AdminDelistedProductEvent was emitted for relisting
        val relistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(relistEvents.single().productToken).isEqualTo(productToken)

        adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test Relisting")
            assertThat(actionDescription).isEqualTo("1 product relisted")
        }

        clock.advance(1, HOURS)

        adminUserTester.delistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Test 2",
        )

        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isTrue()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(clock.currentDateTime())
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test 2")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isNull()
                assertThat(relistComment).isNull()
            }
        }

        // Verify AdminDelistedProductEvent was emitted for second delisting
        val secondDelistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(secondDelistEvents.single().productToken).isEqualTo(productToken)

        adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        assertThat(adminComments).hasSize(2)
        with(adminComments[0]) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }
        with(adminComments[1]) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Test 2")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }
    }

    @Test
    fun `cannot delist products when some are already delisted`() {
        // Create additional products for this test
        val product2 = productBuilderProvider.get().build(brandUserTester.getBrand())
        val product3 = productBuilderProvider.get().build(brandUserTester.getBrand())
        val productToken2 = product2.token!!.toToken<PRODUCT>()
        val productToken3 = product3.token!!.toToken<PRODUCT>()

        // First, delist one of the products
        adminUserTester.delistProducts(
            productTokens = listOf(productToken2),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Initial delisting",
        )

        // Verify the product was delisted
        val delistedProducts2 = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken2.id)
        val delistedProducts1 = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        val delistedProducts3 = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken3.id)

        assertThat(delistedProducts2.delistedProductsWithReason).isNotEmpty() // product2 is delisted
        assertThat(delistedProducts1.delistedProductsWithReason).isEmpty() // product1 is not delisted
        assertThat(delistedProducts3.delistedProductsWithReason).isEmpty() // product3 is not delisted

        // Clear events from the first delisting
        eventBus.clearEvents<AdminDelistedProductEvent>()

        // Now try to delist all three products (including the already delisted one)
        assertThatThrownBy {
            adminUserTester.delistProducts(
                productTokens = listOf(productToken, productToken2, productToken3),
                brandToken = brandToken,
                delistingReason = MISPRICED_RESOLD_PRODUCT,
                comment = "Batch delisting attempt",
            )
        }.isMultipleBadRequest(
            message = "Some products are already delisted",
            entityTokens = listOf(productToken2.id),
        )

        // Verify that NONE of the previously non-delisted products got delisted
        // (the batch operation should fail completely)
        val delistedProducts2After = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken2.id)
        val delistedProducts1After = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        val delistedProducts3After = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken3.id)

        assertThat(delistedProducts2After.delistedProductsWithReason).isNotEmpty() // Still delisted from before
        assertThat(delistedProducts1After.delistedProductsWithReason).isEmpty() // Should remain not delisted
        assertThat(delistedProducts3After.delistedProductsWithReason).isEmpty() // Should remain not delisted

        // Verify no AdminDelistedProductEvent was emitted for the failed batch operation
        val events = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(events).isEmpty()

        // Verify no admin comment was created for the failed batch operation
        val adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        // Should only have 1 comment from the initial single product delisting, not the failed batch
        with(adminComments.single()) {
            assertThat(comment).isEqualTo("Initial delisting")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }
    }

    @Test
    fun `reporting party is ignored when delisting reason is MISPRICED_RESOLD_PRODUCT`() {
        val reportingPartyName = "Ignored Reporting Party"
        val reportingParty = ReportingParty(
            name = reportingPartyName,
        )

        // Delist the product with MISPRICED_RESOLD_PRODUCT reason and include a reporting party
        // The reporting party should be ignored
        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Test delisting with ignored reporting party",
            reportingParty = reportingParty,
        )

        // Verify that the reporting party is not created
        val reportingPartiesResponse = adminUserTester.getReportingParties(
            query = reportingPartyName,
        )
        assertThat(reportingPartiesResponse.reportingParties).isEmpty()
    }

    @Test
    fun `reporting party with both token and name null returns bad request`() {
        // Both token and name are null
        val emptyReportingParty = ReportingParty()

        assertThatThrownBy {
            adminUserTester.delistProduct(
                productToken = productToken,
                brandToken = brandToken,
                delistingReason = COPYRIGHT_INFRINGEMENT,
                comment = "Test with empty reporting party",
                reportingParty = emptyReportingParty,
            )
        }.isBadRequest("Must provide name for a new or existing reporting party if token is not set")

        // Verify product was not delisted
        val delistedProducts = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        assertThat(delistedProducts.delistedProductsWithReason).isEmpty()
    }

    @Test
    fun `reporting party with null token and empty name returns bad request`() {
        val emptyReportingParty = ReportingParty(
            name = "", // Empty string name
        )

        assertThatThrownBy {
            adminUserTester.delistProduct(
                productToken = productToken,
                brandToken = brandToken,
                delistingReason = TRADEMARK_INFRINGEMENT,
                comment = "Test with empty name reporting party",
                reportingParty = emptyReportingParty,
            )
        }.isBadRequest("Must provide name for a new or existing reporting party if token is not set")

        // Verify product was not delisted
        val delistedProducts = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        assertThat(delistedProducts.delistedProductsWithReason).isEmpty()
    }

    @Test
    @RunJobs
    fun `new reporting party is created for product delisting`() {
        val reportingPartyName = "Mattel Inc"
        val reportingPartyForRequest = ReportingParty(
            // Name of new reporting party which does not match any existing reporting parties
            name = reportingPartyName,
        )

        val delistComment = "Test copyright infringement with reporting party"
        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandToken,
            delistingReason = COPYRIGHT_INFRINGEMENT,
            comment = delistComment,
            reportingParty = reportingPartyForRequest,
        )

        // Verify that the reporting party name is included in the delisting email
        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED_DMCA)
            .withJson<RenderBrandProductsDelistedDmcaRequest> {
                assertThat(type).isEqualTo(RenderBrandProductsDelistedDmcaRequest.Type.COPYRIGHT_INFRINGEMENT)
                assertThat(reportingPartyName).isEqualTo(reportingPartyForRequest.name)
            }

        // Verify product was delisted
        val delistedProducts = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        with(delistedProducts.delistedProductsWithReason.single()) {
            assertThat(product?.token).isEqualTo(productToken.id)
            assertThat(reason).isEqualTo(COPYRIGHT_INFRINGEMENT)
        }

        // Verify only one entry for the reporting party exists
        val reportingPartiesResponse = adminUserTester.getReportingParties(
            query = reportingPartyForRequest.name,
        )
        with(reportingPartiesResponse) {
            val reportingParty = reportingParties.single()
            assertThat(reportingParty.name).isEqualTo(reportingPartyForRequest.name)
        }
    }

    @Test
    @RunJobs
    fun `existing reporting party is referenced for product delisting when token provided`() {
        // Use the token of an existing reporting party
        val reportingPartyForRequest = ReportingParty(
            token = existingReportingParty.token, // Use existing token
        )

        val delistComment = "Test with existing reporting party token"
        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandToken,
            delistingReason = TRADEMARK_INFRINGEMENT,
            comment = delistComment,
            reportingParty = reportingPartyForRequest,
        )

        // Verify that the reporting party name is included in the delisting email
        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED_DMCA)
            .withJson<RenderBrandProductsDelistedDmcaRequest> {
                assertThat(type).isEqualTo(RenderBrandProductsDelistedDmcaRequest.Type.TRADEMARK_INFRINGEMENT)
                assertThat(reportingPartyName).isEqualTo(existingReportingParty.name)
            }

        // Verify product was delisted
        val delistedProducts = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        with(delistedProducts.delistedProductsWithReason.single()) {
            assertThat(product?.token).isEqualTo(productToken.id)
            assertThat(reason).isEqualTo(TRADEMARK_INFRINGEMENT)
        }

        // Verify only one entry for the reporting party exists
        val reportingPartiesResponse = adminUserTester.getReportingParties(
            query = existingReportingParty.name,
        )
        with(reportingPartiesResponse) {
            val reportingParty = reportingParties.single()
            assertThat(reportingParty.name).isEqualTo(existingReportingParty.name)
            assertThat(reportingParty.token).isEqualTo(existingReportingParty.token)
        }
    }

    @Test
    fun `bad request response is returned for product delisting when reporting party token does not exist`() {
        // Create a reporting party with a non-existent token
        val nonExistentToken = Token.generate<PRODUCT_DELISTING_REPORTING_PARTY>()
        val invalidReportingParty = ReportingParty(
            token = nonExistentToken.id, // Use a token that doesn't exist in the database
        )

        // Attempt to delist with COPYRIGHT_INFRINGEMENT reason using non-existent token
        assertThatThrownBy {
            adminUserTester.delistProduct(
                productToken = productToken,
                brandToken = brandToken,
                delistingReason = COPYRIGHT_INFRINGEMENT,
                comment = "Test with non-existent reporting party token",
                reportingParty = invalidReportingParty,
            )
        }.isNotFound("No BackendAdminProductDelistingReportingParty found with token of ${nonExistentToken.id}")

        // Verify product was not delisted
        val delistedProducts = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        assertThat(delistedProducts.delistedProductsWithReason).isEmpty()
    }

    @Test
    @RunJobs
    fun `existing reporting party is referenced for product delisting when name provided`() {
        // Use the name of an existing reporting party from the test scenario, but no token
        val reportingPartyByName = ReportingParty(
            name = existingReportingParty.name, // Use exact name of existing party
        )

        // Delist the product using the existing reporting party's name
        val delistComment = "Test with existing reporting party name"
        adminUserTester.delistProduct(
            productToken = productToken,
            brandToken = brandToken,
            delistingReason = COPYRIGHT_INFRINGEMENT,
            comment = delistComment,
            reportingParty = reportingPartyByName,
        )

        // Verify that the reporting party name is included in the delisting email
        outgoingEmailService.assertLastEmail(BRAND_PRODUCTS_DELISTED_DMCA)
            .withJson<RenderBrandProductsDelistedDmcaRequest> {
                assertThat(type).isEqualTo(RenderBrandProductsDelistedDmcaRequest.Type.COPYRIGHT_INFRINGEMENT)
                assertThat(reportingPartyName).isEqualTo(existingReportingParty.name)
            }

        // Verify product was delisted
        val delistedProducts = adminUserTester.getDelistedProducts(brandToken = brandToken, query = productToken.id)
        with(delistedProducts.delistedProductsWithReason.single()) {
            assertThat(product?.token).isEqualTo(productToken.id)
            assertThat(reason).isEqualTo(COPYRIGHT_INFRINGEMENT)
        }

        // Verify only one entry for the reporting party exists
        val reportingPartiesResponse = adminUserTester.getReportingParties(
            query = existingReportingParty.name,
        )
        with(reportingPartiesResponse) {
            val reportingParty = reportingParties.single()
            assertThat(reportingParty.name).isEqualTo(existingReportingParty.name)
            assertThat(reportingParty.token).isEqualTo(existingReportingParty.token)
        }
    }

    @Test
    fun `relisting a product that has not been delisted should be a no-op`() {
        adminUserTester.relistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            comment = "Test Relist",
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)).isNull()
        }
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `relisting products is idempotent`() {
        val delistedAt = clock.currentDateTime()
        adminUserTester.delistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Test Delist",
        )

        // Clear events as to not pollute the relist events.
        eventBus.clearEvents<AdminDelistedProductEvent>()

        clock.advance(2, HOURS)
        val relistedAt = clock.currentDateTime()

        adminUserTester.relistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            comment = "Test Relist",
        )

        var adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)
        assertThat(adminComments).hasSize(1)

        clock.advance(2, HOURS)

        adminUserTester.relistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            comment = "Test 2",
        )

        transactor.callReplicaReadOnly { session ->
            with(AdminDelistedProductQueries.findLatestByProductToken(session, productToken)!!) {
                assertThat(isDelisted).isFalse()
                assertThat(product.token).isEqualTo(productToken)
                assertThat(delistedAt).isEqualTo(delistedAt)
                assertThat(delistReason).isEqualTo(MISPRICED_RESOLD_PRODUCT)
                assertThat(delistComment).isEqualTo("Test Delist")
                assertThat(delistedByUser.token.id).isEqualTo(adminUserTester.userToken)
                assertThat(relistedAt).isEqualTo(relistedAt)
                assertThat(relistComment).isEqualTo("Test Relist")
            }
        }

        // Verify AdminDelistedProductEvent was emitted for relisting. It should be only one, due to idempotence.
        val relistEvents = eventBus.takeEvents<AdminDelistedProductEvent>()
        assertThat(relistEvents.single().productToken).isEqualTo(productToken)

        adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)
        assertThat(adminComments).hasSize(1)

        assertThat(TestWarningAppender.takeLastMessageContaining("Product $productToken is not currently delisted."))
            .isNotNull()
    }

    @Test
    fun `delisting or relisting without a comment creates a default admin comment`() {
        adminUserTester.delistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = null,
        )

        var adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Products delisted")
            assertThat(actionDescription).isEqualTo("1 product delisted")
        }

        clock.advance(2, HOURS)

        adminUserTester.relistProducts(
            productTokens = listOf(productToken),
            brandToken = brandToken,
            comment = null,
        )

        adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)
        assertThat(adminComments).hasSize(1)
        with(adminComments.single()) {
            assertThat(userToken).isEqualTo(adminUserTester.userToken)
            assertThat(comment).isEqualTo("Products relisted")
            assertThat(actionDescription).isEqualTo("1 product relisted")
        }
    }

    @Test
    fun `admin comment action descriptions pluralize`() {
        val productToken2 = productBuilderProvider.get()
            .build(brandUserTester.getBrand())
            .token!!.toToken<PRODUCT>()

        adminUserTester.delistProducts(
            productTokens = listOf(productToken, productToken2),
            brandToken = brandToken,
            delistingReason = MISPRICED_RESOLD_PRODUCT,
            comment = "Test",
        )

        clock.advance(2, HOURS)

        adminUserTester.relistProducts(
            productTokens = listOf(productToken, productToken2),
            brandToken = brandToken,
            comment = "Test",
        )

        var adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_DELISTED)
        assertThat(adminComments).hasSize(1)
        assertThat(adminComments.single().actionDescription).isEqualTo("2 products delisted")

        adminComments = adminUserTester.getAdminBrandComments(brandToken.id, BRAND_PRODUCTS_RELISTED)
        assertThat(adminComments).hasSize(1)
        assertThat(adminComments.single().actionDescription).isEqualTo("2 products relisted")
    }

    @Test
    fun `cannot list reporting parties without providing a partial name filter`() {
        val exception = assertThrows<BadRequestException> {
            adminUserTester.getReportingParties()
        }

        assertThat(exception.message).isEqualTo("Must provide query parameter 'query'")
    }

    @Test
    fun `requires reporting parties name filter to be 3 or more characters long`() {
        val exception = assertThrows<BadRequestException> {
            adminUserTester.getReportingParties(query = "ab")
        }

        assertThat(exception.message).isEqualTo("query 'ab' must be at least 3 characters long")
    }

    @Test
    fun `get reporting parties that match a partial name filter`() {
        // Test case-insensitive filtering with partial match
        val response = adminUserTester.getReportingParties(query = "entertainment")

        with(response) {
            assertThat(reportingParties).hasSize(5)

            val reportingPartyNames = reportingParties.map { it.name }

            // Reporting parties should be sorted lexicographically
            assertThat(reportingPartyNames.filterNotNull()).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER)

            assertThat(reportingPartyNames).containsExactlyInAnyOrder(
                "Lionsgate Entertainment",
                "Marvel Entertainment",
                "MTV Entertainment Studios",
                "Sony Music Entertainment",
                "Sony Pictures Entertainment",
            )
        }

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(5)
        }
    }

    @Test
    fun `get single reporting party match with partial name filter`() {
        val response = adminUserTester.getReportingParties(query = "disney")

        with(response) {
            assertThat(reportingParties).hasSize(1)
            assertThat(reportingParties.single().name).isEqualTo("The Walt Disney Company")
        }

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(1)
        }
    }

    @Test
    fun `can paginate reporting parties`() {
        val response = adminUserTester.getReportingParties(query = "studio", pageNumberParam = 2, pageSizeParam = 4)

        with(response) {
            assertThat(reportingParties).hasSize(2)
            assertThat(reportingParties.map { it.name }).containsExactly(
                "Pixar Animation Studios",
                "Studio Ghibli",
            )
        }

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(2)
            assertThat(pageSize).isEqualTo(4)
            assertThat(pageCount).isEqualTo(2)
            assertThat(totalResults).isEqualTo(6)
        }
    }

    @Test
    fun `no reporting parties match query`() {
        val response = adminUserTester.getReportingParties(query = "nonexistent")
        assertThat(response.reportingParties).isEmpty()

        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(0)
            assertThat(totalResults).isEqualTo(0)
        }
    }

    @Test
    fun `only admins can get reporting parties`() {
        // Brand user should not be able to access the endpoint
        assertThatThrownBy {
            brandUserTester.api<AdminProductsDelistingApi>().getReportingParties(null, null, null)
        }.isForbidden()
    }
}
