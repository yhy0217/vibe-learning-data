package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.LayoutComponentTestModule
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.ProductSuggestionSource
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.RECENT_SEARCHES
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.TRENDING
import com.faire.proto.data.DismissSearchSuggestionRequest
import com.faire.proto.data.DismissSearchSuggestionRequest.DismissRecentBrandPageSearch
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE
import com.faire.proto.data.SearchSuggestionItem
import com.faire.proto.data.SearchSuggestionItem.ItemVariant
import com.faire.proto.data.TextDecorator
import com.faire.search.FaireSourceSuggestionCorpus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.BrandPageSearchSuggestionsResponse.Suggestion.SuggestionType.PRODUCT as PRODUCT_SUGGESTION

private const val PRODUCT_TOKEN_STR = "p_bpssprodtest"
private const val PRODUCT_NAME = "Soy Candle Jar"
private const val PRODUCT_IMAGE_URL = "https://cdn.example.com/product.jpg"
private const val RECENTLY_VIEWED_TOKEN = "p_bpssrecview"
private const val PREVIOUSLY_ORDERED_TOKEN = "p_bpssprevord"
private const val BESTSELLER_TOKEN = "p_bpssbest"
private const val NO_SOURCE_TOKEN = "p_bpssnosrc"
private const val MIXED_PRODUCT_TOKEN = "p_bpssmixempty"
private const val REFERRER_PRODUCT_TOKEN = "p_bpssprodref"
private const val TYPEAHEAD_QUERY = "candle"
private const val EMPTY_QUERY = ""
private const val REFERRER_REQUEST_ID = "requestId"
private const val REF_BRAND_PARAM = "refB="
private const val REF_REQUEST_ID_PARAM = "refReqId="
private const val REF_TYPE_PARAM = "refType="
private const val REF_SOURCE_PARAM = "refS="

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionItemProducersTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(LayoutComponentTestModule(installSettingsModules = true))
        }
    }

    @Inject
    private lateinit var partitioner: BrandPageSearchSuggestionTypePartitioner

    @Inject
    private lateinit var recentProducer: BrandPageSearchSuggestionRecentSearchesProducer

    @Inject
    private lateinit var trendingProducer: BrandPageSearchSuggestionTrendingSearchesProducer

    @Inject
    private lateinit var productsProducer: BrandPageSearchSuggestionProductsProducer

    private val brandToken: Token<BRAND> = Token.generate()
    private val productToken: Token<PRODUCT> = Token.generate()

    private fun partition(response: GetBrandPageSearchSuggestionsSduiResponse): BrandPageSearchSuggestions {
        return partitioner.produce(response)
    }

    @Test
    fun `recent trending and product producers return empty for empty response`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse()
        val partitioned = partition(response)

        assertThat(recentProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY)).isEmpty()
        assertThat(trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY)).isEmpty()
        assertThat(
            productsProducer.produce(
                brandToken,
                partitioned,
                response,
                TYPEAHEAD_QUERY,
                Result.success(mapOf()),
                Result.success(mapOf()),
            ),
        ).isEmpty()
    }

    @Test
    fun `product suggestion maps to product item with image navigate link and variant`() {
        val productToken = PRODUCT_TOKEN_STR.toToken<PRODUCT>()
        val product = LayoutProduct(
            token = PRODUCT_TOKEN_STR,
            name = PRODUCT_NAME,
            images = listOf(Image(url = PRODUCT_IMAGE_URL)),
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(
                    productToken = PRODUCT_TOKEN_STR,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.RECENTLY_VIEWED,
                ),
            ),
        )
        val partitioned = partition(response)

        with(
            productsProducer.produce(
                brandToken,
                partitioned,
                response,
                EMPTY_QUERY,
                Result.success(mapOf(productToken to product)),
                Result.success(mapOf()),
            ).single(),
        ) {
            assertThat(variant).isEqualTo(ItemVariant.PRODUCT)
            assertThat(eventId).isEqualTo(PRODUCT_TOKEN_STR)
            assertThat(dismissRequest).isNull()
            assertThat(surfaceToken)
                .isEqualTo(SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENTLY_VIEWED_PRODUCTS)
            assertThat(image).isNotNull()
            assertThat(image!!.imageElement!!.url).contains("product.jpg")
            val link = actions.single().navigate!!.link
            assertThat(link).contains("/product/$PRODUCT_TOKEN_STR")
            assertThat(link).contains("${REF_BRAND_PARAM}$brandToken")
            assertThat(link).doesNotContain(REF_REQUEST_ID_PARAM)
            assertThat(link).doesNotContain(REF_TYPE_PARAM)
        }
    }

    @Test
    fun `product surfaceToken maps each source type from SDUI suggestion`() {
        val recentlyViewedToken = RECENTLY_VIEWED_TOKEN.toToken<PRODUCT>()
        val previouslyOrderedToken = PREVIOUSLY_ORDERED_TOKEN.toToken<PRODUCT>()
        val bestsellerToken = BESTSELLER_TOKEN.toToken<PRODUCT>()
        val products = mapOf(
            recentlyViewedToken to LayoutProduct(token = RECENTLY_VIEWED_TOKEN, name = "Recently Viewed"),
            previouslyOrderedToken to LayoutProduct(token = PREVIOUSLY_ORDERED_TOKEN, name = "Previously Ordered"),
            bestsellerToken to LayoutProduct(token = BESTSELLER_TOKEN, name = "Bestseller"),
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(
                    productToken = RECENTLY_VIEWED_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.RECENTLY_VIEWED,
                ),
                Suggestion(
                    productToken = PREVIOUSLY_ORDERED_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.PREVIOUSLY_ORDERED,
                ),
                Suggestion(
                    productToken = BESTSELLER_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.BESTSELLER,
                ),
            ),
        )
        val partitioned = partition(response)
        val items = productsProducer.produce(
            brandToken,
            partitioned,
            response,
            EMPTY_QUERY,
            Result.success(products),
            Result.success(mapOf()),
        )

        assertThat(items.map { it.surfaceToken }).containsExactly(
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENTLY_VIEWED_PRODUCTS,
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_PREVIOUSLY_ORDERED_PRODUCTS,
            SearchRequestReferrerType.BRAND_PAGE_SEARCH_BESTSELLER_PRODUCTS,
        )
    }

    @Test
    fun `product surfaceToken is null when SDUI suggestion has no source`() {
        val noSourceToken = NO_SOURCE_TOKEN.toToken<PRODUCT>()
        val products = mapOf(
            noSourceToken to LayoutProduct(token = NO_SOURCE_TOKEN, name = "No Source Product"),
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(productToken = NO_SOURCE_TOKEN, suggestionType = PRODUCT_SUGGESTION),
            ),
        )
        val partitioned = partition(response)

        assertThat(
            productsProducer.produce(
                brandToken,
                partitioned,
                response,
                EMPTY_QUERY,
                Result.success(products),
                Result.success(mapOf()),
            ).single().surfaceToken,
        ).isNull()
    }

    @Test
    fun `product recent and trending lists populated from mixed response`() {
        val mixedProductToken = MIXED_PRODUCT_TOKEN.toToken<PRODUCT>()
        val products = mapOf(
            mixedProductToken to LayoutProduct(token = MIXED_PRODUCT_TOKEN, name = "Mixed Empty Product"),
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "recent q", suggestionType = RECENT_SEARCHES),
                Suggestion(query = "trending q", suggestionType = TRENDING),
                Suggestion(productToken = MIXED_PRODUCT_TOKEN, suggestionType = PRODUCT_SUGGESTION),
            ),
        )
        val partitioned = partition(response)

        assertThat(recentProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)).hasSize(1)
        assertThat(trendingProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)).hasSize(1)
        assertThat(
            productsProducer.produce(
                brandToken,
                partitioned,
                response,
                EMPTY_QUERY,
                Result.success(products),
                Result.success(mapOf()),
            ),
        ).hasSize(1)
    }

    @Test
    fun `recent and trending items use expected variants in empty state`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "recent candles", suggestionType = RECENT_SEARCHES),
                Suggestion(query = "trending candles", suggestionType = TRENDING),
            ),
            referrerForSearch = SearchRequestReferrer(referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE),
        )
        val partitioned = partition(response)

        val recentItems = recentProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)
        val trendingItems = trendingProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)

        assertThat(recentItems.single().variant).isEqualTo(ItemVariant.RECENT_SEARCH)
        assertThat(recentItems.single().dismissRequest).isEqualTo(
            DismissSearchSuggestionRequest(
                dismissBrandPageSearch = DismissRecentBrandPageSearch(
                    brandToken = brandToken.id,
                    query = "recent candles",
                ),
            ),
        )
        assertThat(trendingItems.single().variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
        assertThat(trendingItems.single().dismissRequest).isNull()
    }

    @Test
    fun `typeahead query yields recent items without dismiss and trending suggested variant`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "recent candles", suggestionType = RECENT_SEARCHES),
                Suggestion(query = "trending candles", suggestionType = TRENDING),
            ),
        )
        val partitioned = partition(response)

        val recentItems = recentProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY)
        val trendingItems = trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY)

        with(recentItems.single()) {
            assertThat(variant).isEqualTo(ItemVariant.RECENT_SEARCH)
            assertThat(image).isNull()
            assertThat(text!!.maxLines).isEqualTo(1)
            assertThat(dismissRequest).isNull()
        }
        with(trendingItems.single()) {
            assertThat(variant).isEqualTo(ItemVariant.SUGGESTED_SEARCH)
            assertThat(image).isNull()
            assertThat(text!!.maxLines).isEqualTo(1)
            assertThat(dismissRequest).isNull()
        }
    }

    @Test
    fun `typeahead navigation links for recent and trending`() {
        val recentQuery = "recentCandles"
        val trendingQuery = "trendingCandles"
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = recentQuery, suggestionType = RECENT_SEARCHES),
                Suggestion(query = trendingQuery, suggestionType = TRENDING),
            ),
        )
        val partitioned = partition(response)

        val recentItems = recentProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY)
        val trendingItems = trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY)

        assertItemNavigateLinkWithoutReferrerParams(recentItems.single(), recentQuery)
        assertItemNavigateLinkWithoutReferrerParams(trendingItems.single(), trendingQuery)
    }

    @Test
    fun `empty state navigation links for recent and trending`() {
        val recentQuery = "recentCandles"
        val trendingQuery = "trendingCandles"
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = recentQuery, suggestionType = RECENT_SEARCHES),
                Suggestion(query = trendingQuery, suggestionType = TRENDING),
            ),
        )
        val partitioned = partition(response)

        val recentItems = recentProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)
        val trendingItems = trendingProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)

        assertItemNavigateLinkWithoutReferrerParams(recentItems.single(), recentQuery)
        assertItemNavigateLinkWithoutReferrerParams(trendingItems.single(), trendingQuery)
    }

    @Test
    fun `encodes query into q param in navigation link for trending item`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "ocean reef", suggestionType = TRENDING)),
        )
        val partitioned = partition(response)

        val link = trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY).single()
            .actions.single().navigate!!.link
        assertThat(link).isEqualTo("/brand/$brandToken?fc=true&q=ocean%20reef")
    }

    @Test
    fun `Faire Source query suggestions navigate to the shop page`() {
        val faireSourceToken = FaireSourceSuggestionCorpus.BRAND_TOKEN
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "ocean reef", suggestionType = TRENDING)),
            referrerForSearch = SearchRequestReferrer(
                referrerRequestId = REFERRER_REQUEST_ID,
                referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE,
            ),
        )
        val partitioned = partition(response)

        val link = trendingProducer.produce(faireSourceToken, partitioned, response, TYPEAHEAD_QUERY).single()
            .actions.single().navigate!!.link
        assertThat(link).isEqualTo("/source?query=ocean%20reef")
    }

    @Test
    fun `Faire Source recent and trending items use Faire Source shop surfaceTokens`() {
        val faireSourceToken = FaireSourceSuggestionCorpus.BRAND_TOKEN
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "recent candles", suggestionType = RECENT_SEARCHES),
                Suggestion(query = "trending candles", suggestionType = TRENDING),
            ),
        )
        val partitioned = partition(response)

        val recentItems = recentProducer.produce(faireSourceToken, partitioned, response, EMPTY_QUERY)
        val trendingItems = trendingProducer.produce(faireSourceToken, partitioned, response, EMPTY_QUERY)

        assertThat(recentItems.single().surfaceToken)
            .isEqualTo(SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_RECENT_SEARCHES)
        assertThat(trendingItems.single().surfaceToken)
            .isEqualTo(SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_TOP_SEARCHES)
    }

    @Test
    fun `brand page recent and trending items keep brand page surfaceTokens`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "recent candles", suggestionType = RECENT_SEARCHES),
                Suggestion(query = "trending candles", suggestionType = TRENDING),
            ),
        )
        val partitioned = partition(response)

        val recentItems = recentProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)
        val trendingItems = trendingProducer.produce(brandToken, partitioned, response, EMPTY_QUERY)

        assertThat(recentItems.single().surfaceToken)
            .isEqualTo(SearchRequestReferrerType.BRAND_PAGE_SEARCH_RECENT_SEARCHES)
        assertThat(trendingItems.single().surfaceToken)
            .isEqualTo(SearchRequestReferrerType.BRAND_PAGE_SEARCH_TOP_SEARCHES)
    }

    @Test
    fun `Faire Source product surfaceToken maps each source type to its Faire Source shop value`() {
        val recentlyViewedToken = RECENTLY_VIEWED_TOKEN.toToken<PRODUCT>()
        val previouslyOrderedToken = PREVIOUSLY_ORDERED_TOKEN.toToken<PRODUCT>()
        val bestsellerToken = BESTSELLER_TOKEN.toToken<PRODUCT>()
        val typeaheadToken = REFERRER_PRODUCT_TOKEN.toToken<PRODUCT>()
        val products = mapOf(
            recentlyViewedToken to LayoutProduct(token = RECENTLY_VIEWED_TOKEN, name = "Recently Viewed"),
            previouslyOrderedToken to LayoutProduct(token = PREVIOUSLY_ORDERED_TOKEN, name = "Previously Ordered"),
            bestsellerToken to LayoutProduct(token = BESTSELLER_TOKEN, name = "Bestseller"),
            typeaheadToken to LayoutProduct(token = REFERRER_PRODUCT_TOKEN, name = "Typeahead"),
        )
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(
                    productToken = RECENTLY_VIEWED_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.RECENTLY_VIEWED,
                ),
                Suggestion(
                    productToken = PREVIOUSLY_ORDERED_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.PREVIOUSLY_ORDERED,
                ),
                Suggestion(
                    productToken = BESTSELLER_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.BESTSELLER,
                ),
                Suggestion(
                    productToken = REFERRER_PRODUCT_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.TYPEAHEAD,
                ),
            ),
        )
        val partitioned = partition(response)

        val items = productsProducer.produce(
            FaireSourceSuggestionCorpus.BRAND_TOKEN,
            partitioned,
            response,
            EMPTY_QUERY,
            Result.success(products),
            Result.success(mapOf()),
        )

        assertThat(items.map { it.surfaceToken }).containsExactly(
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_RECENTLY_VIEWED_PRODUCTS,
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_PREVIOUSLY_ORDERED_PRODUCTS,
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_BESTSELLER_PRODUCTS,
            SearchRequestReferrerType.FAIRE_SOURCE_SHOP_SEARCH_PRODUCTS_AUTOCOMPLETE,
        )
    }

    @Test
    fun `emphasizes non-matching segments and keeps match plain on trending`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "soy candle holder", suggestionType = TRENDING)),
        )
        val partitioned = partition(response)

        val textSegments = trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY).single()
            .text!!.slateTextSegments

        with(textSegments) {
            assertThat(this).hasSize(3)
            assertThat(map { it.content }).containsExactly("soy ", "candle", " holder")
            assertThat(this[0].decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(this[1].decorators).isEmpty()
            assertThat(this[2].decorators).containsExactly(TextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `emphasizes non-matching segments for multi-token query on trending`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "Sweater with Ruffle in Navy", suggestionType = TRENDING)),
        )
        val partitioned = partition(response)

        val textSegments = trendingProducer.produce(brandToken, partitioned, response, "ruffle swe").single()
            .text!!.slateTextSegments

        with(textSegments) {
            assertThat(map { it.content }).containsExactly("Swe", "ater with ", "Ruffle", " in Navy")
            assertThat(this[0].decorators).isEmpty()
            assertThat(this[1].decorators).containsExactly(TextDecorator.EMPHASIS)
            assertThat(this[2].decorators).isEmpty()
            assertThat(this[3].decorators).containsExactly(TextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `does not highlight when query is blank whitespace for trending`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "soy candle holder", suggestionType = TRENDING)),
        )
        val partitioned = partition(response)

        val textSegments = trendingProducer.produce(brandToken, partitioned, response, "   ").single()
            .text!!.slateTextSegments

        with(textSegments.single()) {
            assertThat(content).isEqualTo("soy candle holder")
            assertThat(decorators).isEmpty()
        }
    }

    @Test
    fun `falls back to plain text when suggestion has no query match`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "soy wax holder", suggestionType = TRENDING)),
        )
        val partitioned = partition(response)

        val textSegments = trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY).single()
            .text!!.slateTextSegments

        with(textSegments.single()) {
            assertThat(content).isEqualTo("soy wax holder")
            assertThat(decorators).isEmpty()
        }
    }

    @Test
    fun `includes refReqId and refType in navigation link when referrer is present`() {
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(Suggestion(query = "candles", suggestionType = TRENDING)),
            referrerForSearch = SearchRequestReferrer(
                referrerRequestId = REFERRER_REQUEST_ID,
                referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE,
            ),
        )
        val partitioned = partition(response)

        val link = trendingProducer.produce(brandToken, partitioned, response, TYPEAHEAD_QUERY).single()
            .actions.single().navigate!!.link
        with(link) {
            assertThat(this).contains("?fc=true&q=candles")
            assertThat(this).contains("${REF_REQUEST_ID_PARAM}$REFERRER_REQUEST_ID")
            assertThat(this).contains("${REF_TYPE_PARAM}SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE")
        }
    }

    @Test
    fun `product link includes refB refReqId and refType when referrer is present`() {
        val referrerProductToken = REFERRER_PRODUCT_TOKEN.toToken<PRODUCT>()
        val product = LayoutProduct(
            token = REFERRER_PRODUCT_TOKEN,
            name = "Referrer Product",
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(productToken = REFERRER_PRODUCT_TOKEN, suggestionType = PRODUCT_SUGGESTION),
            ),
            referrerForSearch = SearchRequestReferrer(
                referrerRequestId = REFERRER_REQUEST_ID,
                referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE,
            ),
        )
        val partitioned = partition(response)

        val link = productsProducer.produce(
            brandToken,
            partitioned,
            response,
            EMPTY_QUERY,
            Result.success(mapOf(referrerProductToken to product)),
            Result.success(mapOf()),
        ).single()
            .actions.single().navigate!!.link
        with(link) {
            assertThat(this).contains("/product/$REFERRER_PRODUCT_TOKEN")
            assertThat(this).contains("${REF_BRAND_PARAM}$brandToken")
            assertThat(this).contains("${REF_REQUEST_ID_PARAM}$REFERRER_REQUEST_ID")
            assertThat(this).contains("${REF_TYPE_PARAM}SUGGESTIONS_BRAND_PAGE_SEARCH_EMPTY_STATE")
            assertThat(this).contains("bS=SUGGESTIONS")
        }
    }

    @Test
    fun `typeahead product uses products autocomplete referrer for surfaceToken and response referrer for navigation link`() {
        val referrerProductToken = REFERRER_PRODUCT_TOKEN.toToken<PRODUCT>()
        val product = LayoutProduct(
            token = REFERRER_PRODUCT_TOKEN,
            name = "Referrer Product",
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(
                    productToken = REFERRER_PRODUCT_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.TYPEAHEAD,
                ),
            ),
            referrerForSearch = SearchRequestReferrer(
                referrerRequestId = REFERRER_REQUEST_ID,
                referrerType = SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE,
            ),
        )
        val partitioned = partition(response)

        val item = productsProducer.produce(
            brandToken,
            partitioned,
            response,
            TYPEAHEAD_QUERY,
            Result.success(mapOf(referrerProductToken to product)),
            Result.success(mapOf()),
        ).single()

        with(item) {
            assertThat(surfaceToken).isEqualTo(
                SearchRequestReferrerType.BRAND_PAGE_SEARCH_PRODUCTS_AUTOCOMPLETE,
            )
            val link = actions.single().navigate!!.link
            assertThat(link).contains("/product/$REFERRER_PRODUCT_TOKEN")
            assertThat(link).contains("${REF_BRAND_PARAM}$brandToken")
            assertThat(link).contains("${REF_REQUEST_ID_PARAM}$REFERRER_REQUEST_ID")
            assertThat(link).contains("${REF_TYPE_PARAM}SUGGESTIONS_BRAND_PAGE_SEARCH_AUTOCOMPLETE")
        }
    }

    @Test
    fun `product link carries bQ with the typed words replaced by the matching product name words`() {
        val productToken = REFERRER_PRODUCT_TOKEN.toToken<PRODUCT>()
        val product = LayoutProduct(token = REFERRER_PRODUCT_TOKEN, name = "Goose Stuffy")
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(
                    productToken = REFERRER_PRODUCT_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.TYPEAHEAD,
                ),
            ),
        )

        val item = productsProducer.produce(
            brandToken,
            partition(response),
            response,
            "go",
            Result.success(mapOf(productToken to product)),
            Result.success(mapOf()),
        ).single()

        assertThat(item.actions.single().navigate!!.link).contains("bQ=goose")
    }

    @Test
    fun `product link has no bQ when the query is blank`() {
        val productToken = REFERRER_PRODUCT_TOKEN.toToken<PRODUCT>()
        val product = LayoutProduct(token = REFERRER_PRODUCT_TOKEN, name = "Goose Stuffy")
        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(
                    productToken = REFERRER_PRODUCT_TOKEN,
                    suggestionType = PRODUCT_SUGGESTION,
                    productSuggestionSource = ProductSuggestionSource.BESTSELLER,
                ),
            ),
        )

        val item = productsProducer.produce(
            brandToken,
            partition(response),
            response,
            "",
            Result.success(mapOf(productToken to product)),
            Result.success(mapOf()),
        ).single()

        assertThat(item.actions.single().navigate!!.link).doesNotContain("bQ=")
    }

    @Test
    fun `product item uses capitalized name when available`() {
        val uncapitalizedName = "soy candle jar"
        val capitalizedName = "Soy Candle Jar"
        val product = LayoutProduct(
            token = productToken.id,
            name = uncapitalizedName,
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(productToken = productToken.id, suggestionType = PRODUCT_SUGGESTION),
            ),
        )
        val partitioned = partition(response)

        val item = productsProducer.produce(
            brandToken,
            partitioned,
            response,
            EMPTY_QUERY,
            Result.success(mapOf(productToken to product)),
            Result.success(mapOf(productToken to capitalizedName)),
        ).single()
        assertThat(item.text!!.slateTextSegments.single().content).isEqualTo(capitalizedName)
    }

    @Test
    fun `product item falls back to product name when capitalized name is not available`() {
        val product = LayoutProduct(
            token = productToken.id,
            name = PRODUCT_NAME,
        )

        val response = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(productToken = productToken.id, suggestionType = PRODUCT_SUGGESTION),
            ),
        )
        val partitioned = partition(response)

        val item = productsProducer.produce(
            brandToken,
            partitioned,
            response,
            EMPTY_QUERY,
            Result.success(mapOf(productToken to product)),
            Result.success(mapOf()),
        ).single()
        assertThat(item.text!!.slateTextSegments.single().content).isEqualTo(PRODUCT_NAME)
    }

    private fun assertItemNavigateLinkWithoutReferrerParams(item: SearchSuggestionItem, expectedQuery: String) {
        assertThat(item.actions).hasSize(1)
        with(item.actions.single().navigate!!) {
            assertThat(link).contains("?fc=true&q=$expectedQuery")
            assertThat(link).doesNotContain(REF_SOURCE_PARAM)
            assertThat(link).doesNotContain(REF_REQUEST_ID_PARAM)
            assertThat(link).doesNotContain(REF_TYPE_PARAM)
        }
    }
}
