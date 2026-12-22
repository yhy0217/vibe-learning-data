package com.faire.catalogs.persistence.geo_restrictions

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.geo_restrictions.entities.DbProductGeoRestriction
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope.COUNTRY
import com.faire.proto.products.ProductGeoRestrictionScope.STATE_OR_PROVINCE
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
internal class DbProductGeoRestrictionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbProductGeoRestriction.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        productToken = Token.generate<PRODUCT>()
        brandToken = Token.generate<BRAND>()
        eventBus.clearEvents<ProductGeoRestrictionEvent>()
    }

    @Test
    fun `creates country-level restriction with correct scope`() {
        val restrictionId = transactor.callPrimary { session ->
            val dbRestriction = factory.createForCountry(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = Country.USA,
                isActive = true,
            )
            dbRestriction.id
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRestriction = session.load<DbProductGeoRestriction>(restrictionId)
            assertThat(dbRestriction).isNotNull()
            with(dbRestriction) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(country).isEqualTo(Country.USA)
                assertThat(stateOrProvince).isNull()
                assertThat(isActive).isTrue()
                assertThat(restrictionScope).isEqualTo(COUNTRY)
            }
        }
    }

    @Test
    fun `creates state-level restriction with correct scope`() {
        val restrictionId = transactor.callPrimary { session ->
            val dbRestriction = factory.createForStateOrProvince(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_CA,
                isActive = true,
            )
            dbRestriction.id
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRestriction = session.load<DbProductGeoRestriction>(restrictionId)
            assertThat(dbRestriction).isNotNull()
            with(dbRestriction) {
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(country).isEqualTo(Country.USA)
                assertThat(stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
                assertThat(isActive).isTrue()
                assertThat(restrictionScope).isEqualTo(STATE_OR_PROVINCE)
            }
        }
    }

    @Test
    fun `updates active status correctly`() {
        val restrictionId = transactor.callPrimary { session ->
            val dbRestriction = factory.createForCountry(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = Country.CAN,
                isActive = true,
            )
            dbRestriction.id
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRestriction = session.load<DbProductGeoRestriction>(restrictionId)
            assertThat(dbRestriction).isNotNull()
            assertThat(dbRestriction.isActive).isTrue()
        }

        transactor.callPrimary { session ->
            val dbRestriction = session.load<DbProductGeoRestriction>(restrictionId)
            assertThat(dbRestriction).isNotNull()
            dbRestriction.updateIsActive(false)
            session.update(dbRestriction)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRestriction = session.load<DbProductGeoRestriction>(restrictionId)
            assertThat(dbRestriction).isNotNull()
            assertThat(dbRestriction.isActive).isFalse()
        }
    }

    @Test
    @RunJobs
    fun `emits event when country-level restriction is created`() {
        transactor.callPrimary { session ->
            factory.createForCountry(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = Country.USA,
                isActive = true,
            )
        }

        val publishedEvents = eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()
        assertThat(publishedEvents).hasSize(1)

        val event = publishedEvents.single()
        with(event) {
            assertThat(productToken).isEqualTo(this@DbProductGeoRestrictionTest.productToken)
            assertThat(brandToken).isEqualTo(this@DbProductGeoRestrictionTest.brandToken)
            assertThat(country).isEqualTo(Country.USA)
            assertThat(stateOrProvince).isNull()
            assertThat(restrictionScope).isEqualTo(COUNTRY)
            assertThat(isActive).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `emits event when state-level restriction is created`() {
        transactor.callPrimary { session ->
            factory.createForStateOrProvince(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = Country.USA,
                stateOrProvince = StateOrProvince.USA_CA,
                isActive = true,
            )
        }

        val publishedEvents = eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()
        assertThat(publishedEvents).hasSize(1)

        val event = publishedEvents.single()
        with(event) {
            assertThat(productToken).isEqualTo(this@DbProductGeoRestrictionTest.productToken)
            assertThat(brandToken).isEqualTo(this@DbProductGeoRestrictionTest.brandToken)
            assertThat(country).isEqualTo(Country.USA)
            assertThat(stateOrProvince).isEqualTo(StateOrProvince.USA_CA)
            assertThat(restrictionScope).isEqualTo(STATE_OR_PROVINCE)
            assertThat(isActive).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `emits event when restriction is updated`() {
        val restrictionId = transactor.callPrimary { session ->
            factory.createForCountry(
                session = session,
                productToken = productToken,
                brandToken = brandToken,
                country = Country.CAN,
                isActive = true,
            ).id
        }

        eventBus.clearEvents<ProductGeoRestrictionEvent>()

        transactor.callPrimary { session ->
            val dbRestriction = session.load<DbProductGeoRestriction>(restrictionId)
            dbRestriction.updateIsActive(false)
            session.update(dbRestriction)
        }

        val publishedEvents = eventBus.listPublishedEvents<ProductGeoRestrictionEvent>()
        assertThat(publishedEvents).hasSize(1)

        val event = publishedEvents.single()
        with(event) {
            assertThat(productToken).isEqualTo(this@DbProductGeoRestrictionTest.productToken)
            assertThat(brandToken).isEqualTo(this@DbProductGeoRestrictionTest.brandToken)
            assertThat(country).isEqualTo(Country.CAN)
            assertThat(stateOrProvince).isNull()
            assertThat(restrictionScope).isEqualTo(COUNTRY)
            assertThat(isActive).isFalse()
            assertThat(version).isGreaterThan(0)
        }
    }
}
