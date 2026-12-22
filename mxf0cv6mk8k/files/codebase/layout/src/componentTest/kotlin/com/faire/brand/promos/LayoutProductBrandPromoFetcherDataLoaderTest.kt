package com.faire.brand.promos

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.UserSessionLocation
import com.faire.core.time.TestClock
import com.faire.layout.persistence.DbBrandPromoCollection
import com.faire.misk.logging.MinimalTestLoggingModule
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKeyClassResolver
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.entityset.EntitySet
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.RetailerAudience
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.ALL_RETAILERS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.BRAND_CRM_SEGMENT
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.NEW_RETAILERS
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.SPECIFIC_RETAILER
import com.faire.proto.data.BrandPromoCollection.RetailerAudience.SPECIFIC_RETAILERS
import com.faire.proto.geo.GeoConstraint
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

@TagProductArea(ProductArea.BRAND_PROMOS)
@MiskTest(startService = false)
internal class LayoutProductBrandPromoFetcherDataLoaderTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(MinimalTestLoggingModule)
        }
    }

    private val brandPromoCollectionFilter = mockk<BrandPromoCollectionFilter>()
    private val filteringServiceDataLoader = mockk<BrandPromoCollectionFilteringService.DataLoader>()
    private val promotionalEventFilterCriteriaProvider = mockk<PromotionalEventFilterCriteriaProvider>()
    private val userSessionLocationProvider = mockk<ActionScoped<UserSessionLocation>>()
    private val wireCache = mockk<WireCache>()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()
    private val collectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
    private val otherCollectionToken = Token.generate<BRAND_PROMO_COLLECTION>()
    private val promoToken = Token.generate<BRAND_PROMO>()
    private val otherPromoToken = Token.generate<BRAND_PROMO>()

    @Test
    fun `returns empty without calling wire cache or opening transactions when collection tokens are empty`() {
        val transactor = CountingTransactor()
        var wireCacheCalled = false
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                any(),
            )
        } answers {
            wireCacheCalled = true
            mapOf()
        }
        val dataLoader = buildDataLoader(realFilteringDataLoader(transactor))

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken),
            brandPromoCollectionTokens = setOf(),
        )

        assertThat(result).isEmpty()
        assertThat(wireCacheCalled).isFalse()
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
    }

    @Test
    fun `returns empty without calling wire cache or opening transactions when product tokens are empty`() {
        val transactor = CountingTransactor()
        var wireCacheCalled = false
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                any(),
            )
        } answers {
            wireCacheCalled = true
            mapOf()
        }
        val dataLoader = buildDataLoader(realFilteringDataLoader(transactor))

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(),
            brandPromoCollectionTokens = setOf(collectionToken),
        )

        assertThat(result).isEmpty()
        assertThat(wireCacheCalled).isFalse()
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
    }

    @Test
    fun `runs wire cache outside any transaction and opens zero transactions when no collections exist`() {
        val transactor = CountingTransactor()
        var inTransactionDuringWireCache: Boolean? = null
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                listOf(collectionToken.id),
            )
        } answers {
            inTransactionDuringWireCache = transactor.inTransaction()
            mapOf()
        }
        val dataLoader = buildDataLoader(realFilteringDataLoader(transactor))

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken),
            brandPromoCollectionTokens = setOf(collectionToken),
        )

        assertThat(result).isEmpty()
        assertThat(inTransactionDuringWireCache).isFalse()
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
    }

    @Test
    fun `opens zero transactions when fetched collections contain no matching products`() {
        val transactor = CountingTransactor()
        val unrelatedCollection = promoCollection(
            collectionToken = collectionToken,
            brandToken = brandToken,
            productToken = otherProductToken,
            promoToken = promoToken,
            audience = NEW_RETAILERS,
        )
        stubWireCache(mapOf(collectionToken to unrelatedCollection))
        val dataLoader = buildDataLoader(realFilteringDataLoader(transactor))

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken),
            brandPromoCollectionTokens = setOf(collectionToken),
        )

        assertThat(result).isEmpty()
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
    }

    @ParameterizedTest
    @MethodSource("nonLookupAudiences")
    fun `opens zero transactions and skips targeted lookups for audiences needing neither order history nor targets`(
        audience: RetailerAudience?,
    ) {
        val transactor = CountingTransactor()
        val collection = promoCollection(
            collectionToken = collectionToken,
            brandToken = brandToken,
            productToken = productToken,
            promoToken = promoToken,
            audience = audience,
        )
        var inTransactionDuringWireCache: Boolean? = null
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                listOf(collectionToken.id),
            )
        } answers {
            inTransactionDuringWireCache = transactor.inTransaction()
            mapOf(collectionToken.id to collection)
        }
        stubSessionProviders()
        val expectedEligible = if (audience == SPECIFIC_RETAILER) {
            mapOf()
        } else {
            mapOf(brandToken to listOf(collection))
        }
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                bestGeoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                brandsWithUncancelledOrders = setOf(),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                    includeInsiderDayPromosIfApplicable = false,
                ),
                promoCollections = listOf(collection),
                filterIneligibleBrandPromosFromResult = false,
                eligibleTargetedCollectionTokens = setOf(),
            )
        } returns expectedEligible
        val dataLoader = buildDataLoader(realFilteringDataLoader(transactor))

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken),
            brandPromoCollectionTokens = setOf(collectionToken),
        )

        assertThat(inTransactionDuringWireCache).isFalse()
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
        if (audience == SPECIFIC_RETAILER) {
            assertThat(result).isEmpty()
        } else {
            assertThat(result[productToken]?.token).isEqualTo(promoToken.id)
        }
    }

    @Test
    fun `opens zero transactions when retailer token is null even for order history and targeted audiences`() {
        val transactor = CountingTransactor()
        val newRetailerCollection = promoCollection(
            collectionToken = collectionToken,
            brandToken = brandToken,
            productToken = productToken,
            promoToken = promoToken,
            audience = NEW_RETAILERS,
        )
        val targetedCollection = promoCollection(
            collectionToken = otherCollectionToken,
            brandToken = otherBrandToken,
            productToken = otherProductToken,
            promoToken = otherPromoToken,
            audience = SPECIFIC_RETAILERS,
        )
        stubWireCache(mapOf(collectionToken to newRetailerCollection, otherCollectionToken to targetedCollection))
        stubSessionProviders()
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = null,
                bestGeoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                brandsWithUncancelledOrders = setOf(),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                    includeInsiderDayPromosIfApplicable = false,
                ),
                promoCollections = listOf(newRetailerCollection, targetedCollection),
                filterIneligibleBrandPromosFromResult = false,
                eligibleTargetedCollectionTokens = setOf(),
            )
        } returns mapOf(brandToken to listOf(newRetailerCollection))
        val dataLoader = buildDataLoader(realFilteringDataLoader(transactor))

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = null,
            productTokens = setOf(productToken, otherProductToken),
            brandPromoCollectionTokens = linkedSetOf(collectionToken, otherCollectionToken),
        )

        assertThat(result.keys).containsExactly(productToken)
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
    }

    @Test
    fun `filtering data loader opens zero replica transactions when collections have no brand tokens`() {
        val transactor = CountingTransactor()
        val filteringDataLoader = realFilteringDataLoader(transactor)
        val collectionWithoutBrand = BrandPromoCollection(
            token = collectionToken.id,
            brandToken = null,
            retailerAudience = NEW_RETAILERS,
        )

        val result = filteringDataLoader.getBrandsWithUncanceledOrders(
            brandPromoCollections = listOf(collectionWithoutBrand),
            retailerToken = retailerToken,
        )

        assertThat(result).isEmpty()
        assertThat(transactor.totalTransactionCount).isEqualTo(0)
    }

    @ParameterizedTest
    @MethodSource("orderHistoryAudiences")
    fun `queries order history only for order history collections and skips targeted lookups`(
        audience: RetailerAudience,
    ) {
        val orderHistoryCollection = promoCollection(
            collectionToken = collectionToken,
            brandToken = brandToken,
            productToken = productToken,
            promoToken = promoToken,
            audience = audience,
        )
        val allRetailersCollection = promoCollection(
            collectionToken = otherCollectionToken,
            brandToken = otherBrandToken,
            productToken = otherProductToken,
            promoToken = otherPromoToken,
            audience = ALL_RETAILERS,
        )
        val callOrder = mutableListOf<String>()
        val queriedOrderHistoryCollections = mutableListOf<BrandPromoCollection>()
        var targetedLookupCalled = false
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                listOf(collectionToken.id, otherCollectionToken.id),
            )
        } answers {
            callOrder += "wireCache"
            mapOf(
                collectionToken.id to orderHistoryCollection,
                otherCollectionToken.id to allRetailersCollection,
            )
        }
        every {
            filteringServiceDataLoader.getBrandsWithUncanceledOrders(any(), retailerToken)
        } answers {
            callOrder += "orderHistory"
            queriedOrderHistoryCollections += firstArg<List<BrandPromoCollection>>()
            setOf(brandToken)
        }
        every {
            filteringServiceDataLoader.getEligibleTargetedCollectionTokens(retailerToken)
        } answers {
            targetedLookupCalled = true
            setOf()
        }
        stubSessionProviders()
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                bestGeoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                brandsWithUncancelledOrders = setOf(brandToken),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                    includeInsiderDayPromosIfApplicable = false,
                ),
                promoCollections = listOf(orderHistoryCollection, allRetailersCollection),
                filterIneligibleBrandPromosFromResult = false,
                eligibleTargetedCollectionTokens = setOf(),
            )
        } returns mapOf(otherBrandToken to listOf(allRetailersCollection))
        val dataLoader = buildDataLoader(filteringServiceDataLoader)

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken, otherProductToken),
            brandPromoCollectionTokens = linkedSetOf(collectionToken, otherCollectionToken),
        )

        assertThat(callOrder).containsExactly("wireCache", "orderHistory")
        assertThat(queriedOrderHistoryCollections).containsExactly(orderHistoryCollection)
        assertThat(targetedLookupCalled).isFalse()
        assertThat(result.keys).containsExactly(otherProductToken)
    }

    @ParameterizedTest
    @MethodSource("targetedAudiences")
    fun `fetches targeted collection tokens and skips order history query for targeted only collections`(
        audience: RetailerAudience,
    ) {
        val targetedCollection = promoCollection(
            collectionToken = collectionToken,
            brandToken = brandToken,
            productToken = productToken,
            promoToken = promoToken,
            audience = audience,
        )
        val callOrder = mutableListOf<String>()
        var orderHistoryCalled = false
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                listOf(collectionToken.id),
            )
        } answers {
            callOrder += "wireCache"
            mapOf(collectionToken.id to targetedCollection)
        }
        every {
            filteringServiceDataLoader.getBrandsWithUncanceledOrders(any(), any())
        } answers {
            orderHistoryCalled = true
            setOf()
        }
        every {
            filteringServiceDataLoader.getEligibleTargetedCollectionTokens(retailerToken)
        } answers {
            callOrder += "targetedCollections"
            setOf(collectionToken)
        }
        stubSessionProviders()
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                bestGeoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                brandsWithUncancelledOrders = setOf(),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                    includeInsiderDayPromosIfApplicable = false,
                ),
                promoCollections = listOf(targetedCollection),
                filterIneligibleBrandPromosFromResult = false,
                eligibleTargetedCollectionTokens = setOf(collectionToken),
            )
        } returns mapOf(brandToken to listOf(targetedCollection))
        val dataLoader = buildDataLoader(filteringServiceDataLoader)

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken),
            brandPromoCollectionTokens = setOf(collectionToken),
        )

        assertThat(callOrder).containsExactly("wireCache", "targetedCollections")
        assertThat(orderHistoryCalled).isFalse()
        assertThat(result[productToken]?.token).isEqualTo(promoToken.id)
    }

    @Test
    fun `mixed order history and targeted batch runs wire cache first and scopes order history to order history brands`() {
        val newRetailersCollection = promoCollection(
            collectionToken = collectionToken,
            brandToken = brandToken,
            productToken = productToken,
            promoToken = promoToken,
            audience = NEW_RETAILERS,
        )
        val targetedCollection = promoCollection(
            collectionToken = otherCollectionToken,
            brandToken = otherBrandToken,
            productToken = otherProductToken,
            promoToken = otherPromoToken,
            audience = SPECIFIC_RETAILERS,
        )
        val callOrder = mutableListOf<String>()
        val queriedOrderHistoryCollections = mutableListOf<BrandPromoCollection>()
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                listOf(collectionToken.id, otherCollectionToken.id),
            )
        } answers {
            callOrder += "wireCache"
            mapOf(
                collectionToken.id to newRetailersCollection,
                otherCollectionToken.id to targetedCollection,
            )
        }
        every {
            filteringServiceDataLoader.getBrandsWithUncanceledOrders(any(), retailerToken)
        } answers {
            callOrder += "orderHistory"
            queriedOrderHistoryCollections += firstArg<List<BrandPromoCollection>>()
            setOf()
        }
        every {
            filteringServiceDataLoader.getEligibleTargetedCollectionTokens(retailerToken)
        } answers {
            callOrder += "targetedCollections"
            setOf(otherCollectionToken)
        }
        stubSessionProviders()
        every {
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                bestGeoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                brandsWithUncancelledOrders = setOf(),
                promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                    includeInsiderDayPromosIfApplicable = false,
                ),
                promoCollections = listOf(newRetailersCollection, targetedCollection),
                filterIneligibleBrandPromosFromResult = false,
                eligibleTargetedCollectionTokens = setOf(otherCollectionToken),
            )
        } returns mapOf(
            brandToken to listOf(newRetailersCollection),
            otherBrandToken to listOf(targetedCollection),
        )
        val dataLoader = buildDataLoader(filteringServiceDataLoader)

        val result = dataLoader.findAndFilterPromoCollectionsForRetailer(
            retailerToken = retailerToken,
            productTokens = setOf(productToken, otherProductToken),
            brandPromoCollectionTokens = linkedSetOf(collectionToken, otherCollectionToken),
        )

        assertThat(callOrder).containsExactly("wireCache", "orderHistory", "targetedCollections")
        assertThat(queriedOrderHistoryCollections).containsExactly(newRetailersCollection)
        with(result) {
            assertThat(get(productToken)?.token).isEqualTo(promoToken.id)
            assertThat(get(otherProductToken)?.token).isEqualTo(otherPromoToken.id)
        }
    }

    private fun buildDataLoader(
        filteringDataLoader: BrandPromoCollectionFilteringService.DataLoader,
    ): LayoutProductBrandPromoFetcherDataLoader {
        return LayoutProductBrandPromoFetcherDataLoader(
            brandPromoCollectionFilter = brandPromoCollectionFilter,
            brandPromoCollectionFilteringServiceDataLoader = filteringDataLoader,
            promotionalEventFilterCriteriaProvider = promotionalEventFilterCriteriaProvider,
            userSessionLocationProvider = userSessionLocationProvider,
            wireCache = wireCache,
        )
    }

    private fun realFilteringDataLoader(
        transactor: Transactor,
    ): LayoutBrandPromoCollectionFilteringServiceDataLoader {
        return LayoutBrandPromoCollectionFilteringServiceDataLoader(
            transactor = transactor,
            clock = TestClock(),
            redisOnlyCacheProvider = FakeRedisOnlyCacheProvider(),
        )
    }

    private fun stubWireCache(
        collectionsByToken: Map<Token<BRAND_PROMO_COLLECTION>, BrandPromoCollection>,
    ) {
        every {
            wireCache.getEntitiesBatchedString(
                DbBrandPromoCollection.WIRE_CACHE_NAME,
                DbBrandPromoCollection::class.java,
                BrandPromoCollection.ADAPTER,
                any(),
            )
        } returns collectionsByToken.mapKeys { it.key.id }
    }

    private fun stubSessionProviders() {
        every { promotionalEventFilterCriteriaProvider.get() } returns null
        every { userSessionLocationProvider.getIfInScope() } returns UserSessionLocation(country = Country.USA)
    }

    private fun promoCollection(
        collectionToken: Token<BRAND_PROMO_COLLECTION>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        promoToken: Token<BRAND_PROMO>,
        audience: RetailerAudience?,
    ): BrandPromoCollection {
        return BrandPromoCollection(
            token = collectionToken.id,
            brandToken = brandToken.id,
            type = BrandPromoCollection.Type.PRODUCT,
            retailerAudience = audience,
            promos = listOf(
                BrandPromo(
                    token = promoToken.id,
                    productToken = productToken.id,
                    discountBps = 10_00L,
                ),
            ),
        )
    }

    companion object {
        @JvmStatic
        fun nonLookupAudiences(): Stream<RetailerAudience?> {
            return Stream.of(ALL_RETAILERS, SPECIFIC_RETAILER, null)
        }

        @JvmStatic
        fun orderHistoryAudiences(): Stream<RetailerAudience> {
            return Stream.of(NEW_RETAILERS, EXISTING_RETAILERS)
        }

        @JvmStatic
        fun targetedAudiences(): Stream<RetailerAudience> {
            return Stream.of(SPECIFIC_RETAILERS, BRAND_CRM_SEGMENT)
        }
    }
}

private class CountingTransactor : Transactor {
    var totalTransactionCount: Int = 0
        private set
    private var activeTransactionDepth: Int = 0

    override fun inTransaction(): Boolean = activeTransactionDepth > 0

    override fun inWritableTransaction(): Boolean = false

    override fun inReadOnlyTransaction(): Boolean = activeTransactionDepth > 0

    override fun inFollowerReadTransaction(): Boolean = false

    override fun <T> callPrimary(
        retryStrategy: TransactionRetryStrategy,
        block: KSessionCall<T>,
    ): T {
        return runInTransaction { block(mockk<WriteSession>()) }
    }

    override fun <T> callPrimaryReadOnly(
        retryStrategy: TransactionRetryStrategy,
        block: KReadOnlySessionCall<T>,
    ): T {
        return runInTransaction { block(mockk<ReadSession>()) }
    }

    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T {
        return runInTransaction { block(mockk<ReadSession>()) }
    }

    override fun <T> callFollowerReadOnly(block: KReadOnlySessionCall<T>): T {
        return runInTransaction { block(mockk<ReadSession>()) }
    }

    override fun joinReadWrite(): WriteSession? = null

    override fun joinReadOnly(): ReadSession? = null

    override fun entitySet(): EntitySet = throw UnsupportedOperationException()

    override fun serializablePrimaryKeyClassResolver(): SerializablePrimaryKeyClassResolver {
        throw UnsupportedOperationException()
    }

    private inline fun <T> runInTransaction(block: () -> T): T {
        totalTransactionCount += 1
        activeTransactionDepth += 1
        return try {
            block()
        } finally {
            activeTransactionDepth -= 1
        }
    }
}
