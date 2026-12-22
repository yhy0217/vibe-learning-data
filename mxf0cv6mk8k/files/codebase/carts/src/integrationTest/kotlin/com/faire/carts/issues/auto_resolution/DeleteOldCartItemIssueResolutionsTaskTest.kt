package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.CART_ITEM_ISSUE_RESOLUTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class DeleteOldCartItemIssueResolutionsTaskTest {
    @MiskTestModule
    val module = TestCartsAppModule(bindRealCartItemIssueResolvers = false)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var autoResolutionEngine: AutoResolutionEngine

    @Inject
    private lateinit var dbCartItemIssueFactory: DbCartItemIssue.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cartItemIssueResolver: TestCartItemIssueResolver

    @Inject
    private lateinit var deleteOldCartItemIssueResolutionsTask: DeleteOldCartItemIssueResolutionsTask

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var product2: TestSetupProduct
    private lateinit var cartItemToken: Token<CART_ITEM>
    private lateinit var cartItemToken2: Token<CART_ITEM>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get().build(brand)
        product2 = productBuilderProvider.get().build(brand)

        cartItemToken = retailerUser
            .addToCart(product)
            .getAllCartItems().single { it.productToken == product.token.id }.token!!.toToken()

        cartItemToken2 = retailerUser
            .addToCart(product2)
            .getAllCartItems().single { it.productToken == product2.token.id }.token!!.toToken()

        cartItemIssueResolver.setQuantityForUpdate(12)
    }

    @Test
    @RunJobs
    fun `deletes auto resolutions that are older than 6 months and ready for cleanup`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken)
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken2)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        val resolutionTokens = transactor.callPrimary { session ->
            val dbCartItemIssueResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { r ->
                addEq(r.cartItemToken, cartItemToken)
            }.uniqueResult()!!
            val dbCartItemIssueResolution2 = session.createYawnCriteria(DbCartItemIssueResolutionTable) { r ->
                addEq(r.cartItemToken, cartItemToken2)
            }.uniqueResult()!!
            dbCartItemIssueResolution.isReadyForCleanUp = true
            session.update(dbCartItemIssueResolution)
            dbCartItemIssueResolution2.isReadyForCleanUp = true
            session.update(dbCartItemIssueResolution2)
            listOf(dbCartItemIssueResolution.token, dbCartItemIssueResolution2.token)
        }

        deleteOldCartItemIssueResolutionsTask.doWork()

        for (resolutionToken in resolutionTokens) {
            assertResolutionExists(resolutionToken, expected = true)
        }

        clock.advanceMonths(6)

        deleteOldCartItemIssueResolutionsTask.doWork()

        for (resolutionToken in resolutionTokens) {
            assertResolutionExists(resolutionToken, expected = false)
        }
    }

    @Test
    @RunJobs
    fun `does not delete resolutions that are not ready for cleanup`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken)
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken2)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        val resolutionTokens = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemIssueResolutionTable) { r ->
                addIn(r.cartItemToken, cartItemToken, cartItemToken2)
                project(r.token)
            }.list()
        }

        clock.advanceMonths(6)

        for (resolutionToken in resolutionTokens) {
            assertResolutionExists(resolutionToken, expected = true)
        }

        deleteOldCartItemIssueResolutionsTask.doWork()

        for (resolutionToken in resolutionTokens) {
            assertResolutionExists(resolutionToken, expected = true)
        }
    }

    private fun createDbCartItemIssue(
        session: WriteSession,
        cartItemToken: Token<CART_ITEM>,
    ) {
        val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)

        val dbCartItemIssue = dbCartItemIssueFactory.create(
            session = session,
            staleEntityVersion = 1L,
            staleEntityToken = dbCartItem.token,
            dbCartItem = dbCartItem,
            issue = CartItemIssue(
                reason = TESTING_ONLY_ISSUE_ONE,
                message = "Testing only issue one",
            ),
            now = clock.currentDateTime(),
        )

        session.save(dbCartItemIssue)
    }

    @Test
    @RunJobs
    fun `uses default cutoff when setting is not explicitly configured`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        val resolutionToken = transactor.callPrimary { session ->
            val dbCartItemIssueResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { r ->
                addEq(r.cartItemToken, cartItemToken)
            }.uniqueResult()!!
            dbCartItemIssueResolution.isReadyForCleanUp = true
            session.update(dbCartItemIssueResolution)
            dbCartItemIssueResolution.token
        }

        // Default is 6 months, so should still exist
        clock.advanceMonths(6)
        deleteOldCartItemIssueResolutionsTask.doWork()
        assertResolutionExists(resolutionToken, expected = false)
    }

    @Test
    @RunJobs
    fun `uses custom cutoff value from setting`() {
        settingsMutator.writeSingleValue(CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS, 3)

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        val resolutionToken = transactor.callPrimary { session ->
            val dbCartItemIssueResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { r ->
                addEq(r.cartItemToken, cartItemToken)
            }.uniqueResult()!!
            dbCartItemIssueResolution.isReadyForCleanUp = true
            session.update(dbCartItemIssueResolution)
            dbCartItemIssueResolution.token
        }

        // With custom cutoff of 3 months, should be deleted after 3 months
        clock.advanceMonths(3)
        deleteOldCartItemIssueResolutionsTask.doWork()
        assertResolutionExists(resolutionToken, expected = false)
    }

    @Test
    @RunJobs
    fun `falls back to default when invalid cutoff value is configured`() {
        settingsMutator.writeSingleValue(CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS, 0)

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        val resolutionToken = transactor.callPrimary { session ->
            val dbCartItemIssueResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { r ->
                addEq(r.cartItemToken, cartItemToken)
            }.uniqueResult()!!
            dbCartItemIssueResolution.isReadyForCleanUp = true
            session.update(dbCartItemIssueResolution)
            dbCartItemIssueResolution.token
        }

        // Invalid value (0), should fall back to default (6 months)
        clock.advanceMonths(6)
        deleteOldCartItemIssueResolutionsTask.doWork()
        assertResolutionExists(resolutionToken, expected = false)
    }

    private fun assertResolutionExists(resolutionToken: Token<CART_ITEM_ISSUE_RESOLUTION>, expected: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val queriedResolutionToken = session.createYawnProjectedCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.token, resolutionToken)
                project(resolution.token)
            }.uniqueResult()
            if (expected) {
                assertThat(queriedResolutionToken).isNotNull()
            } else {
                assertThat(queriedResolutionToken).isNull()
            }
        }
    }
}
