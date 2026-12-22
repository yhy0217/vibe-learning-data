package com.faire.layout.replication

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.BrandShippingOriginQueries
import com.faire.layout.persistence.DbBrandShippingOriginTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandShippingOriginEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncs all fields from the event onto the replica`() {
        val brand = testSetupHelper.createBrand()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val createdAt = DateTime("2024-01-15")

        publishOrigin(
            brandToken = brand.token,
            token = originToken,
            isDefault = true,
            managedBy = ShippingOriginManagedBy.BRAND,
            shipFromCountry = Country.CAN,
            createdAt = createdAt,
        )

        transactor.callPrimaryReadOnly { session ->
            with(
                session.createYawnCriteria(DbBrandShippingOriginTable) { origins ->
                    addEq(origins.token, originToken)
                }.uniqueResult()!!,
            ) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(isDefault).isTrue()
                assertThat(managedBy).isEqualTo(ShippingOriginManagedBy.BRAND)
                assertThat(shipFromCountry).isEqualTo(Country.CAN)
                assertThat(deletedAt).isNull()
                assertThat(sourceCreatedAt).isEqualTo(createdAt)
            }
        }
    }

    @Test
    fun `a later event with deletedAt soft-deletes the origin`() {
        val brand = testSetupHelper.createBrand()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val created = publishOrigin(
            brandToken = brand.token,
            token = originToken,
        )
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandShippingOriginQueries.getDefaultShippingOriginForBrand(session, brand.token),
            ).isNotNull()
        }

        eventBus.simulatePublish(
            created.copy(
                version = created.version + 1,
                deletedAt = clock.currentDateTime(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val deleted = session.createYawnCriteria(DbBrandShippingOriginTable) { origins ->
                addEq(origins.token, originToken)
            }.uniqueResult()!!
            assertThat(deleted.deletedAt).isNotNull()
            assertThat(
                BrandShippingOriginQueries.getDefaultShippingOriginForBrand(session, brand.token),
            ).isNull()
        }
    }

    @Test
    fun `the default lookup returns null when sole default does not match preferred managedBy`() {
        val brand = testSetupHelper.createBrand()

        publishOrigin(
            brandToken = brand.token,
            isDefault = true,
            managedBy = ShippingOriginManagedBy.FAIRE,
            shipFromCountry = Country.USA,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                BrandShippingOriginQueries.getDefaultShippingOriginForBrand(session, brand.token),
            ).isNull()
        }
    }

    @Test
    fun `the default lookup prefers brand-managed origins over faire-managed ones`() {
        val brand = testSetupHelper.createBrand()

        publishOrigin(
            brandToken = brand.token,
            isDefault = true,
            managedBy = ShippingOriginManagedBy.FAIRE,
            shipFromCountry = Country.USA,
        )
        publishOrigin(
            brandToken = brand.token,
            isDefault = true,
            managedBy = ShippingOriginManagedBy.BRAND,
            shipFromCountry = Country.CAN,
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandShippingOriginQueries.getDefaultShippingOriginForBrand(session, brand.token)!!) {
                assertThat(managedBy).isEqualTo(ShippingOriginManagedBy.BRAND)
                assertThat(shipFromCountry).isEqualTo(Country.CAN)
            }
        }
    }

    @Test
    fun `the default lookup returns the most recently created brand-managed origin`() {
        val brand = testSetupHelper.createBrand()
        val newestToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        publishOrigin(
            brandToken = brand.token,
            shipFromCountry = Country.USA,
            createdAt = DateTime("2024-01-01"),
        )
        publishOrigin(
            brandToken = brand.token,
            token = newestToken,
            shipFromCountry = Country.CAN,
            createdAt = DateTime("2024-06-01"),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandShippingOriginQueries.getDefaultShippingOriginForBrand(session, brand.token)!!) {
                assertThat(token).isEqualTo(newestToken)
                assertThat(shipFromCountry).isEqualTo(Country.CAN)
            }
        }
    }

    private fun publishOrigin(
        brandToken: Token<BRAND>,
        token: Token<BRAND_SHIPPING_ORIGIN> = Token.generate(),
        version: Long = 0,
        isDefault: Boolean = true,
        managedBy: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
        shipFromCountry: Country = Country.USA,
        deletedAt: DateTime? = null,
        createdAt: DateTime = clock.currentDateTime(),
    ): BrandShippingOriginEvent {
        val event = BrandShippingOriginEvent(
            token = token,
            version = version,
            brandToken = brandToken,
            isDefault = isDefault,
            managedByEnum = managedBy,
            shipFromCountry = shipFromCountry,
            deletedAt = deletedAt,
            createdAt = createdAt,
        )
        eventBus.simulatePublish(event)
        return event
    }
}
