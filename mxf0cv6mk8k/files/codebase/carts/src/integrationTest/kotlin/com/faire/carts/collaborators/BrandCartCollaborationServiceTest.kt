package com.faire.carts.collaborators

import com.faire.api.isIllegalArgumentException
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartCollaboratorTable
import com.faire.carts.persistence.DbRetailerTable
import com.faire.carts.persistence.DbUserTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.BrandCartCollaborationService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.BRAND_CART_COLLABORATOR
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartCollaborationServiceTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbBrandCartFactory: DbBrandCart.Factory

    @Inject
    private lateinit var brandCartCollaborationService: BrandCartCollaborationService

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var userToken: Token<USER>
    private lateinit var brandToken: Token<BRAND>
    private lateinit var cartToken: Token<CART>
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandCartToken: Token<BRAND_CART>

    @BeforeEach
    fun setup() {
        val retailerUser = retailerUserTesterFactory.create()
        transactor.callPrimary { session ->
            val dbRetailer = session.createYawnCriteria(DbRetailerTable) { retailers ->
                addEq(retailers.token, retailerUser.retailerToken)
            }.uniqueResult()!!
            val brandEvent = testSetupHelper.createBrand()
            val dbUser = session.createYawnCriteria(DbUserTable) { users ->
                addEq(users.token, retailerUser.userToken)
            }.uniqueResult()!!
            val dbBrandCart = dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = CartQueries.findByToken(session, dbRetailer.cartToken!!),
                brandToken = brandEvent.token,
                fulfilledByFaireStatus = brandEvent.fulfilledByFaireStatus,
            )

            userToken = dbUser.token
            brandToken = brandEvent.token
            cartToken = dbRetailer.cartToken!!
            retailerToken = dbRetailer.token
            brandCartToken = dbBrandCart.token
        }
    }

    @Test
    fun `test addBrandCartCollaborator`() {
        brandCartCollaborationService.addBrandCartCollaborator(userToken, brandCartToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCollaborator = session.withoutIndexChecking {
                createYawnCriteria(DbBrandCartCollaboratorTable).uniqueResult()!!
            }
            with(dbBrandCartCollaborator) {
                assertThat(token.type()).isEqualTo(BRAND_CART_COLLABORATOR)
                assertThat(userToken).isEqualTo(userToken)
                assertThat(brandCart.token).isEqualTo(brandCartToken)
            }
        }
    }

    @Test
    fun `test addBrandCartCollaborator twice is idempotent`() {
        brandCartCollaborationService.addBrandCartCollaborator(userToken, brandCartToken)

        brandCartCollaborationService.addBrandCartCollaborator(userToken, brandCartToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCollaborator = session.withoutIndexChecking {
                createYawnCriteria(DbBrandCartCollaboratorTable).uniqueResult()!!
            }
            with(dbBrandCartCollaborator) {
                assertThat(token.type()).isEqualTo(BRAND_CART_COLLABORATOR)
                assertThat(userToken).isEqualTo(userToken)
                assertThat(brandCart.token).isEqualTo(brandCartToken)
            }
        }
    }

    @Test
    fun `cant add user to collaborators if not a part of that retailer`() {
        val retailer = retailerUserTesterFactory.create()

        assertThatThrownBy {
            brandCartCollaborationService.addBrandCartCollaborator(retailer.userToken, brandCartToken)
        }.isIllegalArgumentException()
    }

    @Test
    @RunJobs
    fun `owner adds to cart and is the only collaborator`() {
        val retailerUser = retailerUserTesterFactory.create()

        val product = testSetupHelper.publishProduct(brandToken = brandToken)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        transactor.callPrimaryReadOnly { session ->
            val numCollaborators = session.withoutIndexChecking {
                createYawnCriteria(DbBrandCartCollaboratorTable).rowCount()
            }
            assertThat(numCollaborators).isEqualTo(0)
        }

        retailerUser.addToCart(product, productOption)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartCollaborator = session.withoutIndexChecking {
                createYawnCriteria(DbBrandCartCollaboratorTable).uniqueResult()!!
            }
            with(dbBrandCartCollaborator) {
                assertThat(token.type()).isEqualTo(BRAND_CART_COLLABORATOR)
                assertThat(this.userToken).isEqualTo(retailerUser.userToken)
                assertThat(brandCart.brandToken).isEqualTo(brandToken)
            }
        }
    }
}
