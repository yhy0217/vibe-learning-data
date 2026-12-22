package com.faire.carts.issues.auto_resolution

import com.faire.api.isIllegalStateException
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.test.asserts.containsExactly
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartScopingTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandCartScoping: BrandCartScoping

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brandCartToken: Token<BRAND_CART>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()

        val product = productBuilderProvider.get().build(brand)
        retailer.addToCart(product)

        brandCartToken = retailer.getCart().brandCarts.single().token!!.toToken()
    }

    @Test
    fun `throws for non-existent brand cart`() {
        val brandCartToken = Token.generate<BRAND_CART>()
        assertThatThrownBy {
            brandCartScoping.inTokenScopedContext(brandCartToken, useReplica = false) {
                brandCartScoping.populateDiagnosticContext()
            }
        }.isIllegalStateException("Cannot start scope for non-existent brand cart $brandCartToken")
    }

    @Test
    fun `throws if we get context outside of scope`() {
        assertThatThrownBy {
            brandCartScoping.populateDiagnosticContext()
        }.isIllegalStateException("Not in scope")
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `can enter scope`(useReplica: Boolean) {
        brandCartScoping.inTokenScopedContext(brandCartToken, useReplica = useReplica) {
            assertThat(brandCartScoping.isInScope()).isTrue()
            assertThat(brandCartScoping.populateDiagnosticContext()).containsExactly(
                "faire.brand_cart.token" to brandCartToken.id,
                "faire.cart.token" to retailer.cartToken.id,
                "faire.brand.token" to brand.token.id,
                "faire.retailer.token" to retailer.retailerToken.id,
            )
        }
    }

    @Test
    fun `cannot enter a scope if already in scope`() {
        brandCartScoping.inTokenScopedContext(brandCartToken, useReplica = false) {
            assertThatThrownBy {
                brandCartScoping.inTokenScopedContext(brandCartToken, useReplica = false) {
                    brandCartScoping.populateDiagnosticContext()
                }
            }.isIllegalStateException("Cannot start scope when there is another scope started")
        }
    }

    @Test
    fun `cannot enter scope in a transaction`() {
        transactor.callPrimary { _ ->
            assertThatThrownBy {
                brandCartScoping.inTokenScopedContext(brandCartToken, useReplica = false) {
                    brandCartScoping.populateDiagnosticContext()
                }
            }.isIllegalStateException("Cannot start scope while inside a transaction")
        }
    }
}
