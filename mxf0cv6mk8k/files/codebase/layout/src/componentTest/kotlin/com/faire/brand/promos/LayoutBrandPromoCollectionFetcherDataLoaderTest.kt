package com.faire.brand.promos

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.core.event.TestEventBus
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.layout.LayoutAppConfig
import com.faire.layout.LayoutEntitiesModule
import com.faire.layout.LayoutIndexSuppressionsTestModule
import com.faire.layout.LayoutWireCacheModule
import com.faire.layout.migrating.LayoutServiceConstants.LAYOUT_APP_NAME
import com.faire.layout.persistence.DbBrand
import com.faire.layout.replication.BrandPromoCollectionEventConsumer
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.ActionScopedSqlObservabilityModule
import com.faire.persistence.QueryCountAtomicInteger
import com.faire.persistence.TestCockroachDbModule
import com.faire.proto.data.BrandPromoCollection
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import wisp.deployment.TESTING
import java.time.Duration

private val PROMO_COLLECTION by ServiceEventFixture.eventIdentifier<Token<BRAND_PROMO_COLLECTION>, BrandPromoCollectionEvent>()

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutBrandPromoCollectionFetcherDataLoaderTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<LayoutAppConfig>(LAYOUT_APP_NAME, TESTING)
            install(ConfigModule.create(LAYOUT_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = LAYOUT_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installEndpointImpressionRecorder = false,
                    useRealJobLocker = false,
                ),
            )
            install(TestCockroachDbModule(LAYOUT_APP_NAME))
            install(LayoutEntitiesModule)
            install(LayoutIndexSuppressionsTestModule)
            install(LayoutWireCacheModule)
            install(ServiceEventFixtureModule)
            install(ActionScopedSqlObservabilityModule())
            bind<ProductBrandPromoCollectionLookupTable>().to<RealProductBrandPromoCollectionLookupTable>()
            bind<ProductBrandPromoCollectionLookupTable.DataLoader>()
                .to<LayoutProductBrandPromoCollectionLookupTableDataLoader>()
            install(BatchEventConsumerModule.create<BrandPromoCollectionEventConsumer>())
            install(
                BatchEventConsumerModule.create<
                    BatchReplicatedExposedEntityEventConsumer<DbBrand, BrandEvent, BRAND>,
                    >(productArea = ProductArea.BRAND_PROMOS),
            )
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dataLoader: LayoutBrandPromoCollectionFetcherDataLoader

    @Inject
    private lateinit var tokensCache: LayoutActiveBrandPromoCollectionTokensCache

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var queryCountProvider: ActionScopedOptional<QueryCountAtomicInteger>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `repeated reads cache membership separately for each brand`() {
        val brand = serviceEventFixture.createBrand()
        val otherBrand = serviceEventFixture.createBrand()
        val collection = createCollection(brand.token)
        val otherCollection = createCollection(otherBrand.token)

        assertCacheMiss {
            assertThat(tokensCache.getForBrands(setOf(brand.token))).containsExactly(collection.token)
        }
        assertCacheHit {
            assertThat(tokensCache.getForBrands(setOf(brand.token))).containsExactly(collection.token)
        }
        assertCacheMiss {
            assertThat(tokensCache.getForBrands(setOf(brand.token, otherBrand.token)))
                .containsExactlyInAnyOrder(collection.token, otherCollection.token)
        }
        assertCacheHit {
            assertThat(tokensCache.getForBrands(setOf(brand.token, otherBrand.token)))
                .containsExactlyInAnyOrder(collection.token, otherCollection.token)
        }
    }

    @Test
    fun `brands without active collections are negatively cached`() {
        val brand = serviceEventFixture.createBrand()
        assertCacheMiss {
            assertThat(tokensCache.getForBrands(setOf(brand.token))).isEmpty()
        }
        assertCacheHit {
            assertThat(tokensCache.getForBrands(setOf(brand.token))).isEmpty()
        }
    }

    @ParameterizedTest
    @EnumSource(BrandPromoCollection.Type::class)
    fun `cached membership includes every type`(type: BrandPromoCollection.Type) {
        val brand = serviceEventFixture.createBrand()
        val collection = createCollection(
            brandToken = brand.token,
            type = type,
        )
        val otherTypes = BrandPromoCollection.Type.entries.toSet() - type

        assertThat(fetchTokens(brandTokens = listOf(brand.token), types = otherTypes)).isEmpty()
        assertThat(fetchTokens(brandTokens = listOf(brand.token), types = setOf(type)))
            .containsExactly(collection.token.id)
    }

    @ParameterizedTest
    @EnumSource(BrandPromoCollection.Program::class)
    fun `cached membership includes every program`(program: BrandPromoCollection.Program) {
        val brand = serviceEventFixture.createBrand()
        val collection = createCollection(
            brandToken = brand.token,
            program = program,
        )
        val otherPrograms = BrandPromoCollection.Program.entries.toSet() - program

        assertThat(fetchTokens(brandTokens = listOf(brand.token), programs = otherPrograms)).isEmpty()
        assertThat(fetchTokens(brandTokens = listOf(brand.token), programs = setOf(program)))
            .containsExactly(collection.token.id)
    }

    @Test
    fun `end time and minimum end time are evaluated on every read within the cache TTL`() {
        val brand = serviceEventFixture.createBrand()
        val endAt = clock.currentDateTime().plusMinutes(1).withMillisOfSecond(0)
        val collection = createCollection(
            brandToken = brand.token,
            endAt = endAt,
        )
        val perpetual = createCollection(brand.token)

        assertThat(fetchTokens(listOf(brand.token), minimumEndAt = endAt))
            .containsExactlyInAnyOrder(collection.token.id, perpetual.token.id)
        clock.advance(Duration.ofMinutes(2))
        assertThat(fetchTokens(listOf(brand.token))).containsExactly(perpetual.token.id)
        assertThat(fetchTokens(listOf(brand.token), minimumEndAt = endAt))
            .containsExactlyInAnyOrder(collection.token.id, perpetual.token.id)
    }

    @Test
    fun `active collections with future start times remain included`() {
        val brand = serviceEventFixture.createBrand()
        val collection = createCollection(brand.token)
        updateCollection(collection.token) {
            it.copy(startAt = clock.currentDateTime().plusDays(1), state = BrandPromoCollection.State.ACTIVE)
        }

        assertThat(fetchTokens(listOf(brand.token))).containsExactly(collection.token.id)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `collection events invalidate negative and positive membership and refresh bodies`() {
        val brand = serviceEventFixture.createBrand()
        assertThat(fetchTokens(listOf(brand.token))).isEmpty()

        val collection = createCollection(brand.token)
        assertThat(fetchTokens(listOf(brand.token))).containsExactly(collection.token.id)

        updateCollection(collection.token) {
            it.copy(endAt = clock.currentDateTime().minusMinutes(1))
        }
        assertThat(fetchTokens(listOf(brand.token))).isEmpty()

        updateCollection(collection.token) {
            it.copy(endAt = null, state = BrandPromoCollection.State.CANCELED)
        }
        assertThat(tokensCache.getForBrands(setOf(brand.token))).isEmpty()

        updateCollection(collection.token) { it.copy(state = BrandPromoCollection.State.ACTIVE) }
        assertThat(fetchTokens(listOf(brand.token))).containsExactly(collection.token.id)

        updateCollection(collection.token) { it.copy(state = BrandPromoCollection.State.DELETED) }
        assertThat(fetchTokens(listOf(brand.token))).isEmpty()
    }

    @Test
    fun `batch events invalidate every affected brand before returning`() {
        val brand = serviceEventFixture.createBrand()
        val otherBrand = serviceEventFixture.createBrand()
        val collections = listOf(
            createCollection(brand.token),
            createCollection(brand.token),
            createCollection(otherBrand.token),
        )
        val brandTokens = setOf(brand.token, otherBrand.token)
        assertThat(tokensCache.getForBrands(brandTokens))
            .containsExactlyInAnyOrderElementsOf(collections.map { it.token })

        eventBus.simulatePublishBatch(
            collections.map { it.copy(version = it.version + 1, state = BrandPromoCollection.State.CANCELED) },
        )

        assertThat(tokensCache.getForBrands(brandTokens)).isEmpty()
    }

    @Test
    fun `null brand tokens keep the uncached active brands path`() {
        val brand = serviceEventFixture.createBrand()
        val collection = createCollection(brand.token)
        assertThat(fetchTokens(brandTokens = null)).containsExactly(collection.token.id)

        updateCollection(collection.token) { it.copy(state = BrandPromoCollection.State.CANCELED) }
        assertThat(fetchTokens(brandTokens = null)).isEmpty()
    }

    @Test
    fun `empty inputs return no collections`() {
        val brand = serviceEventFixture.createBrand()
        createCollection(brand.token)

        assertThat(fetchTokens(listOf(), expectedQueryCount = 0)).isEmpty()
        assertThat(fetchTokens(listOf(brand.token), types = setOf(), expectedQueryCount = 0)).isEmpty()
        assertThat(fetchTokens(listOf(brand.token), programs = setOf(), expectedQueryCount = 0)).isEmpty()
    }

    private fun createCollection(
        brandToken: Token<BRAND>,
        type: BrandPromoCollection.Type = BrandPromoCollection.Type.TIERED,
        program: BrandPromoCollection.Program = BrandPromoCollection.Program.BRAND_PROMOTION,
        endAt: DateTime? = null,
    ): BrandPromoCollectionEvent {
        val token = Token.generate<BRAND_PROMO_COLLECTION>()
        return serviceEventFixture.createEvent(PROMO_COLLECTION, token) {
            BrandPromoCollectionEvent(
                token = token,
                version = 0L,
                brandToken = brandToken,
                type = type,
                program = program,
                state = BrandPromoCollection.State.ACTIVE,
                code = "SUMMER",
                startAt = clock.currentDateTime(),
                endAt = endAt,
                retailerAudience = BrandPromoCollection.RetailerAudience.ALL_RETAILERS,
                productShipAvailability = BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS,
                isBrandFunded = true,
                promotionalEventType = null,
                promotionalEventKey = null,
                brandPromos = listOf(),
                scheduledStartAt = clock.currentDateTime(),
                scheduledEndAt = endAt,
            )
        }
    }

    private fun updateCollection(
        token: Token<BRAND_PROMO_COLLECTION>,
        modify: (BrandPromoCollectionEvent) -> BrandPromoCollectionEvent,
    ) {
        serviceEventFixture.updateEvent(PROMO_COLLECTION, token, modify)
    }

    private fun assertCacheMiss(block: () -> Unit) {
        assertThat(countQueries(block)).isGreaterThan(0)
    }

    private fun assertCacheHit(block: () -> Unit) {
        assertThat(countQueries(block)).isEqualTo(0)
    }

    private fun countQueries(block: () -> Unit): Int {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
            block()
            queryCountProvider.getIfInScope()!!.get()
        }
    }

    private fun fetchTokens(
        brandTokens: Collection<Token<BRAND>>?,
        types: Set<BrandPromoCollection.Type> = BrandPromoCollection.Type.entries.toSet(),
        programs: Set<BrandPromoCollection.Program> = BrandPromoCollection.Program.entries.toSet(),
        minimumEndAt: DateTime = clock.currentDateTime(),
        expectedQueryCount: Int? = null,
    ): List<String?> {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(enterActionScope = true) {
            val collections = dataLoader.getActivePromoCollectionsForBrands(
                types = types,
                programs = programs,
                minimumEndAt = minimumEndAt,
                brandTokens = brandTokens,
            )
            if (expectedQueryCount != null) {
                assertThat(queryCountProvider.getIfInScope()!!.get()).isEqualTo(expectedQueryCount)
            }
            collections.map { it.token }
        }
    }
}
