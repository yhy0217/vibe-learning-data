# Producer Test Patterns

This reference covers test patterns for both item and request producers.

## Table of Contents

1. [Common conventions](#common-conventions)
2. [Item producer tests](#item-producer-tests)
3. [Request producer tests](#request-producer-tests)
4. [Qualifier-based producer tests](#qualifier-based-producer-tests)
5. [Embedding producer tests](#embedding-producer-tests)

---

## Common conventions

All producer tests follow these conventions:

- Package mirrors the producer's package (`.item` or `.request`)
- Annotated with `@TagProductArea(ProductArea.RANKING)`
- Use `internal` visibility
- Use JUnit 5 (`@Test` from `org.junit.jupiter.api`)
- Use AssertJ assertions (`org.assertj.core.api.Assertions.assertThat`)
- Use MockK for mocking (`io.mockk.mockk`, `io.mockk.every`)
- Instantiate the producer directly (no DI container)
- Test the happy path and null/missing-data edge cases

```kotlin
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
```

---

## Item producer tests

### Simple item producer (no dependencies)

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class ProductTokenProducerTest {
    private val producer = ProductTokenProducer()

    @Test
    fun `produces product tokens from ranking products`() {
        val rankingProducts = listOf(
            RankingProduct.createForTests(token = "p_123".toToken()),
            RankingProduct.createForTests(token = "p_456".toToken()),
        )

        val result = producer.produces(rankingProducts)

        assertThat(result).containsExactly(
            ProductToken("p_123"),
            ProductToken("p_456"),
        )
    }
}
```

### Item producer with ActiveSearchBrandsCache

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class BrandContinentProducerTest {
    private val brandsCache = mockk<ActiveSearchBrandsCache>()
    private val producer = BrandContinentProducer(brandsCache)

    @Test
    fun `produces brand continents from ranking products`() {
        val brandToken1: Token<TokenType.BRAND> = "b_123".toToken()
        val brandToken2: Token<TokenType.BRAND> = "b_456".toToken()
        val searchBrand1 = SearchBrand.createForTests(
            token = brandToken1,
            basedInCountry = Country.USA,
        )
        val searchBrand2 = SearchBrand.createForTests(
            token = brandToken2,
            basedInCountry = Country.FRA,
        )
        val rankingProducts = listOf(
            RankingProduct.createForTests(brandToken = brandToken1),
            RankingProduct.createForTests(brandToken = brandToken2),
        )

        every {
            brandsCache.getSearchBrands(setOf(brandToken1, brandToken2))
        } returns mapOf(
            brandToken1 to searchBrand1,
            brandToken2 to searchBrand2,
        )

        val result = producer.produces(rankingProducts)

        assertThat(result).containsExactly(
            BrandContinent(Continent.getContinentFromCountry(Country.USA)),
            BrandContinent(Continent.getContinentFromCountry(Country.FRA)),
        )
    }

    @Test
    fun `produces null continent when brand is not found`() {
        val brandToken1: Token<TokenType.BRAND> = "b_123".toToken()
        val brandToken2: Token<TokenType.BRAND> = "b_unknown".toToken()
        val searchBrand1 = SearchBrand.createForTests(
            token = brandToken1,
            basedInCountry = Country.USA,
        )
        val rankingProducts = listOf(
            RankingProduct.createForTests(brandToken = brandToken1),
            RankingProduct.createForTests(brandToken = brandToken2),
        )

        every {
            brandsCache.getSearchBrands(setOf(brandToken1, brandToken2))
        } returns mapOf(
            brandToken1 to searchBrand1,
        )

        val result = producer.produces(rankingProducts)

        assertThat(result).containsExactly(
            BrandContinent(Continent.getContinentFromCountry(Country.USA)),
            BrandContinent(null),
        )
    }
}
```

### Item producer with Clock (time-dependent)

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class IsNewBrandProducerTest {
    private val brandsCache = mockk<ActiveSearchBrandsCache>()
    private val clock = TestClock()
    private val producer = IsNewBrandProducer(brandsCache, clock)

    @Test
    fun `produces is new brand flags`() {
        val now = DateTime.parse("2024-01-15T12:00:00Z")
        clock.setNow(now)

        val brandToken1: Token<TokenType.BRAND> = "b_123".toToken()
        val brandToken2: Token<TokenType.BRAND> = "b_456".toToken()
        val newBrand = SearchBrand.createForTests(
            token = brandToken1,
            firstActiveAt = DateTime.parse("2024-01-08T12:00:00Z").millis,
        )
        val oldBrand = SearchBrand.createForTests(
            token = brandToken2,
            firstActiveAt = DateTime.parse("2023-01-01T12:00:00Z").millis,
        )
        val rankingProducts = listOf(
            RankingProduct.createForTests(brandToken = brandToken1),
            RankingProduct.createForTests(brandToken = brandToken2),
        )

        every {
            brandsCache.getSearchBrands(setOf(brandToken1, brandToken2))
        } returns mapOf(
            brandToken1 to newBrand,
            brandToken2 to oldBrand,
        )

        val result = producer.produces(rankingProducts)

        assertThat(result).containsExactly(
            IsNewBrand(true),
            IsNewBrand(false),
        )
    }

    @Test
    fun `produces null when brand is not found`() {
        clock.setNow(DateTime.parse("2024-01-15T12:00:00Z"))

        val brandToken: Token<TokenType.BRAND> = "b_unknown".toToken()
        val rankingProducts = listOf(
            RankingProduct.createForTests(brandToken = brandToken),
        )

        every {
            brandsCache.getSearchBrands(setOf(brandToken))
        } returns emptyMap()

        val result = producer.produces(rankingProducts)

        assertThat(result).containsExactly(IsNewBrand(null))
    }
}
```

---

## Request producer tests

### Simple request producer (from RankingSessionData)

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class EntryPointQueryProducerTest {
    private val producer = EntryPointQueryProducer()

    @Test
    fun `produces entry point query from ranking session data`() {
        val rankingSessionData = mockk<RankingSessionData>()
        every { rankingSessionData.entryPointQuery } returns "summer dresses"

        val result = producer.produces(rankingSessionData)

        assertThat(result).isEqualTo(EntryPointQuery("summer dresses"))
    }

    @Test
    fun `produces null entry point query when not available`() {
        val rankingSessionData = mockk<RankingSessionData>()
        every { rankingSessionData.entryPointQuery } returns null

        val result = producer.produces(rankingSessionData)

        assertThat(result).isEqualTo(EntryPointQuery(null))
    }
}
```

### Request producer with injected dependency

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class GoogleStoreTypeProducerTest {
    private val googleStoreTypeFetcher = mockk<RetailerGoogleStoreTypeFetcher>()
    private val producer = GoogleStoreTypeProducer(googleStoreTypeFetcher)

    @Test
    fun `produces google store type from ranking session data`() {
        val retailerToken: Token<TokenType.RETAILER> = "r_123".toToken()
        val rankingSessionData = mockk<RankingSessionData>()
        every { rankingSessionData.retailerToken } returns retailerToken
        every { googleStoreTypeFetcher.getGoogleStoreType(retailerToken) } returns "boutique"

        val result = producer.produces(rankingSessionData)

        assertThat(result).isEqualTo(GoogleStoreType("boutique"))
    }

    @Test
    fun `produces null when retailer token is null`() {
        val rankingSessionData = mockk<RankingSessionData>()
        every { rankingSessionData.retailerToken } returns null

        val result = producer.produces(rankingSessionData)

        assertThat(result).isEqualTo(GoogleStoreType(null))
    }

    @Test
    fun `produces null when fetcher returns null`() {
        val retailerToken: Token<TokenType.RETAILER> = "r_123".toToken()
        val rankingSessionData = mockk<RankingSessionData>()
        every { rankingSessionData.retailerToken } returns retailerToken
        every { googleStoreTypeFetcher.getGoogleStoreType(retailerToken) } returns null

        val result = producer.produces(rankingSessionData)

        assertThat(result).isEqualTo(GoogleStoreType(null))
    }
}
```

---

## Qualifier-based producer tests

When testing producers that use `@CurrentProduct` or `@LastNux`, test
both the non-null and null input cases.

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class CurrentProductTokenProducerTest {
    private val producer = CurrentProductTokenProducer()

    @Test
    fun `produces current product token from ranking product`() {
        val currentProduct = RankingProduct.createForTests(
            token = "p_123".toToken(),
        )

        val result = producer.produces(currentProduct)

        assertThat(result).isEqualTo(CurrentProductToken("p_123"))
    }

    @Test
    fun `produces null when product is null`() {
        val result = producer.produces(null)

        assertThat(result).isEqualTo(CurrentProductToken(null))
    }

    @Test
    fun `produces null when product token is null`() {
        val currentProduct = RankingProduct.createForTests(token = null)

        val result = producer.produces(currentProduct)

        assertThat(result).isEqualTo(CurrentProductToken(null))
    }
}
```

---

## Embedding producer tests

```kotlin
@TagProductArea(ProductArea.RANKING)
internal class QueryRealTimeMLRV3EmbeddingProducerTest {
    private val producer = QueryRealTimeMLRV3EmbeddingProducer()

    @Test
    fun `produces embedding from query process results`() {
        val embedding = Embedding(listOf(0.1f, 0.2f, 0.3f))
        val future = CompletableFuture.completedFuture(embedding)
        val queryProcessResults = mockk<QueryProcessResults>()
        every { queryProcessResults.queryEmbeddingFeatureFutures } returns mapOf(
            OfflineFloatArrayFeatureName.QUERY_TEXT_DEEP_TEXT_MLR_V3_EMBEDDING
                .featureName() to future,
        )

        val result = producer.produces(queryProcessResults)

        assertThat(result).isEqualTo(QueryRealTime_MLRV3Embedding(embedding))
    }

    @Test
    fun `produces null when query process results is null`() {
        val result = producer.produces(null)

        assertThat(result).isEqualTo(QueryRealTime_MLRV3Embedding(null))
    }

    @Test
    fun `produces null when embedding future is not present`() {
        val queryProcessResults = mockk<QueryProcessResults>()
        every { queryProcessResults.queryEmbeddingFeatureFutures } returns emptyMap()

        val result = producer.produces(queryProcessResults)

        assertThat(result).isEqualTo(QueryRealTime_MLRV3Embedding(null))
    }
}
```

---

## Test utilities

Key test utilities used across producer tests:

- `RankingProduct.createForTests(...)` — factory for test ranking products
  (from `com.faire.ranking.createForTests`)
- `SearchBrand.createForTests(...)` — factory for test search brands
  (from `com.faire.search.brands.createForTests`)
- `TestClock` — test clock from `com.faire.core.time.TestClock`
- `"token_value".toToken()` — token factory from `com.faire.common.toToken`
- `mockk<T>()` — MockK mock creation
- `every { ... } returns ...` — MockK stubbing
