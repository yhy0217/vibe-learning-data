package com.faire.catalogs.inventory

import com.faire.address.Country
import com.faire.catalogs.inventory.events.CatalogsBrandShippingOriginEventConsumer
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsBrandShippingOrigin
import com.faire.catalogs.inventory.persistence.queries.CatalogsBrandShippingOriginQueries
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
import com.faire.persistence.ReadSession
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

private val EVENT_CREATED_AT = DateTime("2026-01-15")
private val EARLIER_EVENT_CREATED_AT = DateTime("2026-01-01")

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsBrandShippingOriginEventConsumerTest {
    @MiskTestModule
    private val module = catalogsBrandShippingOriginEventConsumerTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var consumer: CatalogsBrandShippingOriginEventConsumer

    @Test
    fun `persists a BRAND default origin including sourceCreatedAt`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertReplica(
                session = session,
                token = originToken,
                brandToken = brandToken,
                sourceVersion = 1L,
                sourceCreatedAt = EVENT_CREATED_AT,
            )
        }
    }

    @Test
    fun `persists a non-default origin`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                    isDefault = false,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertReplica(
                session = session,
                token = originToken,
                brandToken = brandToken,
                sourceVersion = 1L,
                isDefault = false,
            )
        }
    }

    @Test
    fun `persists a FAIRE-managed origin`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                    managedBy = ShippingOriginManagedBy.FAIRE,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertReplica(
                session = session,
                token = originToken,
                brandToken = brandToken,
                sourceVersion = 1L,
                managedBy = ShippingOriginManagedBy.FAIRE,
            )
        }
    }

    @Test
    fun `persists a soft-deleted origin`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                    deletedAt = EVENT_CREATED_AT,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertReplica(
                session = session,
                token = originToken,
                brandToken = brandToken,
                sourceVersion = 1L,
                deletedAt = EVENT_CREATED_AT,
            )
        }
    }

    @Test
    fun `duplicate origin event is idempotent`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val event = brandShippingOriginEvent(
            brandToken = brandToken,
            token = originToken,
        )

        consumer.consumeBatch(listOf(event))
        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertReplica(
                session = session,
                token = originToken,
                brandToken = brandToken,
                sourceVersion = 1L,
            )
        }
    }

    @Test
    fun `older version for the same origin does not overwrite the replica`() {
        val brandToken = Token.generate<BRAND>()
        val originToken = Token.generate<BRAND_SHIPPING_ORIGIN>()

        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                    version = 5L,
                ),
            ),
        )
        consumer.consumeBatch(
            listOf(
                brandShippingOriginEvent(
                    brandToken = brandToken,
                    token = originToken,
                    version = 4L,
                    isDefault = false,
                    managedBy = ShippingOriginManagedBy.FAIRE,
                    createdAt = EARLIER_EVENT_CREATED_AT,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertReplica(
                session = session,
                token = originToken,
                brandToken = brandToken,
                sourceVersion = 5L,
                sourceCreatedAt = EVENT_CREATED_AT,
            )
        }
    }
}

private fun assertReplica(
    session: ReadSession,
    token: Token<BRAND_SHIPPING_ORIGIN>,
    brandToken: Token<BRAND>,
    sourceVersion: Long,
    isDefault: Boolean = true,
    managedBy: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
    deletedAt: DateTime? = null,
    sourceCreatedAt: DateTime = EVENT_CREATED_AT,
) {
    with(CatalogsBrandShippingOriginQueries.findByToken(session, token)) {
        assertThat(this.brandToken).isEqualTo(brandToken)
        assertThat(this.sourceVersion).isEqualTo(sourceVersion)
        assertThat(this.isDefault).isEqualTo(isDefault)
        assertThat(this.managedBy).isEqualTo(managedBy)
        assertThat(this.deletedAt).isEqualTo(deletedAt)
        assertThat(this.sourceCreatedAt).isEqualTo(sourceCreatedAt)
    }
}

private fun brandShippingOriginEvent(
    brandToken: Token<BRAND>,
    token: Token<BRAND_SHIPPING_ORIGIN> = Token.generate(),
    version: Long = 1L,
    isDefault: Boolean = true,
    managedBy: ShippingOriginManagedBy = ShippingOriginManagedBy.BRAND,
    deletedAt: DateTime? = null,
    createdAt: DateTime = EVENT_CREATED_AT,
): BrandShippingOriginEvent {
    return BrandShippingOriginEvent(
        token = token,
        version = version,
        brandToken = brandToken,
        isDefault = isDefault,
        managedByEnum = managedBy,
        shipFromCountry = Country.USA,
        deletedAt = deletedAt,
        createdAt = createdAt,
    )
}

private fun catalogsBrandShippingOriginEventConsumerTestModule(): KAbstractModule {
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
            install(EntitiesModule(DbCatalogsBrandShippingOrigin::class))
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
