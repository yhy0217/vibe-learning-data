package com.faire.catalogs.inventory

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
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
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"
private const val UNMAPPED_DISPLAY_NAME = "brand"

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryLocationServiceTest {
    @MiskTestModule
    private val module = inventoryLocationServiceTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Test
    fun `findOrCreate creates an unmapped location once per brand`() {
        val brandToken = Token.generate<BRAND>()

        val firstToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }
        val secondToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        assertThat(secondToken).isEqualTo(firstToken)

        transactor.callPrimaryReadOnly { session ->
            val loaded = InventoryLocationQueries.findByToken(session, firstToken)
            with(loaded) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(brandShippingOriginToken).isNull()
                assertThat(displayName).isEqualTo(UNMAPPED_DISPLAY_NAME)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)!!.token)
                .isEqualTo(firstToken)
        }
    }

    @Test
    fun `each brand can have its own unmapped location`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken)
            inventoryLocationService.findOrCreate(session, otherBrandToken)
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)).isNotNull()
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, otherBrandToken)).isNotNull()
        }
    }

    @Test
    fun `findOrCreate fails when the brand already has a location`() {
        val brandToken = Token.generate<BRAND>()

        transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Main Warehouse",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                inventoryLocationService.findOrCreate(session, brandToken)
            }
        }
            .isIllegalArgumentException(
                "Inventory locations already exist for $brandToken",
            )
    }

    @Test
    fun `remapBrandShippingOrigin points the location at the default origin`() {
        val brandToken = Token.generate<BRAND>()
        val extraOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val defaultOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = extraOriginToken,
                displayName = "Extra Warehouse",
            ).token
        }

        transactor.callPrimary { session ->
            val remapped = inventoryLocationService.remapBrandShippingOrigin(
                session = session,
                brandToken = brandToken,
                fromBrandShippingOriginToken = extraOriginToken,
                toBrandShippingOriginToken = defaultOriginToken,
            )!!
            with(remapped) {
                assertThat(token).isEqualTo(locationToken)
                assertThat(this.brandShippingOriginToken).isEqualTo(defaultOriginToken)
                assertThat(displayName).isEqualTo("Extra Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = InventoryLocationQueries.findByToken(session, locationToken)
            with(loaded) {
                assertThat(this.brandShippingOriginToken).isEqualTo(defaultOriginToken)
                assertThat(displayName).isEqualTo("Extra Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)).isNull()
        }
    }

    @Test
    fun `remapBrandShippingOrigin returns the location unchanged when the origin token is unchanged`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = originToken,
                displayName = "Main Warehouse",
            ).token
        }

        transactor.callPrimary { session ->
            val remapped = inventoryLocationService.remapBrandShippingOrigin(
                session = session,
                brandToken = brandToken,
                fromBrandShippingOriginToken = originToken,
                toBrandShippingOriginToken = originToken,
            )!!
            with(remapped) {
                assertThat(token).isEqualTo(locationToken)
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `remapBrandShippingOrigin does not remap onto an origin that already has a location`() {
        val brandToken = Token.generate<BRAND>()
        val defaultOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val extraOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = defaultOriginToken,
                displayName = "Main Warehouse",
            )
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = extraOriginToken,
                displayName = "Extra Warehouse",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                inventoryLocationService.remapBrandShippingOrigin(
                    session = session,
                    brandToken = brandToken,
                    fromBrandShippingOriginToken = extraOriginToken,
                    toBrandShippingOriginToken = defaultOriginToken,
                )
            }
        }
            .isIllegalArgumentException(
                "Inventory location already exists for $defaultOriginToken",
            )
    }

    @Test
    fun `remapBrandShippingOrigin maps an unmapped location onto the origin`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        transactor.callPrimary { session ->
            val remapped = inventoryLocationService.remapBrandShippingOrigin(
                session = session,
                brandToken = brandToken,
                fromBrandShippingOriginToken = null,
                toBrandShippingOriginToken = originToken,
            )!!
            with(remapped) {
                assertThat(token).isEqualTo(locationToken)
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo(UNMAPPED_DISPLAY_NAME)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val loaded = InventoryLocationQueries.findByToken(session, locationToken)
            with(loaded) {
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo(UNMAPPED_DISPLAY_NAME)
            }
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)).isNull()
        }
    }

    @Test
    fun `remapBrandShippingOrigin does not map an unmapped location onto an origin that already has a location`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = originToken,
                displayName = "Main Warehouse",
            )
            inventoryLocationService.findOrCreate(session, otherBrandToken)
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                inventoryLocationService.remapBrandShippingOrigin(
                    session = session,
                    brandToken = otherBrandToken,
                    fromBrandShippingOriginToken = null,
                    toBrandShippingOriginToken = originToken,
                )
            }
        }
            .isIllegalArgumentException(
                "Inventory location already exists for $originToken",
            )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, otherBrandToken),
            ).isNotNull()
            assertThat(
                InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
                    session = session,
                    brandShippingOriginToken = originToken,
                )!!.brandToken,
            ).isEqualTo(brandToken)
        }
    }

    @Test
    fun `remapBrandShippingOrigin does not remap another brand's location`() {
        val otherBrandToken = Token.generate<BRAND>()
        val brandToken = Token.generate<BRAND>()
        val extraOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val defaultOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = otherBrandToken,
                brandShippingOriginToken = extraOriginToken,
                displayName = "Other Warehouse",
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                inventoryLocationService.remapBrandShippingOrigin(
                    session = session,
                    brandToken = brandToken,
                    fromBrandShippingOriginToken = extraOriginToken,
                    toBrandShippingOriginToken = defaultOriginToken,
                )
            }
        }
            .isIllegalArgumentException(
                "Inventory location for $extraOriginToken belongs to $otherBrandToken",
            )
    }
}

private fun inventoryLocationServiceTestModule(): KAbstractModule {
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
