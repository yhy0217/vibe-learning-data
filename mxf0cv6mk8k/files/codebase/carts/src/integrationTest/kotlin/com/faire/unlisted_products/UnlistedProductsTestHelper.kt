package com.faire.unlisted_products

import com.faire.carts.persistence.DbCart
import com.faire.carts.proto.GrpcCartsServiceClient
import com.faire.carts.proto.UnlistedProduct
import com.faire.carts.proto.UnlistedProduct.State.CREATED
import com.faire.carts.test.S2sGrpcCartsServiceClientFactory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.UNLISTED_PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ConfigVars
import com.faire.core.http.S2sGrpcClientFactory
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.unlisted_products.persistence.DbUnlistedProduct
import com.faire.unlisted_products.persistence.UnlistedProductQueries
import jakarta.inject.Inject
import misk.web.jetty.JettyService
import org.assertj.core.api.Assertions.assertThat

internal class UnlistedProductsTestHelper @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val s2sGrpcClientFactory: S2sGrpcClientFactory,
    private val jettyService: JettyService,
    private val configVars: ConfigVars,
    private val clock: Clock,
) {

    val cartToken = Token.generate<CART>()
    val brandToken = Token.generate<BRAND>()
    val retailerToken = Token.generate<RETAILER>()
    val brandOrderToken = Token.generate<BRAND_ORDER>()
    val productName = "some_product"
    val quantity = 20L
    val amountCents = 10L
    val currency = CurrencyUnit.USD

    private val unlistedProduct = UnlistedProduct(
        cartToken = cartToken.id,
        brandToken = brandToken.id,
        retailerToken = retailerToken.id,
        brandOrderToken = brandOrderToken.id,
        name = productName,
        wholesalePrice = moneyOf(
            amount = amountCents,
            currency = currency,
        ),
        quantity = quantity,
        url = "http://www.example.com",
    )

    val fieldsToCompareForCreate = listOf(
        DbUnlistedProduct::cartToken.name,
        DbUnlistedProduct::retailerToken.name,
        DbUnlistedProduct::brandToken.name,
        DbUnlistedProduct::name.name,
        DbUnlistedProduct::quantity.name,
        DbUnlistedProduct::wholesalePrice.name,
        DbUnlistedProduct::url.name,
    )

    fun createUnlistedProducts(
        count: Int,
        retailerToken: Token<RETAILER> = this.retailerToken,
        brandToken: Token<BRAND> = this.brandToken,
        cartToken: Token<CART> = this.cartToken,
        brandOrderToken: Token<BRAND_ORDER> = this.brandOrderToken,
        multipleCarts: Boolean = false,
        multipleBrands: Boolean = false,
        wholesalePrice: FaireMoney? = this.unlistedProduct.wholesalePrice!!,
        generateToken: Boolean = false,
        quantity: Long? = this.quantity,
    ): List<UnlistedProduct> {
        return (1..count).map { index ->
            unlistedProduct.copy(
                token = if (generateToken) Token.generate<UNLISTED_PRODUCT>().id else null,
                name = "${unlistedProduct.name}_$index",
                retailerToken = retailerToken.id,
                cartToken = if (multipleCarts) Token.generate<CART>().id else cartToken.id,
                brandToken = if (multipleBrands) Token.generate<BRAND>().id else brandToken.id,
                brandOrderToken = if (multipleBrands) {
                    Token.generate<BRAND_ORDER>().id
                } else {
                    brandOrderToken.id
                },
                wholesalePrice = wholesalePrice,
                quantity = quantity,
            )
        }
    }

    fun createBrandToken(): Token<BRAND> {
        return Token.generate()
    }

    fun createCartToken(): Token<CART> {
        return Token.generate()
    }

    fun createCart(
        retailerToken: Token<RETAILER>,
        cartToken: Token<CART> = Token.generate(),
    ): Token<CART> {
        transactor.callPrimary { session ->
            DbCart.create(
                session = session,
                retailerToken = retailerToken,
                now = clock.currentDateTime(),
                cartToken = cartToken,
            )
        }
        return cartToken
    }

    fun verifyDbUnlistedProductsExists(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        unlistedProducts: List<UnlistedProduct>,
        state: UnlistedProduct.State = CREATED,
        stateToQuery: UnlistedProduct.State? = CREATED,
    ): List<UnlistedProduct> {
        val unlistedProducts = transactor.callPrimaryReadOnly { session ->
            val dbUnlistedProducts = UnlistedProductQueries.findByBrandTokenOrCartTokenAndState(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
                states = stateToQuery?.let { listOf(it) } ?: listOf(),
            )

            assertThat(dbUnlistedProducts.map { wireAdapter.toWire(it) })
                .usingRecursiveFieldByFieldElementComparatorOnFields(*fieldsToCompareForCreate.toTypedArray())
                .containsExactlyInAnyOrderElementsOf(unlistedProducts)
            assertThat(dbUnlistedProducts.size).isEqualTo(unlistedProducts.size)
            assertThat(dbUnlistedProducts.map { it.state })
                .allMatch { it == state }

            dbUnlistedProducts.map { wireAdapter.toWire(it) }
        }

        return unlistedProducts
    }

    fun assertUnlistedProductsState(
        unlistedProductTokens: List<Token<UNLISTED_PRODUCT>>,
        state: UnlistedProduct.State,
        brandOrderToken: Token<BRAND_ORDER>? = null,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbUnlistedProducts = UnlistedProductQueries.findByTokens(
                session = session,
                tokens = unlistedProductTokens,
            )

            assertThat(dbUnlistedProducts).hasSize(unlistedProductTokens.size)
            assertThat(dbUnlistedProducts).allSatisfy { dbUnlistedProduct ->
                assertThat(dbUnlistedProduct.state).isEqualTo(state)
                if (brandOrderToken != null) {
                    assertThat(dbUnlistedProduct.brandOrderToken).isEqualTo(brandOrderToken)
                }
            }
        }
    }

    fun createGrpcCartsServiceClient(callingServiceName: String): GrpcCartsServiceClient {
        return S2sGrpcCartsServiceClientFactory.create(
            s2sGrpcClientFactory = s2sGrpcClientFactory,
            jettyService = jettyService,
            configVars = configVars,
            callingServiceName = callingServiceName,
        )
    }
}
