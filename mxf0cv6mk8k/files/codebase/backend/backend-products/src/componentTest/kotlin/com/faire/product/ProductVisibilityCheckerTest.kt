package com.faire.product

import com.faire.api.isNotFound
import com.faire.brand.BrandDbSeeder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.UserRole
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private val HIDDEN_LIFECYCLE_STATES = listOf(
    LifecycleState.DRAFT,
    LifecycleState.UNPUBLISHED,
    LifecycleState.SOFT_DELETED,
)

private data object FakeEmployeeSessionData : FakeSessionData(
    type = SessionData.SessionType.USER,
    userRoles = setOf(UserRole.ADMIN),
)

@TagProductArea(ProductArea.BRAND_REVIEWS)
internal class ProductVisibilityCheckerTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(BackendDbInfraTestModule)
        .withClassUnderTest(ProductVisibilityChecker::class)
        .build()

    @Inject
    private lateinit var productVisibilityChecker: ProductVisibilityChecker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    private lateinit var owningBrandToken: Token<BRAND>

    @Before
    fun setup() {
        owningBrandToken = brandDbSeeder.seed()
    }

    @Test
    fun `a published product is visible to every session`() {
        val productToken = createProduct(LifecycleState.PUBLISHED)
        val sessions = listOf(
            null,
            FakeLoggedOutSessionData,
            FakeBrandSessionData(Token.generate<BRAND>()),
            FakeBrandSessionData(owningBrandToken),
        )

        for (sessionData in sessions) {
            assertThatCode { checkVisible(productToken, sessionData) }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `a product that is not published is visible to the brand that owns it`() {
        for (lifecycleState in HIDDEN_LIFECYCLE_STATES) {
            val productToken = createProduct(lifecycleState)
            assertThatCode { checkVisible(productToken, FakeBrandSessionData(owningBrandToken)) }
                .doesNotThrowAnyException()
        }
    }

    @Test
    fun `a product that is not published is visible to employees`() {
        for (lifecycleState in HIDDEN_LIFECYCLE_STATES) {
            val productToken = createProduct(lifecycleState)
            assertThatCode { checkVisible(productToken, FakeEmployeeSessionData) }.doesNotThrowAnyException()
        }
    }

    @Test
    fun `a product that is not published is hidden from another brand`() {
        for (lifecycleState in HIDDEN_LIFECYCLE_STATES) {
            val productToken = createProduct(lifecycleState)
            assertThatThrownBy { checkVisible(productToken, FakeBrandSessionData(Token.generate<BRAND>())) }
                .isNotFound()
        }
    }

    @Test
    fun `a product that is not published is hidden from a session without a brand`() {
        for (lifecycleState in HIDDEN_LIFECYCLE_STATES) {
            val productToken = createProduct(lifecycleState)
            assertThatThrownBy { checkVisible(productToken, FakeLoggedOutSessionData) }.isNotFound()
        }
    }

    @Test
    fun `a product that is not published is hidden when there is no session`() {
        for (lifecycleState in HIDDEN_LIFECYCLE_STATES) {
            val productToken = createProduct(lifecycleState)
            assertThatThrownBy { checkVisible(productToken, sessionData = null) }.isNotFound()
        }
    }

    @Test
    fun `a product that does not exist is not found`() {
        assertThatThrownBy { checkVisible(Token.generate<PRODUCT>(), FakeEmployeeSessionData) }.isNotFound()
    }

    @Test
    fun `a product that is unpublished after being published stops being visible`() {
        val productToken = createProduct(LifecycleState.PUBLISHED)
        val sessionData = FakeBrandSessionData(Token.generate<BRAND>())
        assertThatCode { checkVisible(productToken, sessionData) }.doesNotThrowAnyException()

        transactor.callPrimary { session ->
            ProductComponentTestFixture.update(
                session = session,
                productToken = productToken,
                lifecycleState = LifecycleState.UNPUBLISHED,
            )
        }

        assertThatThrownBy { checkVisible(productToken, sessionData) }.isNotFound()
    }

    private fun checkVisible(productToken: Token<PRODUCT>, sessionData: SessionData?) {
        if (sessionData == null) {
            sessionDataProvider.remove()
        } else {
            sessionDataProvider.set(sessionData)
        }
        productVisibilityChecker.checkProductVisibleToCurrentSession(productToken)
    }

    private fun createProduct(lifecycleState: LifecycleState): Token<PRODUCT> {
        return transactor.callPrimary { session ->
            ProductComponentTestFixture.create(
                session = session,
                brandToken = owningBrandToken,
                lifecycleState = lifecycleState,
            ).token
        }
    }
}
