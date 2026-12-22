package com.faire.layout.actions.seo

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.data.provider.DataProviderTester
import com.faire.events.ImpressionTester
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.product_tiles.ProductTileSetting.RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201
import com.faire.proto.data.DiscoverPageFilteredSectionsRequest
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse
import com.faire.proto.data.DiscoverPageFilteredSectionsResponse.FilteredProductGrid
import com.faire.scenario.TestScenarioRunner
import com.faire.search.TestSearchServiceClient
import com.faire.seo.providers.combined.RelatedFilterKeysDynamoProvider
import com.faire.seo.schema.RelatedFilterKeys
import com.faire.seo.settings.ProductTypeLinkingSetting.MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.CategoryC4State
import com.faire.taxonomy.setCategoryC4State
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.DynamoDBSortKeyType
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.common.net.HttpHeaders.REFERER
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class GetDiscoverPageFilteredSectionsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var relatedFilterKeysDynamoProvider: RelatedFilterKeysDynamoProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var products: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingAssignmentRecorder.reset()
        anonymousUserTester = anonymousUserTesterFactory.create()
        settingsMutator.setCategoryC4State(CategoryC4State.FULLY_DISABLED)

        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            listOf("women|apparel|outerwear"),
            "Joggers & Jeans - Men",
        )
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            listOf("home_living|bath|bath_accessories"),
            "Bird Bath",
        )
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            listOf("women|apparel|jeans"),
            "Hats",
        )

        val brand = testSetupHelper.createBrand()
        brandToken = brand.token
        products = List(12) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }

        faireDynamoDBClient.createTable(
            tableName = "popular_queries_middle_sections",
            key = DynamoDBKeySchema(
                partitionKeyName = "canonical_query",
                sortKeyName = "locale",
                sortKeyType = DynamoDBSortKeyType.STRING,
            ),
        )

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:home_living",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("category:home_living"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("category:women"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )
    }

    @Test
    fun `null query returns no results`() {
        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = null),
            ).filteredProductGrids,
        ).isEmpty()
    }

    @Test
    fun `request with filters returns no results`() {
        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle", filters = "test"),
            ).filteredProductGrids,
        ).isEmpty()
    }

    @Test
    fun `request from paginated url returns no results`() {
        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(REFERER to "https://www.faire.com/discover/candle"),
        ) {
            assertThat(
                anonymousUserTester.getDiscoverPageFilteredSections(
                    DiscoverPageFilteredSectionsRequest(query = "candle"),
                ).filteredProductGrids,
            ).isNotEmpty()
        }

        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(REFERER to "https://www.faire.com/discover/candle?page=2"),
        ) {
            assertThat(
                anonymousUserTester.getDiscoverPageFilteredSections(
                    DiscoverPageFilteredSectionsRequest(query = "candle"),
                ).filteredProductGrids,
            ).isEmpty()
        }
    }

    @Test
    fun `request with non-http referrer scheme handles gracefully`() {
        // Android apps send android-app:// scheme referrers - should parse query params regardless of scheme
        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(REFERER to "android-app://com.example.app/discover/candle"),
        ) {
            // Should not throw and should return results (no page param, so not paginated)
            assertThat(
                anonymousUserTester.getDiscoverPageFilteredSections(
                    DiscoverPageFilteredSectionsRequest(query = "candle"),
                ).filteredProductGrids,
            ).isNotEmpty()
        }

        // android-app:// URLs with page param should be treated as paginated
        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(REFERER to "android-app://com.example.app/discover/candle?page=2"),
        ) {
            assertThat(
                anonymousUserTester.getDiscoverPageFilteredSections(
                    DiscoverPageFilteredSectionsRequest(query = "candle"),
                ).filteredProductGrids,
            ).isEmpty()
        }
    }

    @Test
    fun `first filter section products returned for first filter`() {
        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids
                .first()
                .productTiles.map { it.product?.token },
        ).containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
    }

    @Test
    fun `first filter section title returned for first filter`() {
        val anonymousUser = anonymousUserTesterFactory.create()
        assertThat(
            anonymousUser.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids.first().title,
        ).isEqualTo("Home Decor")

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "taxonomy_type:Bird Bath",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("taxonomy_type:Bird Bath"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        testSetupHelper.createTaxonomyType("Bird Bath")

        assertThat(
            anonymousUser.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids.first().title,
        ).isEqualTo("Bird Bath")
    }

    @Test
    fun `first filter section cta link returned for first filter`() {
        val response1 = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )
        assertThat(
            response1.filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Home%20Decor")

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "taxonomy_type:Joggers & Jeans - Men",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("taxonomy_type:Joggers & Jeans - Men"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )
        testSetupHelper.createTaxonomyType("Joggers & Jeans - Men")

        val response2 = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )
        assertThat(
            response2.filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Outerwear/product-type/joggers-jeans-men")
    }

    @Test
    fun `taxonomy type cta link points to product-type page regardless of query`() {
        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle holder", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "taxonomy_type:Joggers & Jeans - Men",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "candle holder",
            filterKeys = listOf("taxonomy_type:Joggers & Jeans - Men"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        testSetupHelper.createTaxonomyType("Joggers & Jeans - Men")

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle holder"),
            ).filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Outerwear/product-type/joggers-jeans-men")
    }

    @Test
    fun `taxonomy type cta link points to the first real C4 page when C4 nodes are visible`() {
        settingsMutator.setCategoryC4State(CategoryC4State.ENABLED_FOR_LOGGED_OUT)
        createC4Category(pathIdentifier = "women|apparel|outerwear|mens_joggers", englishDisplayName = "Mens Joggers")
        createC4Category(pathIdentifier = "women|apparel|jeans|mens_jeans", englishDisplayName = "Mens Jeans")
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            listOf("women|apparel|outerwear|mens_joggers", "women|apparel|jeans|mens_jeans"),
            "Joggers & Jeans - Men",
        )
        insertCandleHolderTaxonomyFilter()

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle holder"),
            ).filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Jeans/Mens%20Jeans")
    }

    @Test
    fun `taxonomy type grid is dropped when the linked real C4 is below the product count threshold`() {
        settingsMutator.setCategoryC4State(CategoryC4State.ENABLED_FOR_LOGGED_OUT)
        settingsMutator.writeSingleValue(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING, 12)
        createC4Category(pathIdentifier = "women|apparel|outerwear|mens_joggers", englishDisplayName = "Mens Joggers")
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            listOf("women|apparel|outerwear|mens_joggers"),
            "Joggers & Jeans - Men",
        )
        insertCandleHolderTaxonomyFilter()

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle holder"),
            ).filteredProductGrids.map { it.filterKey },
        ).containsExactly("category:women")
    }

    @Test
    fun `taxonomy type cta link skips a real C4 below the product count threshold`() {
        settingsMutator.setCategoryC4State(CategoryC4State.ENABLED_FOR_LOGGED_OUT)
        settingsMutator.writeSingleValue(MINIMUM_PRODUCT_TYPE_PRODUCT_AMOUNT_FOR_LINKING, 12)
        createC4Category(pathIdentifier = "women|apparel|jeans|slim_jeans", englishDisplayName = "Slim Jeans")
        createC4Category(pathIdentifier = "women|apparel|outerwear|track_pants", englishDisplayName = "Track Pants")
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
            listOf("women|apparel|jeans|slim_jeans", "women|apparel|outerwear|track_pants"),
            "Joggers & Jeans - Men",
        )
        searchServiceClient.overrideProducts(
            categoryPathIdentifier = "women|apparel|outerwear|track_pants",
            filterKeys = listOf("taxonomy_type:Joggers & Jeans - Men"),
            results = products.map { it.token },
        )
        insertCandleHolderTaxonomyFilter()

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle holder"),
            ).filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Outerwear/Track%20Pants")
    }

    @Test
    fun `taxonomy type grid is dropped when C4 nodes are visible but none is linked`() {
        settingsMutator.setCategoryC4State(CategoryC4State.ENABLED_FOR_LOGGED_OUT)
        insertCandleHolderTaxonomyFilter()

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle holder"),
            ).filteredProductGrids.map { it.filterKey },
        ).containsExactly("category:women")
    }

    @ParameterizedTest
    @ValueSource(strings = ["taxonomy_type:Dresses", "taxonomy_type:Dress - Women's"])
    fun `taxonomy filter resolves to its group by group name or by type name`(storedFilterKey: String) {
        testSetupHelper.createTaxonomyType(name = "Dress - Women's", cleanName = "Dress", groupName = "Dresses")
        testSetupHelper.createTaxonomyType(name = "Dress - Kids", cleanName = "Dress", groupName = "Dresses")
        testSetupHelper.linkCategoryTreeNodeToTaxonomyType(listOf("women|apparel|outerwear"), "Dress - Kids")
        insertTaxonomyFilter(
            query = "dress",
            storedFilterKey = storedFilterKey,
            searchFilterKey = "taxonomy_type:Dresses",
        )

        val grid = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "dress"),
        ).filteredProductGrids.first()

        with(grid) {
            assertThat(filterKey).isEqualTo(storedFilterKey)
            assertThat(title).isEqualTo("Dresses")
            assertThat(ctaLink).isEqualTo("/category/Women/subcategory/Apparel/Outerwear/product-type/dresses")
            assertThat(productTiles.map { it.product?.token })
                .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
        }
    }

    @Test
    fun `taxonomy grid is dropped when the filter matches no group or type`() {
        insertTaxonomyFilter(query = "dress", storedFilterKey = "taxonomy_type:Unknown Type")

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "dress"),
            ).filteredProductGrids.map { it.filterKey },
        ).containsExactly("category:women")
    }

    @Test
    fun `taxonomy grid title uses the group name translation`() {
        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = FRENCH,
            taxonomyType = "Hats",
            name = "fr_FR:Hats",
            groupName = "fr_FR:Hats group name",
            cleanName = "fr_FR:Hats clean name",
        )
        insertTaxonomyFilter(query = "hat", storedFilterKey = "taxonomy_type:Hats", localeKey = FRENCH)

        assertThat(getFrenchFilteredProductGrids(query = "hat").first().title).isEqualTo("fr_FR:Hats group name")
    }

    @Test
    fun `title and cta link is correct for localized user`() {
        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", FRENCH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:home_living",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )

        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(RequestInformation.LOCALE_OVERRIDE_HEADER_NAME to "fr"),
        ) {
            val response = anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids

            assertThat(response.first().title).isEqualTo("fr_FR:Home Decor")
            assertThat(response.first().ctaLink).isEqualTo("/category/Home%20Decor")

            assertThat(response[1].title).isEqualTo("fr_FR:Women")
            assertThat(response[1].ctaLink).isEqualTo("/category/Women")
        }

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", FRENCH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "taxonomy_type:Joggers & Jeans - Men",
                    secondRelatedFilterKey = "taxonomy_type:Hats",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("taxonomy_type:Joggers & Jeans - Men"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("taxonomy_type:Hats"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val joggerTaxonomy = testSetupHelper.createTaxonomyType("Joggers & Jeans - Men")
        val hatsTaxonomy = testSetupHelper.createTaxonomyType("Hats")

        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = FRENCH,
            taxonomyType = joggerTaxonomy.name,
            name = "fr_FR:Joggers & Jeans - Men",
        )

        testSetupHelper.createTaxonomyTypeLocalizedData(
            localeKey = FRENCH,
            taxonomyType = hatsTaxonomy.name,
            name = "fr_FR:Hats",
        )

        anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(RequestInformation.LOCALE_OVERRIDE_HEADER_NAME to "fr"),
        ) {
            val response = anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids

            assertThat(response.first().title).isEqualTo("fr_FR:Joggers & Jeans - Men")
            assertThat(response.first().ctaLink).isEqualTo(
                "/category/Women/subcategory/Apparel/Outerwear/product-type/joggers-jeans-men",
            )

            assertThat(response[1].title).isEqualTo("fr_FR:Hats")
            assertThat(response[1].ctaLink).isEqualTo(
                "/category/Women/subcategory/Apparel/Jeans/product-type/hats",
            )
        }
    }

    @Test
    fun `first filter section cta link returned for C2 and C3`() {
        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:women|apparel",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("category:women|apparel"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel")

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:women|apparel|outerwear",
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("category:women|apparel|outerwear"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids.first().ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Outerwear")
    }

    @Test
    fun `second filter section title returned for second filter`() {
        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1].title,
        ).isEqualTo("Women")

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:home_living",
                    secondRelatedFilterKey = "taxonomy_type:Bird Bath",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("taxonomy_type:Bird Bath"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        testSetupHelper.createTaxonomyType("Bird Bath")

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1].title,
        ).isEqualTo("Bird Bath")
    }

    @Test
    fun `second filter section products returned for second filter`() {
        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1]
                .productTiles.map { it.product?.token },
        ).containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
    }

    @Test
    fun `second filter section cta link returned for second filter`() {
        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1].ctaLink,
        ).isEqualTo("/category/Women")

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:home_living",
                    secondRelatedFilterKey = "taxonomy_type:Joggers & Jeans - Men",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("taxonomy_type:Joggers & Jeans - Men"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        testSetupHelper.createTaxonomyType("Joggers & Jeans - Men")

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1].ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Outerwear/product-type/joggers-jeans-men")
    }

    @Test
    fun `second filter section cta link returned for C2 and C3`() {
        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:home_living",
                    secondRelatedFilterKey = "category:women|apparel",
                ),
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("category:women|apparel"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1].ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel")

        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey("candle", LocaleKey.ENGLISH) to RelatedFilterKeys(
                    firstRelatedFilterKey = "category:home_living",
                    secondRelatedFilterKey = "category:women|apparel|outerwear",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        searchServiceClient.overrideProductsForQuery(
            query = "candle",
            filterKeys = listOf("category:women|apparel|outerwear"),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        assertThat(
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = "candle"),
            ).filteredProductGrids[1].ctaLink,
        ).isEqualTo("/category/Women/subcategory/Apparel/Outerwear")
    }

    @Test
    fun `filter sections include brand details`() {
        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )

        assertThat(
            response.filteredProductGrids[0].brandByToken.map { it.key },
        ).containsExactly(brandToken.id)
        assertThat(
            response.filteredProductGrids[1].brandByToken.map { it.key },
        ).containsExactly(brandToken.id)
    }

    @Test
    fun `impressions are recorded`() {
        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )
        val responseProductTokens = response.filteredProductGrids
            .flatMap { it.productTiles }
            .map { it.product!!.token }

        assertThat(response.requestId).isNotNull()
        assertThat(impressionTester.getImpressionRequests().single().requestId).isEqualTo(response.requestId)
        with(impressionTester.getProductImpressions()) {
            assertThat(map { it.productToken }).containsExactlyInAnyOrderElementsOf(responseProductTokens)
            assertThat(map { it.requestId }).allMatch { it == response.requestId }
        }
    }

    @Test
    fun `reviews are returned for products`() {
        testSetupHelper.createBrandReviewSummary(brandToken, totalReviews = 10, overallRating = 4.5f)
        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )

        response.filteredProductGrids.forEach { grid ->
            grid.productTiles.forEach { tile ->
                assertThat(tile.product?.avgBrandReviewRating).isEqualTo("4.5")
                assertThat(tile.product?.brandReviewCount).isEqualTo(10)
            }
        }
    }

    @Test
    fun `key is returned in api`() {
        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )
        val keys = response.filteredProductGrids.map { it.filterKey }

        assertThat(keys).containsExactly("category:home_living", "category:women")
    }

    @Test
    fun `DynamoDB provider handles missing filter keys gracefully when feature flag enabled`() {
        faireDynamoDBClient.putItem(
            tableName = "popular_queries_middle_sections",
            key = DynamoDBKey(
                partition = "canonical_query" to "candle",
                sort = "locale" to "ENG_USA",
            ),
            attributes = mapOf(),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()

        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )

        assertThat(response.filteredProductGrids).isEmpty()
    }

    @Test
    fun `logged-out visitor in treatment gets renderable tiles in every grid and is recorded`() {
        writeRenderableTileExperimentConfiguration()

        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle", includeRenderableProductTiles = true),
        )

        assertThat(response.filteredProductGrids).hasSize(2).allSatisfy { grid ->
            assertThat(grid.productTiles).hasSize(products.size)
            assertThat(grid.renderableProductTiles.map { it.metadata!!.productToken })
                .containsExactlyElementsOf(grid.productTiles.map { it.product!!.token })
            assertThat(grid.productTiles.map { it.product!!.impressionId }).doesNotContainNull()
            assertThat(grid.renderableProductTiles.map { it.metadata!!.loggingMetadata!!.impressionId })
                .containsExactlyElementsOf(grid.productTiles.map { it.product!!.impressionId })
            assertThat(grid.renderableProductTiles.map { it.brandInfo?.brandToken })
                .containsOnly(brandToken.id)
        }
        settingAssignmentRecorder.assertAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    @Test
    fun `logged-out visitor in control gets only legacy tiles`() {
        settingsMutator.writeSingleValue(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201, false)

        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle", includeRenderableProductTiles = true),
        )

        assertLegacyTilesOnly(response)
    }

    @Test
    fun `callers that do not ask for renderable tiles get only legacy tiles and are not assigned`() {
        writeRenderableTileExperimentConfiguration()

        val response = anonymousUserTester.getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle"),
        )

        assertLegacyTilesOnly(response)
        settingAssignmentRecorder.assertNoAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    @Test
    fun `signed-in retailer gets only legacy tiles and is not assigned`() {
        writeRenderableTileExperimentConfiguration()

        val response = retailerUserTesterFactory.create().getDiscoverPageFilteredSections(
            DiscoverPageFilteredSectionsRequest(query = "candle", includeRenderableProductTiles = true),
        )

        assertLegacyTilesOnly(response)
        settingAssignmentRecorder.assertNoAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    private fun writeRenderableTileExperimentConfiguration() {
        settingsMutator.writeConfiguration(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control(name = "control") {
                    value = false
                    ratio = percent(0)
                }
                treatment(name = "treatment") {
                    value = true
                    ratio = percent(100)
                }
            }
        }
    }

    private fun assertLegacyTilesOnly(response: DiscoverPageFilteredSectionsResponse) {
        assertThat(response.filteredProductGrids).hasSize(2).allSatisfy { grid ->
            assertThat(grid.productTiles).hasSize(products.size)
            assertThat(grid.renderableProductTiles).isEmpty()
        }
    }

    private fun createC4Category(pathIdentifier: String, englishDisplayName: String) {
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = englishDisplayName,
            treeLevel = 4,
            parentNodePathIdentifier = pathIdentifier.substringBeforeLast("|"),
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
    }

    private fun getFrenchFilteredProductGrids(query: String): List<FilteredProductGrid> {
        return anonymousUserTester.withRequestInformationOverride(
            headers = mapOf(RequestInformation.LOCALE_OVERRIDE_HEADER_NAME to "fr"),
        ) {
            anonymousUserTester.getDiscoverPageFilteredSections(
                DiscoverPageFilteredSectionsRequest(query = query),
            ).filteredProductGrids
        }
    }

    private fun insertCandleHolderTaxonomyFilter() {
        insertTaxonomyFilter(query = "candle holder", storedFilterKey = "taxonomy_type:Joggers & Jeans - Men")
    }

    private fun insertTaxonomyFilter(
        query: String,
        storedFilterKey: String,
        searchFilterKey: String = storedFilterKey,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ) {
        dataProviderTester.insertIntoDynamo(
            dataProvider = relatedFilterKeysDynamoProvider,
            keyToValue = mapOf(
                RelatedFilterKeysDynamoProvider.QueryLocaleKey(query, localeKey) to RelatedFilterKeys(
                    firstRelatedFilterKey = storedFilterKey,
                    secondRelatedFilterKey = "category:women",
                ),
            ),
        )
        relatedFilterKeysDynamoProvider.invalidateAll()
        for (filterKey in listOf(searchFilterKey, "category:women")) {
            searchServiceClient.overrideProductsForQuery(
                query = query,
                filterKeys = listOf(filterKey),
                productTokens = products.map { it.token },
                productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            )
        }
    }
}
