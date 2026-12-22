package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductGeoRestriction
import com.faire.catalogs.products.updateProductGeoRestriction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Brand
import com.faire.proto.data.StateOrProvince
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductGeoRestrictionEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var product: ProductEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token!!.toToken()
        productToken = Token.generate()
        product = serviceEventFixture.createProduct(brandToken, productToken = productToken)
    }

    @Test
    fun `replicates product geo restrictions`() {
        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRestrictions = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
            }.list()

            assertThat(dbRestrictions).hasSize(2)

            val canRestriction = dbRestrictions.single { it.country == Country.CAN }
            with(canRestriction) {
                assertThat(stateOrProvince).isNull()
                assertThat(isActive).isTrue()
            }

            val usaRestriction = dbRestrictions.single { it.country == Country.USA }
            with(usaRestriction) {
                assertThat(stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(isActive).isTrue()
            }
        }
    }

    @Test
    fun `updates product geo restrictions`() {
        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRestriction = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
            }.uniqueResult()!!

            with(dbRestriction) {
                assertThat(country).isEqualTo(Country.CAN)
                assertThat(isActive).isTrue()
            }
        }

        // Deactivate the CAN restriction and add a USA restriction
        serviceEventFixture.updateProductGeoRestriction(
            productToken = productToken,
            country = Country.CAN,
        ) { event ->
            event.copy(isActive = false)
        }

        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.USA,
        )

        transactor.callReplicaReadOnly { session ->
            val dbActiveRestriction = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.isActive, true)
            }.uniqueResult()!!

            with(dbActiveRestriction) {
                assertThat(country).isEqualTo(Country.USA)
                assertThat(isActive).isTrue()
            }

            val dbInactiveRestriction = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.uniqueResult()!!

            assertThat(dbInactiveRestriction.isActive).isFalse()
        }
    }

    @Test
    fun `reactivates product geo restrictions`() {
        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRestriction = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.uniqueResult()!!

            assertThat(dbRestriction.isActive).isTrue()
        }

        serviceEventFixture.updateProductGeoRestriction(
            productToken = productToken,
            country = Country.CAN,
        ) { event ->
            event.copy(isActive = false)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRestriction = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.uniqueResult()!!

            assertThat(dbRestriction.isActive).isFalse()
        }

        // Re-add the same restriction - should reactivate, not create duplicate
        serviceEventFixture.updateProductGeoRestriction(
            productToken = productToken,
            country = Country.CAN,
        ) { event ->
            event.copy(isActive = true)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRestrictions = session.createYawnCriteria(DbBackendProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.list()

            assertThat(dbRestrictions.single().isActive).isTrue()
        }
    }
}
