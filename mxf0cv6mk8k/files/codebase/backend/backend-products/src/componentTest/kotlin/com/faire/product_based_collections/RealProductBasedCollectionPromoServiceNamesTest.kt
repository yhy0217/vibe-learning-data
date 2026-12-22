package com.faire.product_based_collections

import com.faire.brand.BrandDbSeeder
import com.faire.brand.BrandQueries
import com.faire.brand.DbBrand
import com.faire.brand.promos.BrandPromoCollectionDbSeeder
import com.faire.brand.promos.DbBrandPromoCollection
import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.RealWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.cache.WireCacheUpdater
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.LocalizableStringExtractor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedUserSessionDefaultsModule
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.getByToken
import com.faire.product.TestBackendProductDynamoLocalizationModule
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.DisplayProductMetadata
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import jakarta.inject.Inject
import misk.scope.ActionScope
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class RealProductBasedCollectionPromoServiceNamesTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbBrand::class)
        .addModules(
            BackendDbInfraTestModule,
            TestBackendProductEventConsumerModule,
            TestBackendProductDynamoLocalizationModule,
            FakeAmazonDynamoDbModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<LocalizableStringExtractor>()
                    bind<WireCacheUpdater>().to<NoOpWireCacheUpdater>()
                    bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
                    newSetBinder<ProductBasedCollectionPromoManager>()
                }
            },
            TestActionScopedUserSessionDefaultsModule(),
        )
        .withClassUnderTest(
            RealProductBasedCollectionPromoService::class,
            DbProductBasedCollection.Factory::class,
            DbDisplayProduct.Factory::class,
        )
        .addOverrideModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<WireAdapter>().to<RealWireAdapter>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var brandPromoCollectionDbSeeder: BrandPromoCollectionDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dbProductBasedCollectionFactory: DbProductBasedCollection.Factory

    @Inject
    private lateinit var displayProductFactory: DbDisplayProduct.Factory

    @Inject
    private lateinit var productBasedCollectionPromoService: RealProductBasedCollectionPromoService

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed()
    }

    @Test
    fun `collection specific promos use the name of their collection in any state`() {
        val publishedCollectionToken = seedCollection(brandToken, name = "Spring Collection")
        val archivedCollectionToken = seedCollection(
            brandToken,
            name = "Winter Collection",
            state = ProductBasedCollectionState.ARCHIVED,
        )
        val springPromoToken = seedProductBrandPromoCollection()
        val winterPromoToken = seedProductBrandPromoCollection()

        val names = getNames(
            mapOf(springPromoToken to publishedCollectionToken, winterPromoToken to archivedCollectionToken),
        )

        assertThat(names).isEqualTo(
            mapOf(springPromoToken to "Spring Collection", winterPromoToken to "Winter Collection"),
        )
    }

    @Test
    fun `collection specific promos omit collections of other brands, unknown tokens, and blank names`() {
        val otherBrandCollectionToken = seedCollection(brandDbSeeder.seed(), name = "Other Brand Collection")
        val blankCollectionToken = seedCollection(brandToken, name = " ")
        val otherBrandPromoToken = seedProductBrandPromoCollection()
        val unknownPromoToken = seedProductBrandPromoCollection()
        val blankPromoToken = seedProductBrandPromoCollection()

        val names = getNames(
            mapOf(
                otherBrandPromoToken to otherBrandCollectionToken,
                unknownPromoToken to Token.generate(),
                blankPromoToken to blankCollectionToken,
            ),
        )

        assertThat(names).isEmpty()
    }

    @Test
    fun `free display promos use the collection name for active and deactivated brand promo collections`() {
        val activeBrandPromoCollectionToken = seedProductBrandPromoCollection()
        val deactivatedBrandPromoCollectionToken = seedProductBrandPromoCollection()
        val unrelatedBrandPromoCollectionToken = seedProductBrandPromoCollection()
        seedFreeDisplayPromo(
            collectionName = "Display Collection",
            activeBrandPromoCollectionToken = activeBrandPromoCollectionToken,
            deactivatedBrandPromoCollectionToken = deactivatedBrandPromoCollectionToken,
        )

        val names = getNames(
            mapOf(
                activeBrandPromoCollectionToken to null,
                deactivatedBrandPromoCollectionToken to null,
                unrelatedBrandPromoCollectionToken to null,
            ),
        )

        assertThat(names).isEqualTo(
            mapOf(
                activeBrandPromoCollectionToken to "Display Collection",
                deactivatedBrandPromoCollectionToken to "Display Collection",
            ),
        )
    }

    private fun getNames(
        productBasedCollectionTokensByBrandPromoCollection: Map<Token<BRAND_PROMO_COLLECTION>, Token<PRODUCT_BASED_COLLECTION>?>,
    ): Map<Token<BRAND_PROMO_COLLECTION>, String> {
        return actionScope.create(mapOf()).inScope {
            transactor.callPrimaryReadOnly { session ->
                productBasedCollectionPromoService.getProductBasedCollectionNames(
                    session = session,
                    brandToken = brandToken,
                    productBasedCollectionTokensByBrandPromoCollection = productBasedCollectionTokensByBrandPromoCollection,
                )
            }
        }
    }

    private fun seedProductBrandPromoCollection(): Token<BRAND_PROMO_COLLECTION> {
        return brandPromoCollectionDbSeeder.seed(brandToken = brandToken, type = BrandPromoCollection.Type.PRODUCT)
    }

    private fun seedCollection(
        collectionBrandToken: Token<BRAND>,
        name: String,
        state: ProductBasedCollectionState = ProductBasedCollectionState.PUBLISHED,
    ): Token<PRODUCT_BASED_COLLECTION> {
        return transactor.callPrimary { session ->
            createCollection(session, collectionBrandToken, name, state).token
        }
    }

    private fun seedFreeDisplayPromo(
        collectionName: String,
        activeBrandPromoCollectionToken: Token<BRAND_PROMO_COLLECTION>,
        deactivatedBrandPromoCollectionToken: Token<BRAND_PROMO_COLLECTION>,
    ) {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        transactor.callPrimary { session ->
            val dbCollection = createCollection(session, brandToken, collectionName, ProductBasedCollectionState.PUBLISHED)
            val dbDisplayProduct = displayProductFactory.createDisplayProduct(
                session = session,
                type = DisplayProductMetadata.Type.COUNTER,
                material = null,
                freeDisplayProductToken = productToken,
                localeKey = LocaleKey.ENGLISH,
            )
            val dbPromo = DbProductBasedCollectionPromo.Factory().createOrderAmountPromoForFreeDisplay(
                session = session,
                forCollection = dbCollection,
                freeDisplayProduct = dbDisplayProduct,
                qualificationAmount = moneyOf(100_00L, USD),
            )
            dbPromo.activeBrandPromoCollection =
                session.getByToken<DbBrandPromoCollection, BRAND_PROMO_COLLECTION>(deactivatedBrandPromoCollectionToken)
            dbPromo.deactivateBrandPromoCollection()
            dbPromo.activeBrandPromoCollection =
                session.getByToken<DbBrandPromoCollection, BRAND_PROMO_COLLECTION>(activeBrandPromoCollectionToken)
            session.update(dbPromo)
        }
    }

    private fun createCollection(
        session: WriteSession,
        collectionBrandToken: Token<BRAND>,
        name: String,
        state: ProductBasedCollectionState,
    ): DbProductBasedCollection {
        return dbProductBasedCollectionFactory.create(
            session = session,
            state = state,
            type = ProductBasedCollectionType.COLLECTION,
            brand = BrandQueries.findByToken(session, collectionBrandToken),
            name = name,
            description = null,
            image = null,
            bannerImage = null,
            localeKey = LocaleKey.ENGLISH,
        )
    }
}
