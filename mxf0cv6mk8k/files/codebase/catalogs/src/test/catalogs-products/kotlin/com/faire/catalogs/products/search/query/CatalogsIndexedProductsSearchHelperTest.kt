package com.faire.catalogs.products.search.query

import co.elastic.clients.elasticsearch._types.FieldValue
import com.faire.api.isIllegalStateException
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.query.service.CatalogsElasticsearchRequestBuilder
import com.faire.catalogs.products.search.query.service.CatalogsElasticsearchSearcher
import com.faire.catalogs.products.search.query.service.CatalogsIndexedProductsSearchHelper
import com.faire.catalogs.products.search.query.service.IndexedProductSignalsHit
import com.faire.catalogs.settings.CatalogsSearchSetting
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.DynamoLocalizableWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKeyClassResolver
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.entityset.EntitySet
import com.faire.persistence.entityset.EntitySetFactory
import com.faire.product.BrandFacingProductSearchSettings
import com.faire.proto.data.Product
import com.faire.proto.search.RetrievalIntent
import com.faire.settings.types.DurationValue
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchRequest
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchResponse
import com.faire.vendor.elastic.elasticsearch.client.ElasticsearchHitsSearchResponse.Hit
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass

private const val OVERRIDE_PRODUCT_NAME = "dynamo-de:product"

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsIndexedProductsSearchHelperTest {

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    // region fetchProductsWithSignalsAndBackfill

    @Test
    fun `fetchProductsWithSignalsAndBackfill returns products and signal hits in lock-step`() {
        val p1 = Token.generate<PRODUCT>()
        val p2 = Token.generate<PRODUCT>()
        val hit1 = elasticsearchHit(
            id = p1.id,
            document = IndexedProductSignalsHit(
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = true,
                totalAvailableQuantity = 5L,
            ),
        )
        val hit2 = elasticsearchHit(
            id = p2.id,
            document = IndexedProductSignalsHit(
                inventoryStatus = ProductInventoryStatus.IN_STOCK,
                isSellingFast = false,
                totalAvailableQuantity = 100L,
            ),
        )
        val signalsHelper = newHelperWithEsHits(
            hits = listOf(hit1, hit2),
            productTokensFoundInDb = setOf(p1, p2),
        )

        val result = signalsHelper.fetchProductsWithSignalsAndBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 10,
            initialOffset = 0,
            totalCount = 2,
        )

        assertThat(result.products.map { it.token!!.toToken<PRODUCT>() }).containsExactly(p1, p2)
        assertThat(result.signalsByProductToken).hasSize(2)
        val p1Signal = result.signalsByProductToken.getValue(p1)
        val p2Signal = result.signalsByProductToken.getValue(p2)
        assertThat(p1Signal.inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
        assertThat(p1Signal.isSellingFast).isTrue()
        assertThat(p2Signal.inventoryStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    fun `fetchProductsWithSignalsAndBackfill drops signal entries for products that fail DB backfill`() {
        val pFound = Token.generate<PRODUCT>()
        val pMissing = Token.generate<PRODUCT>()
        val signalsHelper = newHelperWithEsHits(
            hits = listOf(
                elasticsearchHit(
                    id = pFound.id,
                    document = IndexedProductSignalsHit(isSellingFast = true),
                ),
                elasticsearchHit(
                    id = pMissing.id,
                    document = IndexedProductSignalsHit(isSellingFast = false),
                ),
            ),
            productTokensFoundInDb = setOf(pFound),
        )

        val result = signalsHelper.fetchProductsWithSignalsAndBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 10,
            initialOffset = 0,
            totalCount = 2,
        )

        assertThat(result.products).hasSize(1)
        assertThat(result.products.single().token!!.toToken<PRODUCT>()).isEqualTo(pFound)
        assertThat(result.signalsByProductToken.keys).containsExactly(pFound)
    }

    // endregion

    // region fetchProductsWithBackfill

    @Test
    fun `fetchProductsWithBackfill fills a full page when earlier hits are missing from the database`() {
        val esTokens = List(8) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(esTokens = esTokens, tokensInDb = esTokens.drop(3).toSet())

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 8,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() }).containsExactlyElementsOf(esTokens.drop(3))
    }

    @Test
    fun `fetchProductsWithBackfill preserves the elasticsearch hit order across backfill iterations`() {
        val esTokens = List(5) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = setOf(esTokens[0], esTokens[1], esTokens[2]),
        )

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 5,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() })
            .containsExactly(esTokens[0], esTokens[1], esTokens[2])
    }

    @Test
    fun `fetchProductsWithBackfill returns fewer products than requested when the database cannot fill the page`() {
        val esTokens = List(6) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(esTokens = esTokens, tokensInDb = esTokens.drop(4).toSet())

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 6,
        )

        assertThat(products).hasSize(2)
        assertThat(products.map { it.token!!.toToken<PRODUCT>() }).containsExactlyElementsOf(esTokens.drop(4))
    }

    @Test
    fun `fetchProductsWithBackfill returns nothing when no hit survives the database lookup`() {
        val esTokens = List(5) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(esTokens = esTokens, tokensInDb = setOf())

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 5,
        )

        assertThat(products).isEmpty()
    }

    @Test
    fun `fetchProductsWithBackfill returns nothing when elasticsearch has no hits`() {
        val helper = newHelperWithEsIndex(esTokens = listOf(), tokensInDb = setOf())

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 10,
            initialOffset = 0,
            totalCount = 0,
        )

        assertThat(products).isEmpty()
    }

    @Test
    fun `fetchProductsWithBackfill starts from the requested offset on a later page`() {
        val esTokens = List(8) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(esTokens = esTokens, tokensInDb = esTokens.toSet())

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 3,
            initialOffset = 3,
            totalCount = 8,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() })
            .containsExactly(esTokens[3], esTokens[4], esTokens[5])
    }

    @Test
    fun `fetchProductsWithBackfill backfills a later page whose hits are missing from the database`() {
        val esTokens = List(8) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = esTokens.drop(1).toSet(),
        )

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 3,
            initialOffset = 3,
            totalCount = 8,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() })
            .containsExactly(esTokens[3], esTokens[4], esTokens[5])
    }

    @Test
    fun `fetchProductsWithBackfill fills a page when the missing hits are interleaved`() {
        val esTokens = List(9) { Token.generate<PRODUCT>() }
        val missing = esTokens.filterIndexed { index, _ -> (index + 1) % 3 == 0 }
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = esTokens.toSet() - missing.toSet(),
        )

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 9,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() })
            .containsExactly(esTokens[0], esTokens[1], esTokens[3], esTokens[4], esTokens[6])
    }

    @Test
    fun `fetchProductsWithBackfill stops searching once the page is full`() {
        val esTokens = List(9) { Token.generate<PRODUCT>() }
        val searchOffsets = mutableListOf<Int>()
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = esTokens.toSet(),
            searchOffsets = searchOffsets,
        )

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 1,
            initialOffset = 0,
            totalCount = 9,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() }).containsExactly(esTokens[0])
        assertThat(searchOffsets).containsExactly(0)
    }

    @Test
    fun `fetchProductsWithBackfill stops after the backfill iteration cap even when the page is unfilled`() {
        val esTokens = List(40) { Token.generate<PRODUCT>() }
        // Only the very last hit resolves in the DB, so each iteration recovers nothing.
        val searchOffsets = mutableListOf<Int>()
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = setOf(esTokens.last()),
            searchOffsets = searchOffsets,
        )

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 40,
        )

        assertThat(products).isEmpty()
        assertThat(searchOffsets).containsExactly(0, 5, 10)
    }

    @Test
    fun `fetchProductsWithBackfill wires products through the Dynamo adapter for the overridden locale`() {
        val esTokens = List(2) { Token.generate<PRODUCT>() }
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = esTokens.toSet(),
            dynamoLocalizableWireAdapterFactory = dynamoAdapterFactoryNamingProducts(
                localeKey = LocaleKey.GERMAN,
                productName = OVERRIDE_PRODUCT_NAME,
            ),
        )

        val products = helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 2,
            initialOffset = 0,
            totalCount = 2,
            overrideLocaleKey = LocaleKey.GERMAN,
        )

        assertThat(products.map { it.token!!.toToken<PRODUCT>() }).containsExactlyElementsOf(esTokens)
        assertThat(products).allSatisfy { product -> assertThat(product.name).isEqualTo(OVERRIDE_PRODUCT_NAME) }
    }

    @Test
    fun `fetchProductsWithBackfill stops once the offset reaches the total count`() {
        val esTokens = List(4) { Token.generate<PRODUCT>() }
        val searchOffsets = mutableListOf<Int>()
        val helper = newHelperWithEsIndex(
            esTokens = esTokens,
            tokensInDb = setOf(esTokens[0]),
            searchOffsets = searchOffsets,
        )

        helper.fetchProductsWithBackfill(
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            requestedPageSize = 5,
            initialOffset = 0,
            totalCount = 4,
        )

        assertThat(searchOffsets).containsExactly(0)
    }

    // endregion

    // region fetchProductsAfter

    @Test
    fun `fetchProductsAfter returns products and the last hit's sort values as the next search_after`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val sortValues = keysetSortValues(productToken)
        val helper = newHelperWithKeysetHits(
            hits = listOf(keysetHit(productToken, sortValues)),
            productTokensFoundInDb = setOf(productToken),
            productBrandToken = brandToken,
        )

        val page = helper.fetchProductsAfter(
            brandToken = brandToken,
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            pageSize = 1,
            searchAfter = listOf(),
        )

        assertThat(page.products.single().token).isEqualTo(productToken.id)
        assertThat(page.nextSearchAfter).isSameAs(sortValues)
    }

    @Test
    fun `fetchProductsAfter omits the next search_after when elasticsearch returns fewer hits than page size`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val helper = newHelperWithKeysetHits(
            hits = listOf(keysetHit(productToken, keysetSortValues(productToken))),
            productTokensFoundInDb = setOf(productToken),
            productBrandToken = brandToken,
        )

        val page = helper.fetchProductsAfter(
            brandToken = brandToken,
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            pageSize = 2,
            searchAfter = listOf(),
        )

        assertThat(page.products.single().token).isEqualTo(productToken.id)
        assertThat(page.nextSearchAfter).isNull()
    }

    @Test
    fun `fetchProductsAfter drops products when the database brand does not match the requested brand`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val sortValues = keysetSortValues(productToken)
        val helper = newHelperWithKeysetHits(
            hits = listOf(keysetHit(productToken, sortValues)),
            productTokensFoundInDb = setOf(productToken),
            productBrandToken = Token.generate(),
        )

        val page = helper.fetchProductsAfter(
            brandToken = brandToken,
            queryBuilder = mockk(relaxed = true),
            sortOptions = listOf(),
            pageSize = 1,
            searchAfter = listOf(),
        )

        assertThat(page.products).isEmpty()
        assertThat(page.nextSearchAfter).isSameAs(sortValues)
    }

    @Test
    fun `fetchProductsAfter fails instead of restarting the scan when a full page has no sort values`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val helper = newHelperWithKeysetHits(
            hits = listOf(keysetHit(productToken, sortValues = listOf())),
            productTokensFoundInDb = setOf(productToken),
            productBrandToken = brandToken,
        )

        assertThatThrownBy {
            helper.fetchProductsAfter(
                brandToken = brandToken,
                queryBuilder = mockk(relaxed = true),
                sortOptions = listOf(),
                pageSize = 1,
                searchAfter = listOf(),
            )
        }.isIllegalStateException("Keyset hit is missing sort values")
    }

    // endregion

    // region isOffsetOutOfBounds

    @Test
    fun `isOffsetOutOfBounds allows a page that ends exactly on the max results window`() {
        val helper = newHelperWithEsIndex(esTokens = listOf(), tokensInDb = setOf(), maxResultsWindow = 100)

        assertThat(helper.isOffsetOutOfBounds(initialOffset = 90, pageSize = 10)).isFalse()
    }

    @Test
    fun `isOffsetOutOfBounds rejects a page that ends one past the max results window`() {
        val helper = newHelperWithEsIndex(esTokens = listOf(), tokensInDb = setOf(), maxResultsWindow = 100)

        assertThat(helper.isOffsetOutOfBounds(initialOffset = 91, pageSize = 10)).isTrue()
    }

    @Test
    fun `isOffsetOutOfBounds rejects an offset that starts on the max results window`() {
        val helper = newHelperWithEsIndex(esTokens = listOf(), tokensInDb = setOf(), maxResultsWindow = 100)

        assertThat(helper.isOffsetOutOfBounds(initialOffset = 100, pageSize = 1)).isTrue()
    }

    // endregion

    // region helpers

    private fun newHelperWithEsIndex(
        esTokens: List<Token<PRODUCT>>,
        tokensInDb: Set<Token<PRODUCT>>,
        maxResultsWindow: Int = 10_000,
        searchOffsets: MutableList<Int> = mutableListOf(),
        dynamoLocalizableWireAdapterFactory: DynamoLocalizableWireAdapter.Factory = mockk(relaxed = true),
    ): CatalogsIndexedProductsSearchHelper {
        val elasticsearchRequestBuilder = mockk<CatalogsElasticsearchRequestBuilder>()
        every {
            elasticsearchRequestBuilder.getHitRequest(
                any(),
                any(),
                any<KClass<Unit>>(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } answers {
            ElasticsearchHitsSearchRequest(
                size = firstArg(),
                index = "test-index",
                queryBuilder = mockk(relaxed = true),
                sortOptions = listOf(),
                documentClass = Unit::class,
                from = arg(5),
            )
        }

        val elasticsearchSearcher = mockk<CatalogsElasticsearchSearcher>()
        every {
            elasticsearchSearcher.search(
                any<ElasticsearchHitsSearchRequest<Unit>>(),
                any<RetrievalIntent>(),
                any(),
                any(),
            )
        } answers {
            val request = firstArg<ElasticsearchHitsSearchRequest<Unit>>()
            searchOffsets += request.from ?: 0
            val hits = esTokens
                .drop(request.from ?: 0)
                .take(request.size)
                .map { Hit(id = it.id, score = 1.0, document = Unit) }
            ElasticsearchHitsSearchResponse(hits = hits)
        }

        return CatalogsIndexedProductsSearchHelper(
            transactor = transactorReturningProducts(tokensInDb),
            wireAdapter = productReturningWireAdapter(),
            elasticsearchSearcher = elasticsearchSearcher,
            elasticsearchRequestBuilder = elasticsearchRequestBuilder,
            dynamoLocalizableWireAdapterFactory = dynamoLocalizableWireAdapterFactory,
            settings = mockk {
                every { get(CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT) } returns
                    DurationValue(value = 30_000L, timeUnit = TimeUnit.MILLISECONDS)
                every {
                    get(
                        BrandFacingProductSearchSettings
                            .BRAND_FACING_PRODUCT_SEARCH_ELASTICSEARCH_MAX_RESULTS_WINDOW,
                    )
                } returns maxResultsWindow
            },
        )
    }

    private fun productReturningWireAdapter(): WireAdapter = mockk {
        every { toWire(any<List<DbCatalogProduct>>()) } answers {
            firstArg<List<DbCatalogProduct>>().map { dbProduct -> Product(token = dbProduct.token.id) }
        }
    }

    private fun dynamoAdapterFactoryNamingProducts(
        localeKey: LocaleKey,
        productName: String,
    ): DynamoLocalizableWireAdapter.Factory {
        val adapter = mockk<DynamoLocalizableWireAdapter> {
            every { toWire(any<List<DbCatalogProduct>>()) } answers {
                firstArg<List<DbCatalogProduct>>().map { dbProduct ->
                    Product(token = dbProduct.token.id, name = productName)
                }
            }
        }
        return mockk { every { create(localeKey) } returns adapter }
    }

    private fun newHelperWithEsHits(
        hits: List<Hit<IndexedProductSignalsHit>>,
        productTokensFoundInDb: Set<Token<PRODUCT>>,
    ): CatalogsIndexedProductsSearchHelper {
        val transactor = transactorReturningProducts(productTokensFoundInDb)
        val elasticsearchRequestBuilder = mockk<CatalogsElasticsearchRequestBuilder>(relaxed = true)
        val elasticsearchSearcher = mockk<CatalogsElasticsearchSearcher>(relaxed = true)
        every {
            elasticsearchSearcher.search(
                any<ElasticsearchHitsSearchRequest<IndexedProductSignalsHit>>(),
                any<RetrievalIntent>(),
                any(),
                any(),
            )
        } returns ElasticsearchHitsSearchResponse(hits = hits)
        return CatalogsIndexedProductsSearchHelper(
            transactor = transactor,
            wireAdapter = productReturningWireAdapter(),
            elasticsearchSearcher = elasticsearchSearcher,
            elasticsearchRequestBuilder = elasticsearchRequestBuilder,
            dynamoLocalizableWireAdapterFactory = mockk(relaxed = true),
            settings = mockk {
                every { get(CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT) } returns
                    DurationValue(value = 30_000L, timeUnit = TimeUnit.MILLISECONDS)
            },
        )
    }

    private fun newHelperWithKeysetHits(
        hits: List<Hit<Unit>>,
        productTokensFoundInDb: Set<Token<PRODUCT>>,
        productBrandToken: Token<BRAND> = Token.generate(),
    ): CatalogsIndexedProductsSearchHelper {
        val elasticsearchRequestBuilder = mockk<CatalogsElasticsearchRequestBuilder>(relaxed = true)
        val elasticsearchSearcher = mockk<CatalogsElasticsearchSearcher>()
        every {
            elasticsearchSearcher.search(
                any<ElasticsearchHitsSearchRequest<Unit>>(),
                any<RetrievalIntent>(),
                any(),
                any(),
            )
        } returns ElasticsearchHitsSearchResponse(hits = hits)
        return CatalogsIndexedProductsSearchHelper(
            transactor = transactorReturningProducts(
                productTokensFoundInDb = productTokensFoundInDb,
                productBrandToken = productBrandToken,
            ),
            wireAdapter = productReturningWireAdapter(),
            elasticsearchSearcher = elasticsearchSearcher,
            elasticsearchRequestBuilder = elasticsearchRequestBuilder,
            dynamoLocalizableWireAdapterFactory = mockk(relaxed = true),
            settings = mockk {
                every { get(CatalogsSearchSetting.CATALOGS_ELASTICSEARCH_DEFAULT_QUERY_TIMEOUT) } returns
                    DurationValue(value = 30_000L, timeUnit = TimeUnit.MILLISECONDS)
            },
        )
    }

    private fun transactorReturningProducts(
        productTokensFoundInDb: Set<Token<PRODUCT>>,
        productBrandToken: Token<BRAND> = Token.generate(),
    ): Transactor {
        return object : Transactor {
            override fun inTransaction(): Boolean = false
            override fun inWritableTransaction(): Boolean = false
            override fun inReadOnlyTransaction(): Boolean = false
            override fun inFollowerReadTransaction(): Boolean = false
            override fun <T> callPrimary(retryStrategy: TransactionRetryStrategy, block: KSessionCall<T>): T =
                throw UnsupportedOperationException()
            override fun <T> callPrimaryReadOnly(
                retryStrategy: TransactionRetryStrategy,
                block: KReadOnlySessionCall<T>,
            ): T {
                val session: ReadSession = mockk(relaxed = true)
                mockkObject(ProductQueries)
                every {
                    ProductQueries.findAllNonDeletedByTokens(session, any())
                } answers {
                    secondArg<Collection<Token<PRODUCT>>>()
                        .filter { it in productTokensFoundInDb }
                        .map { token ->
                            mockk<DbCatalogProduct>(relaxed = true) {
                                every { this@mockk.token } returns token
                                every { brandToken } returns productBrandToken
                            }
                        }
                }
                return block(session)
            }
            override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T =
                throw UnsupportedOperationException()
            override fun <T> callFollowerReadOnly(block: KReadOnlySessionCall<T>): T =
                throw UnsupportedOperationException()
            override fun joinReadWrite(): WriteSession? = null
            override fun joinReadOnly(): ReadSession? = null
            override fun entitySet(): EntitySet = EntitySetFactory.empty()

            override fun serializablePrimaryKeyClassResolver(): SerializablePrimaryKeyClassResolver {
                throw UnsupportedOperationException()
            }
        }
    }

    private fun elasticsearchHit(
        id: String,
        document: IndexedProductSignalsHit,
    ): Hit<IndexedProductSignalsHit> = Hit(
        id = id,
        score = 1.0,
        document = document,
    )

    private fun keysetSortValues(productToken: Token<PRODUCT>): List<FieldValue> =
        listOf(FieldValue.of("alpha"), FieldValue.of(1_000L), FieldValue.of(productToken.id))

    private fun keysetHit(productToken: Token<PRODUCT>, sortValues: List<FieldValue>): Hit<Unit> = Hit(
        id = productToken.id,
        score = 1.0,
        document = Unit,
        sortValues = sortValues,
    )

    // endregion
}
