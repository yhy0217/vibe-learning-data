package com.faire.catalogs.inventory

import com.faire.address.Country
import com.faire.api.isInstanceOf
import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.events.CatalogsBrandShippingOriginEventConsumer
import com.faire.catalogs.inventory.jobs.SyncInventoryLocationsToDefaultShippingOriginJob
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsBrandShippingOrigin
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.queries.CatalogsBrandShippingOriginQueries
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.test.inventory.InventoryUnitEntitiesTestModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.isQuantity
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.hibernate.NonUniqueResultException
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private val EVENT_CREATED_AT = DateTime("2026-01-15")
private val EARLIER_EVENT_CREATED_AT = DateTime("2026-01-01")
private val LATER_EVENT_CREATED_AT = DateTime("2026-02-01")

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class SyncInventoryLocationsToDefaultShippingOriginJobHandlerTest {
    @MiskTestModule
    private val module = syncInventoryLocationsToDefaultShippingOriginJobHandlerTestModule()

    @Inject
    private lateinit var brandReferenceFetcher: FakeBrandReferenceFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var locationOnHandFactory: DbCatalogsProductOptionLocationOnHandInventoryUnit.Factory

    @Inject
    private lateinit var consumer: CatalogsBrandShippingOriginEventConsumer

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobRunResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        jobRunResultsTracker.reset()
    }

    @Test
    fun `accepted replica writes enqueue one job per brand`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = Token.generate(),
                    isDefault = false,
                ),
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = Token.generate(),
                    managedByEnum = ShippingOriginManagedBy.FAIRE,
                ),
                brandShippingOriginEvent(
                    brandToken = otherBrandToken,
                    token = Token.generate(),
                    deletedAt = EVENT_CREATED_AT,
                ),
            ),
        )

        assertThat(jobPublisher.publishedJobs<SyncInventoryLocationsToDefaultShippingOriginJob>().map { it.brandToken })
            .containsExactlyInAnyOrder(brandToken, otherBrandToken)
    }

    @Test
    fun `retries when the catalogs brand replica does not exist`() {
        val brandToken = Token.generate<BRAND>()
        brandReferenceFetcher.brandExists = false
        jobRunResultsTracker.trackResultsFor<SyncInventoryLocationsToDefaultShippingOriginJob>()

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = Token.generate(),
            ),
        )

        jobRunResultsTracker.assertJobRunResults<SyncInventoryLocationsToDefaultShippingOriginJob>()
            .containsExactly(JobRun.retry("Catalogs brand replica does not exist yet: ${brandToken.id}"))
        assertThat(TestErrorAppender.takeLastMessage()).contains(
            "Catalogs brand replica does not exist yet: ${brandToken.id}",
        )
        transactor.callPrimaryReadOnly { session ->
            assertThat(InventoryLocationQueries.findByBrandToken(session, brandToken)).isEmpty()
        }
    }

    @Test
    fun `BRAND default origin replacement remaps the location pointer and leaves quantities`() {
        val brandToken = Token.generate<BRAND>()
        val originTokenA = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val originTokenB = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = originTokenA,
                displayName = "Main Warehouse",
            ).token
        }
        transactor.callPrimary { session ->
            locationOnHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity(10),
            )
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originTokenB,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            with(dbLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(originTokenB)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            val dbOnHand = ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken,
                )!!
            assertThat(dbOnHand.onHandUnits).isQuantity(10)
        }
    }

    @Test
    fun `BRAND default remaps the BRAND-managed location when the brand has more than one`() {
        val brandToken = Token.generate<BRAND>()
        val brandOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val newDefaultOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val brandLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = brandOriginToken,
                displayName = "Main Warehouse",
            ).token
        }
        val faireLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = faireOriginToken,
                displayName = "Faire Warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = newDefaultOriginToken,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLocation = InventoryLocationQueries.findByToken(session, brandLocationToken)
            with(dbBrandLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(newDefaultOriginToken)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            val dbFaireLocation = InventoryLocationQueries.findByToken(session, faireLocationToken)
            with(dbFaireLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(faireOriginToken)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
            }
            assertThat(InventoryLocationQueries.findByBrandToken(session, brandToken)).hasSize(2)
        }
    }

    @Test
    fun `retries when the live BRAND default already has a location`() {
        val brandToken = Token.generate<BRAND>()
        val brandOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val occupiedOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        jobRunResultsTracker.trackResultsFor<SyncInventoryLocationsToDefaultShippingOriginJob>()

        val brandLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = brandOriginToken,
                displayName = "Main Warehouse",
            ).token
        }
        val faireLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = occupiedOriginToken,
                displayName = "Faire Warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = occupiedOriginToken,
            ),
        )

        with(jobRunResultsTracker.getJobRunResults<SyncInventoryLocationsToDefaultShippingOriginJob>().single()) {
            assertThat(retry).isTrue()
            assertThat(message).isEqualTo("Inventory location already exists for $occupiedOriginToken")
            assertThat(cause).isInstanceOf<IllegalArgumentException>()
        }
        assertThat(TestErrorAppender.takeLastMessage())
            .contains("Inventory location already exists for $occupiedOriginToken")

        transactor.callPrimaryReadOnly { session ->
            val dbBrandLocation = InventoryLocationQueries.findByToken(session, brandLocationToken)
            with(dbBrandLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(brandOriginToken)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            val dbFaireLocation = InventoryLocationQueries.findByToken(session, faireLocationToken)
            with(dbFaireLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(occupiedOriginToken)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
            }
        }
    }

    @Test
    fun `retries when more than one location is BRAND-managed`() {
        val brandToken = Token.generate<BRAND>()
        val originTokenA = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val originTokenB = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val newDefaultOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        jobRunResultsTracker.trackResultsFor<SyncInventoryLocationsToDefaultShippingOriginJob>()

        val locationTokenA = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = originTokenA,
                displayName = "Warehouse A",
            ).token
        }
        val locationTokenB = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = originTokenB,
                displayName = "Warehouse B",
            ).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = newDefaultOriginToken,
            ),
        )

        with(jobRunResultsTracker.getJobRunResults<SyncInventoryLocationsToDefaultShippingOriginJob>().single()) {
            assertThat(retry).isTrue()
            assertThat(message).isEqualTo("query did not return a unique result: 2")
            assertThat(cause).isInstanceOf<NonUniqueResultException>()
        }
        assertThat(TestErrorAppender.takeLastMessage()).contains("query did not return a unique result: 2")

        transactor.callPrimaryReadOnly { session ->
            val dbLocationA = InventoryLocationQueries.findByToken(session, locationTokenA)
            with(dbLocationA) {
                assertThat(brandShippingOriginToken).isEqualTo(originTokenA)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            val dbLocationB = InventoryLocationQueries.findByToken(session, locationTokenB)
            with(dbLocationB) {
                assertThat(brandShippingOriginToken).isEqualTo(originTokenB)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `duplicate BRAND origin event is idempotent`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }
        val event = brandShippingOriginEvent(
            brandToken = brandToken,
            token = originToken,
        )

        consumeAndReconcile(event)
        consumeAndReconcile(event)

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isEqualTo(originToken)
            assertThat(dbLocation.managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            assertThat(InventoryLocationQueries.findByBrandToken(session, brandToken)).hasSize(1)
        }
    }

    @Test
    fun `FAIRE non-default origin does not change a mapped location when there is no live BRAND default`() {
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

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originToken,
                isDefault = false,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            with(dbLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `FAIRE origin does not adopt an unmapped default location`() {
        val brandToken = Token.generate<BRAND>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = faireOriginToken,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isNull()
            assertThat(dbLocation.managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            val dbFaireOriginLocation = InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
                session = session,
                brandShippingOriginToken = faireOriginToken,
            )!!
            assertThat(dbFaireOriginLocation.token).isNotEqualTo(locationToken)
            assertThat(dbFaireOriginLocation.managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
        }
    }

    @Test
    fun `FAIRE default origin creates a FAIRE-managed location next to the BRAND-managed one`() {
        val brandToken = Token.generate<BRAND>()
        val brandOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val brandLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = brandOriginToken,
            ).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = faireOriginToken,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbFaireLocation = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.FAIRE,
            )!!
            with(dbFaireLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(faireOriginToken)
                assertThat(displayName).isEqualTo("Faire")
            }
            val dbBrandLocation = InventoryLocationQueries.findByToken(session, brandLocationToken)
            with(dbBrandLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(brandOriginToken)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `FAIRE default origin creates no FAIRE-managed location when multi-location is off`() {
        val brandToken = Token.generate<BRAND>()
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false)
        transactor.callPrimary { session -> inventoryLocationService.findOrCreate(session, brandToken) }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                InventoryLocationQueries.findByBrandTokenAndManagedBy(
                    session = session,
                    brandToken = brandToken,
                    managedBy = InventoryLocationManagedBy.FAIRE,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `FAIRE default origin creates one FAIRE-managed location across repeated and re-enrollment events`() {
        val brandToken = Token.generate<BRAND>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        transactor.callPrimary { session -> inventoryLocationService.findOrCreate(session, brandToken) }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = faireOriginToken,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )
        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = faireOriginToken,
                version = 2L,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
                deletedAt = EVENT_CREATED_AT,
            ),
        )
        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = faireOriginToken,
                version = 3L,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbFaireLocations = InventoryLocationQueries.findByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.FAIRE,
            )
            assertThat(dbFaireLocations.map { it.brandShippingOriginToken }).containsExactly(faireOriginToken)
        }
    }

    @Test
    fun `FAIRE default origin does not remap an existing location`() {
        val brandToken = Token.generate<BRAND>()
        val brandOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = brandOriginToken,
                displayName = "Main Warehouse",
            ).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = faireOriginToken,
                managedByEnum = ShippingOriginManagedBy.FAIRE,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isEqualTo(brandOriginToken)
            assertThat(dbLocation.managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
        }
    }

    @Test
    fun `non-default BRAND origin does not adopt an unmapped location`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originToken,
                isDefault = false,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isNull()
            assertThat(
                InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
                    session = session,
                    brandShippingOriginToken = originToken,
                ),
            ).isNull()
        }
    }

    @Test
    fun `first BRAND origin adopts the unmapped default location`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originToken,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isEqualTo(originToken)
            assertThat(dbLocation.managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            assertThat(InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)).isNull()
        }
    }

    @Test
    fun `soft-delete of a mapped origin leaves the location mapped when there is no live BRAND default`() {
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

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originToken,
                version = 2L,
                deletedAt = EVENT_CREATED_AT,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            with(dbLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo("Main Warehouse")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `soft-delete of an origin with no location is a no-op`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originToken,
                deletedAt = EVENT_CREATED_AT,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isNull()
            assertThat(InventoryLocationQueries.findByBrandToken(session, brandToken)).hasSize(1)
        }
    }

    @Test
    fun `retries without creating a location when the brand has no BRAND-managed location`() {
        val brandToken = Token.generate<BRAND>()
        jobRunResultsTracker.trackResultsFor<SyncInventoryLocationsToDefaultShippingOriginJob>()

        consumeAndReconcile(brandShippingOriginEvent(brandToken = brandToken))

        val expectedMessage = "Expected a BRAND-managed inventory location for $brandToken"
        with(jobRunResultsTracker.getJobRunResults<SyncInventoryLocationsToDefaultShippingOriginJob>().single()) {
            assertThat(retry).isTrue()
            assertThat(message).isEqualTo(expectedMessage)
            assertThat(cause).isInstanceOf<IllegalStateException>()
        }
        assertThat(TestErrorAppender.takeLastMessage()).contains(expectedMessage)

        transactor.callPrimaryReadOnly { session ->
            assertThat(InventoryLocationQueries.findByBrandToken(session, brandToken)).isEmpty()
        }
    }

    @Test
    fun `older version for the same origin does not overwrite the replica or location`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originToken,
                version = 5L,
            ),
        )
        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                    version = 4L,
                    isDefault = false,
                    managedByEnum = ShippingOriginManagedBy.FAIRE,
                    createdAt = EARLIER_EVENT_CREATED_AT,
                ),
            ),
        )

        assertThat(jobPublisher.publishedJobs<SyncInventoryLocationsToDefaultShippingOriginJob>()).hasSize(1)
        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            with(dbLocation) {
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            }
            with(CatalogsBrandShippingOriginQueries.findByToken(session, originToken)) {
                assertThat(sourceVersion).isEqualTo(5L)
                assertThat(isDefault).isTrue()
                assertThat(managedBy).isEqualTo(ShippingOriginManagedBy.BRAND)
            }
        }
    }

    @Test
    fun `delayed older origin does not remap the location off the newer BRAND default`() {
        val brandToken = Token.generate<BRAND>()
        val originTokenA = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val originTokenB = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originTokenB,
                    createdAt = LATER_EVENT_CREATED_AT,
                ),
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originTokenA,
                    createdAt = EARLIER_EVENT_CREATED_AT,
                ),
            ),
        )
        jobPublisher.processJobsOfType<SyncInventoryLocationsToDefaultShippingOriginJob>()

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isEqualTo(originTokenB)
            with(CatalogsBrandShippingOriginQueries.findByToken(session, originTokenA)) {
                assertThat(isDefault).isTrue()
                assertThat(sourceCreatedAt).isEqualTo(EARLIER_EVENT_CREATED_AT)
            }
            with(CatalogsBrandShippingOriginQueries.findByToken(session, originTokenB)) {
                assertThat(isDefault).isTrue()
                assertThat(sourceCreatedAt).isEqualTo(LATER_EVENT_CREATED_AT)
            }
        }
    }

    @Test
    fun `delayed older origin after the newer default is already applied keeps the location`() {
        val brandToken = Token.generate<BRAND>()
        val originTokenA = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val originTokenB = Token.generate<BRAND_SHIPPING_ORIGIN>()

        val locationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originTokenB,
                createdAt = LATER_EVENT_CREATED_AT,
            ),
        )
        consumeAndReconcile(
            brandShippingOriginEvent(
                brandToken = brandToken,
                token = originTokenA,
                createdAt = EARLIER_EVENT_CREATED_AT,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbLocation = InventoryLocationQueries.findByToken(session, locationToken)
            assertThat(dbLocation.brandShippingOriginToken).isEqualTo(originTokenB)
        }
    }

    private fun consumeAndReconcile(event: BrandShippingOriginEvent) {
        consumer.consumeBatch(listOf(event))
        jobPublisher.processJobsOfType<SyncInventoryLocationsToDefaultShippingOriginJob>()
    }
}

private fun brandShippingOriginEvent(
    brandToken: Token<BRAND>,
    token: Token<BRAND_SHIPPING_ORIGIN> = Token.generate(),
    version: Long = 1L,
    isDefault: Boolean = true,
    managedByEnum: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
    deletedAt: DateTime? = null,
    createdAt: DateTime = EVENT_CREATED_AT,
): BrandShippingOriginEvent {
    return BrandShippingOriginEvent(
        token = token,
        version = version,
        brandToken = brandToken,
        isDefault = isDefault,
        managedByEnum = managedByEnum,
        shipFromCountry = Country.USA,
        deletedAt = deletedAt,
        createdAt = createdAt,
    )
}

private fun syncInventoryLocationsToDefaultShippingOriginJobHandlerTestModule(): KAbstractModule {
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
            install(InventoryQuantityAdaptersModule)
            install(SyncInventoryLocationsToDefaultShippingOriginJobModule)
            install(InventoryUnitEntitiesTestModule)
            install(EntitiesModule(DbCatalogsBrandShippingOrigin::class))
            bind<BrandReferenceFetcher>().to<FakeBrandReferenceFetcher>()
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
