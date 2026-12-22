package com.faire.catalogs.products

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.products.service.ProductOrderabilityCalculator
import com.faire.catalogs.products.validation.service.ValidatedProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.ImageUpdater
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.product.BrandProductOptionUpdate
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private fun productOrderabilityCalculatorTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            // Only the one consumer ServiceEventFixture.createBrand needs, rather than the whole
            // CatalogsProductsPersistenceEventsModule (which also registers unrelated consumers with
            // their own missing bindings, e.g. CatalogsCurrencyConversionRateEventConsumer).
            install(
                SingleEventConsumerModule.create<ExposedReplicatedEntityEventConsumer<DbCatalogBrand, BrandEvent>>(
                    productArea = ProductArea.BRAND_ONBOARDING,
                ),
            )

            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }
}

private object NoopImageUpdater : ImageUpdater {
    override fun updateInSession(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        images: List<Image>,
        ownerUserToken: Token<USER>?,
    ) = Unit

    override fun setTags(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tags: Set<String>,
    ) = Unit

    override fun removeTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) = Unit

    override fun setType(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        type: Image.Type?,
    ) = Unit

    override fun addTag(
        session: WriteSession,
        dbImageEntity: DbImageEntity,
        tag: String,
    ) = Unit
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ProductOrderabilityCalculatorTest {
    @MiskTestModule
    private val module = productOrderabilityCalculatorTestModule()

    @Inject
    private lateinit var dbProductVariationMapFactory: DbCatalogProductVariationMap.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbProductOptionFactory: DbCatalogProductOption.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var productOrderabilityCalculator: ProductOrderabilityCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `maybeRecomputeProductOrderabilityFields sets product preorderable from a single published preorder option`() {
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("FD-289822") {
            transactor.callPrimary { session ->
                val dbProduct = seedSingleOptionProduct(session)
                val dbOption = dbProduct.getNonDeletedOptions().single()
                dbOption.states.lifecycleState = PUBLISHED
                dbOption.orderability.orderabilityType = PREORDER
                dbOption.orderability.expectedShipDate = clock.currentDateTime().plusDays(30)
                dbOption.orderability.expectedShipWindowDays = 5
                session.update(dbOption)

                assertThat(dbProduct.orderability.isPreorderable).isFalse()

                productOrderabilityCalculator.maybeRecomputeProductOrderabilityFields(session, dbProduct)

                assertThat(dbProduct.orderability.isPreorderable).isTrue()
                assertThat(dbProduct.orderability.expectedShipDate).isNotNull()
            }
        }
    }

    private fun seedSingleOptionProduct(session: WriteSession): DbCatalogProduct {
        val brandEvent = serviceEventFixture.createBrand()
        val dbBrand = BrandQueries.findByToken(session, brandEvent.token)

        val productToken = Token.generate<PRODUCT>()
        val dbVariationMap = dbProductVariationMapFactory.create(
            session = session,
            productToken = productToken,
            brandToken = dbBrand.token,
            variationMap = ValidatedProductVariationMap(entries = listOf()),
            localeKey = ENGLISH,
        )

        val dbProduct = DbCatalogProduct(
            token = productToken,
            brand = dbBrand,
            name = "Test Product",
            idempotenceToken = null,
            dbProductVariationMap = dbVariationMap,
        )
        session.save(dbProduct)

        val dbProductOption = dbProductOptionFactory.create(
            session = session,
            dbProduct = dbProduct,
            productOption = BrandProductOptionUpdate(brandCode = "SKU-1"),
        )
        dbProduct.addOption(dbProductOption)
        session.update(dbProduct)

        return dbProduct
    }
}
