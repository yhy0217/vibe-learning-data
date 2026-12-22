package com.faire.catalogs.inventory

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isInstanceOf
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import javax.persistence.PersistenceException

private const val CATALOGS_APP_NAME = "catalogs"

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class DbInventoryLocationTest {
    @MiskTestModule
    private val module = dbInventoryLocationTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbInventoryLocation.Factory

    @Test
    fun `persists and loads inventory location by token`() {
        val brandToken = Token.generate<BRAND>()
        val brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = brandShippingOriginToken,
                displayName = "Main Warehouse",
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = InventoryLocationQueries.findByToken(session, locationToken)
            with(loaded) {
                assertThat(token).isEqualTo(locationToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.brandShippingOriginToken).isEqualTo(brandShippingOriginToken)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `findByBrandToken returns locations for brand`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Location 1",
            )
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Location 2",
            )
            factory.create(
                session = session,
                brandToken = otherBrandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Other Brand Location",
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val locations = InventoryLocationQueries.findByBrandToken(session, brandToken)
            assertThat(locations).hasSize(2)
            assertThat(locations.map { it.displayName }).containsExactlyInAnyOrder("Location 1", "Location 2")
        }
    }

    @Test
    fun `persists Faire-managed location and filters by managedBy`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Brand Warehouse",
            )
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Faire Warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
            factory.create(
                session = session,
                brandToken = otherBrandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Other Faire Warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val faireLocations = InventoryLocationQueries.findByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
            assertThat(faireLocations).hasSize(1)
            assertThat(faireLocations.single().displayName).isEqualTo("Faire Warehouse")

            val brandLocations = InventoryLocationQueries.findByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.BRAND,
            )
            assertThat(brandLocations).hasSize(1)
            assertThat(brandLocations.single().displayName).isEqualTo("Brand Warehouse")
        }
    }

    @Test
    fun `singleOrNullByBrandShippingOriginToken returns matching location`() {
        val brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = Token.generate(),
                brandShippingOriginToken = brandShippingOriginToken,
                displayName = "Origin Location",
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
                session = session,
                brandShippingOriginToken = brandShippingOriginToken,
            )!!
            assertThat(loaded.displayName).isEqualTo("Origin Location")
            assertThat(
                InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
                    session = session,
                    brandShippingOriginToken = Token.generate(),
                ),
            ).isNull()
        }
    }

    @Test
    fun `duplicate brand_shipping_origin_token violates unique constraint`() {
        val brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = Token.generate(),
                brandShippingOriginToken = brandShippingOriginToken,
                displayName = "First",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    brandToken = Token.generate(),
                    brandShippingOriginToken = brandShippingOriginToken,
                    displayName = "Duplicate",
                )
            }
        }
            .isInstanceOf<PersistenceException>()
            .hasCauseInstanceOf<ConstraintViolationException>()
    }

    @Test
    fun `second unmapped location for the same brand violates unique constraint`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                displayName = "Default",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(
                    session = session,
                    brandToken = brandToken,
                    displayName = "Another Default",
                )
            }
        }
            .isInstanceOf<PersistenceException>()
            .hasCauseInstanceOf<ConstraintViolationException>()
    }

    @Test
    fun `origin-backed locations do not collide on unmapped uniqueness`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Brand Warehouse",
            )
            factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Faire Warehouse",
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(InventoryLocationQueries.findByBrandToken(session, brandToken)).hasSize(2)
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)).isNull()
        }
    }

    @Test
    fun `getEvent includes location fields and a null origin`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        transactor.callPrimary { session ->
            val mapped = factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = originToken,
                displayName = "Main Warehouse",
            )
            with(mapped.getEvent(FakeWireAdapter)) {
                assertThat(token).isEqualTo(mapped.token)
                assertThat(version).isEqualTo(mapped.version)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
                assertThat(shardingKey()).isEqualTo(brandToken.id)
            }

            val unmapped = factory.create(
                session = session,
                brandToken = Token.generate(),
                displayName = "Default",
            )
            assertThat(unmapped.getEvent(FakeWireAdapter).brandShippingOriginToken).isNull()

            val faireManaged = factory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Faire warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
            assertThat(faireManaged.getEvent(FakeWireAdapter).managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
        }
    }
}

private fun dbInventoryLocationTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(EntitiesModule(DbInventoryLocation::class))
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
