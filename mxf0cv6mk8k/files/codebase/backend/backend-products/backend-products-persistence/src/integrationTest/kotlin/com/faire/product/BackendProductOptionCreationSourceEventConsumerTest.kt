package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductOptionCreationSourceEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductOptionCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.Measurements
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByModule
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductOptionCreationSourceEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var productToken: Token<PRODUCT>

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        // TODO(FD-237723): Remove once existing Product is not needed.
        productToken = serviceEventFixture.createProduct(brandToken = brand.token!!.toToken()).token
    }

    @Test
    fun `creating a product option doesn't publish a ProductOptionCreationSourceEvent`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()

        val usaPrice = ProductOption.Price(
            geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
        )

        serviceEventFixture.createProductOption(
            brandToken = brand.token!!.toToken(),
            optionToken = optionToken,
            productToken = productToken,
            name = "foo",
            prices = listOf(usaPrice),
            brandCode = "SKU123",
            globalTradeItemNumber = GlobalTradeItemNumber.createOrThrow("12345670"),
            createdAt = clock.currentDateTime().plusDays(24),
            measurements = Measurements(),
        )

        assertThat(eventBus.takeEvents<ProductOptionCreationSourceEvent>()).isEmpty()

        transactor.callReplicaReadOnly { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            with(dbOption) {
                assertThat(getUntranslatedName()).isEqualTo("foo")
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(states.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(states.state).isEqualTo(Product.State.FOR_SALE)
            }

            val dbCreationSource = ProductOptionCreationSourceQueries.singleOrNullByProductOptionToken(session, optionToken)
            assertThat(dbCreationSource).isNull()
        }
    }

    @Test
    @RunJobs
    fun `able to consume ProductOptionCreationSourceEvent`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        serviceEventFixture.createProductOptionCreationSource(
            productOptionToken = optionToken,
            createdBy = Product.CreatedBy.BRAND,
            createdByUserToken = brandUser.userToken.toToken(),
            createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
            createdWithApiPartnerToken = null,
            brandToken = brand.token!!.toToken(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbCreationSource = ProductOptionCreationSourceQueries.singleOrNullByProductOptionToken(session, optionToken)!!
            with(dbCreationSource) {
                assertThat(productOptionToken).isEqualTo(optionToken)
                assertThat(createdBy!!).isEqualTo(Product.CreatedBy.BRAND)
                assertThat(createdByUserToken!!).isEqualTo(brandUser.userToken.toToken<USER>())
                assertThat(createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT)
                assertThat(createdWithApiPartnerToken).isNull()
            }
        }
    }
}
