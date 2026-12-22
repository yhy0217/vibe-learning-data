package com.faire.layout.replication

import com.faire.address.Country
import com.faire.catalogs.products.createProductGeoRestriction
import com.faire.catalogs.products.updateProductGeoRestriction
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductGeoRestrictionTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.StateOrProvince
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class ProductGeoRestrictionEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `replicates product geo restrictions`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(token = brandToken)
        testSetupHelper.createProductForBrand(
            productToken = productToken,
            brandToken = brand.token,
            name = "Test Product",
        )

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
            val dbRestrictions = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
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
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(token = brandToken)
        testSetupHelper.createProductForBrand(
            productToken = productToken,
            brandToken = brand.token,
            name = "Test Product",
        )

        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRestriction = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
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
            val dbActiveRestriction = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.isActive, true)
            }.uniqueResult()!!

            with(dbActiveRestriction) {
                assertThat(country).isEqualTo(Country.USA)
                assertThat(isActive).isTrue()
            }

            // Verify the old restriction was deactivated
            val dbInactiveRestriction = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.uniqueResult()!!
            assertThat(dbInactiveRestriction.isActive).isFalse()
        }
    }

    @Test
    fun `reactivates product geo restrictions`() {
        val productToken = Token.generate<PRODUCT>()
        val brandToken = Token.generate<BRAND>()
        val brand = testSetupHelper.createBrand(token = brandToken)
        testSetupHelper.createProductForBrand(
            productToken = productToken,
            brandToken = brand.token,
            name = "Test Product",
        )

        serviceEventFixture.createProductGeoRestriction(
            productToken = productToken,
            brandToken = brandToken,
            country = Country.CAN,
        )

        transactor.callReplicaReadOnly { session ->
            val dbRestriction = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.uniqueResult()!!
            assertThat(dbRestriction.isActive).isTrue()
        }

        // Deactivate the restriction
        serviceEventFixture.updateProductGeoRestriction(
            productToken = productToken,
            country = Country.CAN,
        ) { event ->
            event.copy(isActive = false)
        }

        transactor.callReplicaReadOnly { session ->
            val dbRestriction = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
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
            val dbRestrictions = session.createYawnCriteria(DbProductGeoRestrictionTable) { r ->
                addEq(r.productToken, productToken)
                addEq(r.country, Country.CAN)
            }.list()

            // Verify the restriction was reactivated
            assertThat(dbRestrictions.single().isActive).isTrue()
        }
    }
}
