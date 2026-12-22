package com.faire.layout.category_page

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.HOME_LIVING_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.PET_PATH_IDENTIFIER
import com.faire.category.LayoutCategoryTreeTestHelper
import com.faire.category.LayoutCategoryTreeTestHelper.NewCategoryInfo
import com.faire.category.NavigationTreeTestFixtures
import com.faire.category.navigation.invalidateAllNavigationTreeCachesForTests
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.TestCacheInvalidator
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.DynamicCategoryPageLayoutRecommendersRankingValues
import com.faire.layout.LayoutSetting
import com.faire.layout.TestSetupHelper
import com.faire.layout.data_providers.TrendingC3sByC2DynamoBackedDataProvider
import com.faire.layout.generation.CategoryPageLayoutCalculatorJob
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.products.taxonomy.getCategoryTreeNodeOrNull
import com.faire.products.taxonomy.updateCategoryTreeNode
import com.faire.proto.data.Brand
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.Product
import com.faire.recommendations.data_providers.TrendingC2sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingC3sByC1DynamoBackendDataProvider
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.Companion.DEFAULT_RETAILER_TOKEN
import com.faire.recommendations.data_providers.TrendingCategoriesDynamoBackendDataProvider.RetailerCategoryKey
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

@Singleton
internal class LayoutCompilerCategoryPageTestHelper @Inject internal constructor(
    private val testSetupHelper: TestSetupHelper,
    private val retailerUserTesterFactory: RetailerUserTester.Factory,
    private val categoryTreeTestHelper: LayoutCategoryTreeTestHelper,
    private val cacheInvalidator: TestCacheInvalidator,
    private val clock: TestClock,
    private val jobPublisher: TestJobPublisher,
    private val dataProviderTester: DataProviderTester,
    private val settingsMutator: SettingsMutator,
    private val testSearchServiceClient: TestSearchServiceClient,
    private val taskRunner: TestTaskRunner,
    private val trendingC2sByC1DynamoBackendDataProvider: TrendingC2sByC1DynamoBackendDataProvider,
    private val trendingC3sByC1DynamoBackendDataProvider: TrendingC3sByC1DynamoBackendDataProvider,
    private val trendingC3sByC2DynamoBackedDataProvider: TrendingC3sByC2DynamoBackedDataProvider,
    private val componentRecommenderDataDynamoProvider: ComponentRecommenderDataDynamoProvider,
) {
    private data class RootCategorySeed(
        val pathIdentifier: String,
        val displayName: String,
    )

    private val baseRootCategories = listOf(
        RootCategorySeed(pathIdentifier = CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER, displayName = "Apparel"),
        RootCategorySeed(pathIdentifier = CategoryPathIdentifiers.ACCESSORIES_PATH_IDENTIFIER, displayName = "Accessories"),
        RootCategorySeed(pathIdentifier = CategoryPathIdentifiers.FOOTWEAR_PATH_IDENTIFIER, displayName = "Footwear"),
        RootCategorySeed(pathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER, displayName = "Food & Drink"),
        RootCategorySeed(pathIdentifier = HOME_LIVING_PATH_IDENTIFIER, displayName = "Home & Living"),
        RootCategorySeed(pathIdentifier = PET_PATH_IDENTIFIER, displayName = "Pets"),
        RootCategorySeed(pathIdentifier = CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER, displayName = "Women"),
        RootCategorySeed(pathIdentifier = CategoryPathIdentifiers.KIDS_BABY_PATH_IDENTIFIER, displayName = "Kids & Baby"),
    )

    fun setupApparelC1Tree() {
        ensureBaseRootCategoryNodes()

        // The default test seeding already creates the core category tree.
        // Only add category nodes that are missing for this test flow.
        val womenApparelTypeToken1 = testSetupHelper.createTaxonomyType("Skirt - Women's").token.id
        val womenApparelTypeToken2 = testSetupHelper.createTaxonomyType("Evening Dress - Women's").token.id
        categoryTreeTestHelper.createAndActivateCategories(
            NewCategoryInfo(
                displayName = "Baby Apparel",
                parentPathIdentifier = CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER,
            ),
            NewCategoryInfo(
                displayName = "Bottomwear",
                parentPathIdentifier = CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER,
                typeTokens = listOf(womenApparelTypeToken1),
            ),
            NewCategoryInfo(
                displayName = "Dress",
                parentPathIdentifier = CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER,
                typeTokens = listOf(womenApparelTypeToken2),
            ),
        )

        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = CategoryPathIdentifiers.APPAREL_WOMENS_APPAREL_PATH_IDENTIFIER,
            displayNameByLocaleId = mapOf(ENGLISH to "Women"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = CategoryPathIdentifiers.APPAREL_MENS_APPAREL_PATH_IDENTIFIER,
            displayNameByLocaleId = mapOf(ENGLISH to "Men"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = CategoryPathIdentifiers.APPAREL_KIDS_APPAREL_PATH_IDENTIFIER,
            displayNameByLocaleId = mapOf(ENGLISH to "Kids"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = CategoryPathIdentifiers.APPAREL_BABY_APPAREL_PATH_IDENTIFIER,
            displayNameByLocaleId = mapOf(ENGLISH to "Baby"),
            active = true,
        )

        val accessoriesTypeToken1 = testSetupHelper.createTaxonomyType("Sunglasses - Women's").token.id
        val accessoriesTypeToken2 = testSetupHelper.createTaxonomyType("Straw Hats - Women's").token.id
        categoryTreeTestHelper.createAndActivateCategories(
            NewCategoryInfo(
                displayName = "Men's Accessories",
                parentPathIdentifier = "accessories",
            ),
            NewCategoryInfo(
                displayName = "Kid's Accessories",
                parentPathIdentifier = "accessories",
            ),
            NewCategoryInfo(
                displayName = "Baby Accessories",
                parentPathIdentifier = "accessories",
            ),
            NewCategoryInfo(
                displayName = "Facewear",
                parentPathIdentifier = "accessories|womens_accessories",
                typeTokens = listOf(accessoriesTypeToken1),
            ),
            NewCategoryInfo(
                displayName = "Hats",
                parentPathIdentifier = "accessories|womens_accessories",
                typeTokens = listOf(accessoriesTypeToken2),
            ),
        )

        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = "accessories|womens_accessories",
            displayNameByLocaleId = mapOf(ENGLISH to "Women"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = "accessories|mens_accessories",
            displayNameByLocaleId = mapOf(ENGLISH to "Men"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = "accessories|kids_accessories",
            displayNameByLocaleId = mapOf(ENGLISH to "Kids"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = "accessories|baby_accessories",
            displayNameByLocaleId = mapOf(ENGLISH to "Baby"),
            active = true,
        )

        testSetupHelper.createTaxonomyType("Sneakers - Women's")
        val footwearTypeToken2 = testSetupHelper.createTaxonomyType("Rain Boots - Women's").token.id
        categoryTreeTestHelper.createAndActivateCategories(
            NewCategoryInfo(
                displayName = "Men's Footwear",
                parentPathIdentifier = "footwear",
            ),
            NewCategoryInfo(
                displayName = "Boots",
                parentPathIdentifier = "footwear|womens_footwear",
                typeTokens = listOf(footwearTypeToken2),
            ),
        )

        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = "footwear|womens_footwear",
            displayNameByLocaleId = mapOf(ENGLISH to "Women"),
            active = true,
        )
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = "footwear|mens_footwear",
            displayNameByLocaleId = mapOf(ENGLISH to "Men"),
            active = true,
        )

        // Layout test bootstrapping does not guarantee root navigation nodes exist.
        // Seed the C1 roots expected by category-page validators.
        ensureRootNavigationNode(CategoryPathIdentifiers.APPAREL_PATH_IDENTIFIER, "Apparel")
        ensureRootNavigationNode(CategoryPathIdentifiers.ACCESSORIES_PATH_IDENTIFIER, "Accessories")
        ensureRootNavigationNode(CategoryPathIdentifiers.FOOTWEAR_PATH_IDENTIFIER, "Footwear")
        setupShowroomBranch()

        val flourTaxonomyToken = testSetupHelper.createTaxonomyType("Flour").token.id
        categoryTreeTestHelper.createAndActivateCategories(
            NewCategoryInfo(
                displayName = "Food",
                parentPathIdentifier = FOOD_BEVERAGE_PATH_IDENTIFIER,
            ),
            NewCategoryInfo(
                displayName = "Flour",
                parentPathIdentifier = "food_drink|food",
                typeTokens = listOf(flourTaxonomyToken),
            ),
        )

        // Ensure subsequent recommender generation sees the tree mutations done in test setup.
        cacheInvalidator.invalidateAllNavigationTreeCachesForTests()
    }

    private fun ensureRootNavigationNode(pathIdentifier: String, displayName: String) {
        if (testSetupHelper.getActiveNavigationTreeNodeOrNull(pathIdentifier) != null) {
            return
        }
        val backingCategoryToken = testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(pathIdentifier)?.token
        val backingCategoryTokens = if (backingCategoryToken != null) {
            setOf(backingCategoryToken)
        } else {
            setOf()
        }
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = pathIdentifier,
            displayName = displayName,
            filters = setOf(),
            backingCategoryTokens = backingCategoryTokens,
        )
    }

    private fun ensureBaseRootCategoryNodes() {
        for (seed in baseRootCategories) {
            ensureRootCategoryTreeNode(
                pathIdentifier = seed.pathIdentifier,
                displayName = seed.displayName,
            )
        }
    }

    private fun ensureRootCategoryTreeNode(pathIdentifier: String, displayName: String) {
        if (testSetupHelper.serviceEventFixture.getCategoryTreeNodeOrNull(pathIdentifier) != null) {
            return
        }
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = displayName,
            treeLevel = 1,
            withLocaleKeysForLocalizedData = setOf(ENGLISH),
        )
    }

    private fun setupShowroomBranch() {
        val showroomBranch = NavigationTreeTestFixtures.getShowroomBranch()
        testSetupHelper.createNavigationTreeNodes(showroomBranch.nodes)
        val navigationCriteriaToPaths = showroomBranch.navigationCriteriaToPaths ?: return
        testSetupHelper.createCategoryNavigationCriteria(
            criteria = navigationCriteriaToPaths.first,
            pathIdentifiers = navigationCriteriaToPaths.second,
        )
    }

    fun makeTopBrands(
        primaryCategory: Brand.PrimaryCategory,
        buyingRetailer: RetailerUserTester? = null,
        taxonomyType: String? = null,
        numOfBrands: Int = 2,
        basedInCountry: Country? = null,
        firstOrderMinimumAmountCents: Long? = null,
        submitOrder: Boolean = true,
    ): List<String> {
        if (submitOrder) requireNotNull(buyingRetailer)
        return (1..numOfBrands).map { brandScore ->
            val brandEvent = testSetupHelper.createBrand(
                primaryCategory = primaryCategory,
                firstOrderMinimumAmountCents = firstOrderMinimumAmountCents ?: 100_00L,
                score = brandScore.toLong(),
                basedInCountry = basedInCountry,
            )
            val brandToken = brandEvent.token
            val product = testSetupHelper.createProductForBrand(
                brandToken = brandToken,
                taxonomyType = taxonomyType,
            )
            if (submitOrder) {
                repeat(brandScore) {
                    clock.advance(1, TimeUnit.MINUTES)
                    buyingRetailer!!.orderProduct(
                        productToken = product.token,
                        brandToken = brandToken,
                    )
                }
            }
            brandToken.id
        }.reversed()
    }

    fun makeTwoOfEachProductForBrand(brand: Brand): List<Product> {
        val brandToken = brand.token!!.toToken<BRAND>()

        val apparelProduct1 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Skirt - Women's",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "apparel|womens_apparel|bottomwear",
            productTokens = listOf(apparelProduct1.token!!.toToken()),
        )
        val apparelProduct2 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Evening Dress - Women's",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "apparel|womens_apparel|dress",
            productTokens = listOf(apparelProduct2.token!!.toToken()),
        )

        val accessoriesProduct1 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Sunglasses - Women's",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "accessories|womens_accessories|facewear",
            productTokens = listOf(accessoriesProduct1.token!!.toToken()),
        )
        val accessoriesProduct2 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Straw Hats - Women's",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "accessories|womens_accessories|hats",
            productTokens = listOf(accessoriesProduct2.token!!.toToken()),
        )

        val footwearProduct1 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Sneakers - Women's",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "footwear|womens_footwear|shoes",
            productTokens = listOf(footwearProduct1.token!!.toToken()),
        )
        val footwearProduct2 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Rain Boots - Women's",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "footwear|womens_footwear|boots",
            productTokens = listOf(footwearProduct2.token!!.toToken()),
        )

        val foodDrinkProduct1 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Flour",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "food_drink|food|flour",
            productTokens = listOf(foodDrinkProduct1.token!!.toToken()),
        )
        val foodDrinkProduct2 = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            taxonomyType = "Coffee Beans",
        ).toProduct()
        searchServiceProductOverride(
            categoryPathIdentifier = "",
            productTokens = listOf(foodDrinkProduct2.token!!.toToken()),
        )

        return listOf(
            apparelProduct1,
            apparelProduct2,
            accessoriesProduct1,
            accessoriesProduct2,
            footwearProduct1,
            footwearProduct2,
            foodDrinkProduct1,
            foodDrinkProduct2,
        )
    }

    fun basicApparelCategoryPageSetup(apparelUser: RetailerUserTester) {
        setupApparelC1Tree()
        val apparelBrandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.APPAREL,
            basedInCountry = Country.USA,
        )
        testSearchServiceClient.overrideBrands(
            categoryPathIdentifier = "apparel",
            brandTokens = listOf(apparelBrandEvent.token),
            newBrands = true,
        )
        val footwearBrandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.FOOTWEAR,
            basedInCountry = Country.USA,
        )
        testSearchServiceClient.overrideBrands(
            categoryPathIdentifier = "footwear",
            brandTokens = listOf(footwearBrandEvent.token),
            newBrands = true,
        )
        val accessoriesBrandEvent = testSetupHelper.createBrand(
            primaryCategory = Brand.PrimaryCategory.ACCESSORIES,
            basedInCountry = Country.USA,
        )
        testSearchServiceClient.overrideBrands(
            categoryPathIdentifier = "accessories",
            brandTokens = listOf(accessoriesBrandEvent.token),
            newBrands = true,
        )

        val productFromApparelBrand = makeTwoOfEachProductForBrand(apparelBrandEvent.toBrand()).first()
        val productFromFootwearBrand = makeTwoOfEachProductForBrand(footwearBrandEvent.toBrand()).first()
        val productFromAccessoriesBrand = makeTwoOfEachProductForBrand(accessoriesBrandEvent.toBrand()).first()
        val otherRetailer = retailerUserTesterFactory.create(country = Country.USA)
        otherRetailer.orderProduct(
            productToken = productFromApparelBrand.token!!.toToken(),
            brandToken = apparelBrandEvent.token,
        )
        otherRetailer.orderProduct(
            productToken = productFromFootwearBrand.token!!.toToken(),
            brandToken = footwearBrandEvent.token,
        )
        otherRetailer.orderProduct(
            productToken = productFromAccessoriesBrand.token!!.toToken(),
            brandToken = accessoriesBrandEvent.token,
        )

        runLayoutCalculatorTasks(apparelUser)
    }

    fun runLayoutCalculatorTasks(retailerUser: RetailerUserTester, recommenderClassNames: Set<String>? = null) {
        val otherBrand = testSetupHelper.createBrand(
            firstActiveAt = clock.currentDateTime(),
        )
        testSetupHelper.setBrandAudience(brandToken = otherBrand.token, isApparel = true)

        clock.advance(2, TimeUnit.DAYS)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        clock.advance(1, TimeUnit.HOURS)
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        runRetailerLayoutCalculator(
            retailerToken = retailerUser.token.id,
            recommenderClassNames = recommenderClassNames,
        )
    }

    fun setupCategoryPageLayoutTest() {
        addMissingToThreeLevelTree()
        setupProducts()
        setupTrendingCategoriesInDynamo()
        configureDefaultCategoryPageLayoutSetting()
        normalizeDefaultCategoryLabels()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    fun normalizeDefaultCategoryLabels() {
        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = HOME_LIVING_PATH_IDENTIFIER,
            displayNameByLocaleId = mapOf(ENGLISH to "Home & Living"),
            active = true,
        )
    }

    private fun runRetailerLayoutCalculator(
        retailerToken: String,
        recommenderClassNames: Set<String>? = null,
    ) {
        for (recommenderClassName in recommenderClassNames ?: setOf(null)) {
            jobPublisher.publish(
                CategoryPageLayoutCalculatorJob(
                    identifier = retailerToken,
                    recommenderClassesToUpdate = recommenderClassName,
                ),
            )
        }
    }

    fun addMissingToThreeLevelTree() {
        val collarTaxonomyType = testSetupHelper.createTaxonomyType("Collars").token.id
        val sweaterTaxonomyType = testSetupHelper.createTaxonomyType("Dog Sweater").token.id
        val petPathId = "pets"
        val dogsPathId = "pets|dogs"

        categoryTreeTestHelper.createAndActivateCategories(
            NewCategoryInfo(
                displayName = "Pets",
            ),
            NewCategoryInfo(
                displayName = "Cats",
                parentPathIdentifier = petPathId,
            ),
            NewCategoryInfo(
                displayName = "Dogs",
                parentPathIdentifier = petPathId,
            ),
            NewCategoryInfo(
                displayName = "Other Pets",
                parentPathIdentifier = petPathId,
            ),
            NewCategoryInfo(
                displayName = "Cat Treats",
                parentPathIdentifier = "pets|cats",
            ),
            NewCategoryInfo(
                displayName = "Cleaning & Potty",
                parentPathIdentifier = dogsPathId,
            ),
            NewCategoryInfo(
                displayName = "Clothing & Accessories",
                parentPathIdentifier = dogsPathId,
                typeTokens = listOf(sweaterTaxonomyType),
            ),
            NewCategoryInfo(
                displayName = "Collars & Leashes",
                parentPathIdentifier = dogsPathId,
                typeTokens = listOf(collarTaxonomyType),
            ),
            NewCategoryInfo(
                displayName = "Dog Food",
                parentPathIdentifier = dogsPathId,
            ),
            NewCategoryInfo(
                displayName = "Misc Goods",
                parentPathIdentifier = "pets|other_pets",
            ),
            NewCategoryInfo(
                displayName = "Accessories",
                parentPathIdentifier = CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER,
            ),
            NewCategoryInfo(
                displayName = "Footwear",
                parentPathIdentifier = CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER,
            ),
            NewCategoryInfo(
                displayName = "Home Accents",
                parentPathIdentifier = "home_living",
            ),
            NewCategoryInfo(
                displayName = "Incense & Diffusers",
                parentPathIdentifier = "home_living|home_accents",
            ),
            NewCategoryInfo(
                displayName = "Sages & Smudges",
                parentPathIdentifier = "home_living|home_accents",
            ),
        )

        categoryTreeTestHelper.updateCategoryTreeNode(
            categoryPathIdentifier = HOME_LIVING_PATH_IDENTIFIER,
            displayNameByLocaleId = mapOf(ENGLISH to "Home & Living"),
            active = true,
        )
    }

    fun setupTrendingCategoriesInDynamo() {
        dataProviderTester.insertIntoDynamo(
            trendingC2sByC1DynamoBackendDataProvider,
            mapOf(
                RetailerCategoryKey(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    categoryPage = FOOD_BEVERAGE_PATH_IDENTIFIER,
                ) to listOf("food_drink|baking", "food_drink|beverages"),
                RetailerCategoryKey(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    categoryPage = HOME_LIVING_PATH_IDENTIFIER,
                ) to listOf("home_living|bath", "home_living|bedding", "home_living|garden_outdoor"),
                RetailerCategoryKey(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    categoryPage = PET_PATH_IDENTIFIER,
                ) to listOf("pets|dogs", "pets|cats"),
                RetailerCategoryKey(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    categoryPage = CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER,
                ) to listOf(CategoryPathIdentifiers.WOMEN_APPAREL_PATH_IDENTIFIER, "women|accessories"),
            ),
        )

        dataProviderTester.insertIntoDynamo(
            trendingC3sByC1DynamoBackendDataProvider,
            mapOf(
                RetailerCategoryKey(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    categoryPage = PET_PATH_IDENTIFIER,
                ) to listOf(
                    "pets|dogs|collars_leashes",
                    "pets|cats|cat_treats",
                    "pets|dogs|clothing_accessories",
                    "pets|dogs|cleaning_potty",
                ),
                RetailerCategoryKey(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    categoryPage = CategoryPathIdentifiers.WOMEN_PATH_IDENTIFIER,
                ) to listOf(
                    "women|apparel|activewear",
                    "women|accessories|anything",
                    CategoryPathIdentifiers.WOMEN_APPAREL_OUTERWEAR_PATH_IDENTIFIER,
                ),
            ),
        )

        dataProviderTester.insertIntoDynamo(
            dataProvider = trendingC3sByC2DynamoBackedDataProvider,
            keyToValue = mapOf(
                TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    pathIdentifier = "pets|dogs",
                ) to listOf(
                    "pets|dogs|collars_leashes",
                    "pets|dogs|clothing_accessories",
                    "pets|dogs|cleaning_potty",
                ),
                TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    pathIdentifier = "pets|cats",
                ) to listOf(
                    "pets|cats|cat_treats",
                ),
                TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    pathIdentifier = CategoryPathIdentifiers.WOMEN_APPAREL_PATH_IDENTIFIER,
                ) to listOf(
                    "women|apparel|activewear",
                    CategoryPathIdentifiers.WOMEN_APPAREL_OUTERWEAR_PATH_IDENTIFIER,
                ),
                TrendingC3sByC2DynamoBackedDataProvider.TrendingC3sByC2Key(
                    retailerToken = DEFAULT_RETAILER_TOKEN,
                    pathIdentifier = "food_drink|baking",
                ) to listOf(
                    "food_drink|baking|baking_ingredients",
                    "food_drink|baking|cake_decorations",
                ),
            ),
        )
    }

    fun configureDefaultCategoryPageLayoutSetting() {
        addRecommendersToDynamicCategoryPageLayoutConfig(
            DynamicCategoryPageLayoutRecommendersRankingValues.CORE_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION,
        )
    }

    fun configureApparelCategoryPageLayoutSetting() {
        addRecommendersToDynamicCategoryPageLayoutConfig(
            DynamicCategoryPageLayoutRecommendersRankingValues.APPAREL_RETAILER_CATEGORY_PAGE_LAYOUT_CONFIGURATION,
        )
    }

    fun addRecommendersToDynamicCategoryPageLayoutConfig(pathToRecommendersMap: Map<String, List<String>>) {
        settingsMutator.writeSingleValue(
            setting = LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION,
            value = pathToRecommendersMap,
        )
    }

    fun searchServiceProductOverride(categoryPathIdentifier: String, productTokens: List<Token<PRODUCT>>) {
        testSearchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf("sorting:newest"),
            results = productTokens,
        )
        testSearchServiceClient.overrideProducts(
            categoryPathIdentifier = categoryPathIdentifier,
            filterKeys = listOf("sorting:featured"),
            results = productTokens,
        )
    }

    fun mergeLayoutElement(element: LayoutElement) {
        val existingElements = componentRecommenderDataDynamoProvider.get(
            ComponentRecommenderDataDynamoProvider.Key(
                identifier = element.identifier!!,
                displayPage = element.displayPage!!.toComponentDisplayPage(),
                secondaryIdentifier = element.secondaryIdentifier ?: element.categoryPageIdentifier,
            ),
        )?.recommenderDataByClassName?.values?.asSequence()?.flatten()
            ?.filterIsInstance<LayoutElementRecommenderDataInterface>()
            ?.map { it.layoutElement }
            ?.toList()
            ?: listOf()
        val allElements = existingElements.filter { it.recommenderClassName == element.recommenderClassName } + element

        val recommenderData = allElements.map { it.toLayoutElementRecommenderData() }
        componentRecommenderDataDynamoProvider.merge(
            identifier = element.identifier!!,
            displayPage = element.displayPage!!.toComponentDisplayPage(),
            dataByRecommender = mapOf(element.recommenderClassName!! to recommenderData),
        )
    }

    fun refreshCategoryPageForRetailer(retailerUser: RetailerUserTester) {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        runRetailerLayoutCalculator(retailerToken = retailerUser.token.id)
    }

    private fun setupProducts() {
        for (productCategory in listOf(Brand.PrimaryCategory.PETS, Brand.PrimaryCategory.FOOD_DRINK)) {
            val brandEvent = testSetupHelper.createBrand(
                primaryCategory = productCategory,
                firstActiveAt = clock.currentDateTime(),
                basedInCountry = Country.USA,
            )
            testSearchServiceClient.overrideBrands(
                categoryPathIdentifier = productCategory.name.lowercase(),
                brandTokens = listOf(brandEvent.token),
                newBrands = true,
            )

            for (item in listOf(
                "Flour" to "food_drink|food|flour",
                "Collars" to "pets|dogs|collars_leashes",
                "Dog Sweater" to "pets|dogs|clothing_accessories",
            )) {
                val product = testSetupHelper.createProductForBrand(
                    brandToken = brandEvent.token,
                    taxonomyType = item.first,
                ).toProduct()
                searchServiceProductOverride(
                    categoryPathIdentifier = item.second,
                    productTokens = listOf(product.token!!.toToken()),
                )
            }
        }
    }
}

private fun BrandEvent.toBrand(): Brand {
    return Brand(
        token = this.token.id,
        name = this.name,
        active = this.active,
    )
}

private fun ProductEvent.toProduct(): Product {
    return Product(
        token = this.token.id,
        brandToken = this.brandToken.id,
    )
}
