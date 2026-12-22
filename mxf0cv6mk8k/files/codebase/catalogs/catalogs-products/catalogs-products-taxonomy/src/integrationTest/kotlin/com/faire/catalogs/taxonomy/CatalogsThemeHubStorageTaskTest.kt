package com.faire.catalogs.taxonomy

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.taxonomy.task.ThemeHubStorageTask
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.product.HubAttributes.FATHERS_DAY_THEME
import com.faire.product.HubAttributes.HUB_THEME_ATTRIBUTE_NAME
import com.faire.product.HubAttributes.MOTHERS_DAY_THEME
import com.faire.product.HubAttributes.SUMMER_THEME
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductAttributeValueSource.THEME_HUB_AUTO_TAGGED
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource.ALL
import com.faire.proto.data.TaxonomyAttributeValue
import com.faire.proto.data.UserRole
import com.faire.tasks.TestTaskRunner
import com.faire.taxonomy.ExternalTagImportService
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CatalogsThemeHubStorageTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var externalTagImportServiceFactory: ExternalTagImportService.Factory

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productTaxonomyAttributeTestUtils: ProductTaxonomyAttributeTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productFetcher: CatalogProductFetcher

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var adminUser: AdminUserTester
    private lateinit var themeAttributeInfo: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var themeHubTagImportService: ExternalTagImportService
    private lateinit var bucket: String
    private lateinit var brand: BrandEvent
    private lateinit var product1: Product
    private lateinit var product2: Product

    @BeforeEach
    fun setup() {
        categoryTestUtils.createTaxonomiesForTest()
        adminUser = adminUserTesterFactory.create(
            additionalRoles = listOf(UserRole.TAXONOMY_EDITOR),
        )
        brand = brandBuilderProvider.get().build()
        product1 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        product2 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        val taxonomyType = product1.taxonomyType!!
        themeAttributeInfo = adminUser.createTaxonomyAttributeValues(
            attributeName = HUB_THEME_ATTRIBUTE_NAME,
            attributeValues = listOf(MOTHERS_DAY_THEME, FATHERS_DAY_THEME, SUMMER_THEME),
            dataSource = ALL,
        )
        adminUser.linkAttributeValuesToTaxonomyType(
            taxonomyType = taxonomyType,
            attributeToken = themeAttributeInfo.first.token!!,
            attributeValueTokens = themeAttributeInfo.second.map { it.token!! },
        )
        themeHubTagImportService = externalTagImportServiceFactory.create(
            ExternalTagImportService.ExternalTagImportServiceParams.CatalogsThemeHubsParams,
        )
        // Get s3 bucket
        bucket = S3Buckets.getDataScienceBucket(env)
        // Add brand attributes to the products
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product1, themeAttributeInfo.second)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product2, themeAttributeInfo.second)
    }

    @Test
    fun `ExternalTagImportService read input files and create results file for ThemeHub`() {
        val themeHubOutputTestFile = buildOutputTestLine("", "", listOf(""))

        s3Client.put(bucket, "theme-hub-tags/new_testFile1", themeHubOutputTestFile)
        s3Client.put(bucket, "theme-hub-tags/new_testFile2", themeHubOutputTestFile)
        themeHubTagImportService.getUpdateElementList()
        assertThat(s3Client.exists(bucket, "theme-hub-tags/new_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "theme-hub-tags/new_testFile2")).isTrue()
        assertThat(s3Client.exists(bucket, "theme-hub-tags/catalogs_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "theme-hub-tags/catalogs_testFile2")).isTrue()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `ExternalTagImportService logs warning when info is not found in file for ThemeHub`() {
        val themeHubOutputTestFile1 = "invalid format 1\ninvalid format 2"
        s3Client.put(bucket, "theme-hub-tags/new_testFile1", themeHubOutputTestFile1)

        val themeHubOutputTestFile2 = "invalid format 3"
        s3Client.put(bucket, "theme-hub-tags/new_testFile2", themeHubOutputTestFile2)

        TestWarningAppender.reset()

        themeHubTagImportService.getUpdateElementList()

        assertThat(
            TestWarningAppender.messages.filter {
                it.startsWith("ThemeHubTag could not find info when processing file")
            },
        ).containsExactlyInAnyOrder(
            "ThemeHubTag could not find info when processing file theme-hub-tags/new_testFile1 at line 1",
            "ThemeHubTag could not find info when processing file theme-hub-tags/new_testFile1 at line 2",
            "ThemeHubTag could not find info when processing file theme-hub-tags/new_testFile2 at line 1",
        )
    }

    @Test
    @RunJobs
    fun `ThemeHubStorageTask read input files and MatchNameAndUpdateProductAttributeValuesJob process the contents correctly`() {
        // Test for ThemeHubStorageTask
        createStep1ImportJsonFiles("theme-hub-tags")
        taskRunner.runTask<ThemeHubStorageTask>()
        verifyStep1Tags(THEME_HUB_AUTO_TAGGED)
        createStep2ImportJsonFiles("theme-hub-tags")
        taskRunner.runTask<ThemeHubStorageTask>()
        verifyStep2Tags(THEME_HUB_AUTO_TAGGED)
    }

    @Test
    @RunJobs
    fun `Tags are not updated when import file is marked as processed for ThemeHub`() {
        val bucket = S3Buckets.getDataScienceBucket(env)
        val brand = brandBuilderProvider.get().build()

        // Create products and add brand tags
        val product1 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product1, themeAttributeInfo.second)
        val product2 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product2, themeAttributeInfo.second)

        // Create an input json file with ThemeHub tags
        val themeHubOutputTestFile1 =
            buildOutputTestLine(product1.token!!, themeAttributeInfo.first.token!!, listOf(MOTHERS_DAY_THEME, FATHERS_DAY_THEME)) +
                buildOutputTestLine(product2.token!!, themeAttributeInfo.first.token!!, listOf(SUMMER_THEME))
        s3Client.put(bucket, "theme-hub-tags/new_testFile", themeHubOutputTestFile1)
        // Mark this file as already processed
        s3Client.put(bucket, "theme-hub-tags/catalogs_testFile", themeHubOutputTestFile1)
        taskRunner.runTask<ThemeHubStorageTask>()

        // Verify that ThemeHub tags were added and brand tags not changed
        transactor.callPrimaryReadOnly { session ->
            // Product1
            val dbProduct1 = productFetcher.findByToken(session, product1.token!!.toToken())
            val product1BrandTags = dbProduct1.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product1ThemeHubTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product1BrandTags).containsExactlyInAnyOrder(
                MOTHERS_DAY_THEME,
                FATHERS_DAY_THEME,
                SUMMER_THEME,
            )
            assertThat(product1ThemeHubTags).isEmpty()
            // Product2
            val dbProduct2 = productFetcher.findByToken(session, product2.token!!.toToken())
            val product2BrandTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product2ThemeHubTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2BrandTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME, SUMMER_THEME)
            assertThat(product2ThemeHubTags).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `ThemeHubStorageTask publishes jobs and processes tags`() {
        // Create test files
        createStep1ImportJsonFiles("theme-hub-tags")

        // Run the task
        taskRunner.runTask<ThemeHubStorageTask>()

        // Verify jobs were published and processed
        verifyStep1Tags(THEME_HUB_AUTO_TAGGED)
    }

    @Test
    @RunJobs
    fun `empty ThemeHub tags clear existing ThemeHub attribute values for that source`() {
        val testBrand = brandBuilderProvider.get().build()
        val testProduct = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(testBrand)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(testProduct, themeAttributeInfo.second)

        val step1File = buildOutputTestLine(
            testProduct.token!!,
            themeAttributeInfo.first.token!!,
            listOf(MOTHERS_DAY_THEME, FATHERS_DAY_THEME),
        )
        s3Client.put(bucket, "theme-hub-tags/new_clear_step1_testFile", step1File)
        taskRunner.runTask<ThemeHubStorageTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, testProduct.token!!.toToken())
            val themeHubTags = dbProduct.getTaxonomyAttributeValues(false)
                .filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(themeHubTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME)
        }

        val clearFile = buildOutputTestLine(
            testProduct.token!!,
            themeAttributeInfo.first.token!!,
            listOf(),
        )
        s3Client.put(bucket, "theme-hub-tags/new_clear_step2_testFile", clearFile)
        taskRunner.runTask<ThemeHubStorageTask>()

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = productFetcher.findByToken(session, testProduct.token!!.toToken())
            val themeHubTags = dbProduct.getTaxonomyAttributeValues(false)
                .filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val brandTags = dbProduct.getTaxonomyAttributeValues(false)
                .filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(themeHubTags).isEmpty()
            assertThat(brandTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME, SUMMER_THEME)
        }
    }

    @Test
    @RunJobs
    fun `existing attribute values are overridden when new ThemeHub tags are processed`() {
        // Create products and add brand tags
        val testBrand = brandBuilderProvider.get().build()
        val testProduct1 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(testBrand)
        val testProduct2 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(testBrand)

        // Add brand attribute values to the products
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(testProduct1, themeAttributeInfo.second)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(testProduct2, themeAttributeInfo.second)

        // Step 1: Add initial ThemeHub tags
        val step1File = buildOutputTestLine(testProduct1.token!!, themeAttributeInfo.first.token!!, listOf(MOTHERS_DAY_THEME, FATHERS_DAY_THEME)) +
            buildOutputTestLine(testProduct2.token!!, themeAttributeInfo.first.token!!, listOf(SUMMER_THEME))
        s3Client.put(bucket, "theme-hub-tags/new_step1_testFile", step1File)
        taskRunner.runTask<ThemeHubStorageTask>()

        // Verify initial tags were added
        transactor.callPrimaryReadOnly { session ->
            val dbProduct1 = productFetcher.findByToken(session, testProduct1.token!!.toToken())
            val product1ThemeHubTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product1ThemeHubTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME)

            val dbProduct2 = productFetcher.findByToken(session, testProduct2.token!!.toToken())
            val product2ThemeHubTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2ThemeHubTags).containsExactlyInAnyOrder(SUMMER_THEME)
        }

        // Step 2: Add different ThemeHub tags for the same products (this should override the existing ones)
        val step2File = buildOutputTestLine(testProduct1.token!!, themeAttributeInfo.first.token!!, listOf(MOTHERS_DAY_THEME, SUMMER_THEME)) +
            buildOutputTestLine(testProduct2.token!!, themeAttributeInfo.first.token!!, listOf(FATHERS_DAY_THEME))
        s3Client.put(bucket, "theme-hub-tags/new_step2_testFile", step2File)
        taskRunner.runTask<ThemeHubStorageTask>()

        // Verify that the new tags have overridden the old ones
        transactor.callPrimaryReadOnly { session ->
            val dbProduct1 = productFetcher.findByToken(session, testProduct1.token!!.toToken())
            val product1ThemeHubTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            // Should now have the new tags, not the old ones
            assertThat(product1ThemeHubTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, SUMMER_THEME)

            val dbProduct2 = productFetcher.findByToken(session, testProduct2.token!!.toToken())
            val product2ThemeHubTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == THEME_HUB_AUTO_TAGGED }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            // Should now have the new tags, not the old ones
            assertThat(product2ThemeHubTags).containsExactlyInAnyOrder(FATHERS_DAY_THEME)
        }
    }

    private fun createStep1ImportJsonFiles(dir: String) {
        // Create an input json file with ThemeHub tags
        val outputTestFile1 =
            buildOutputTestLine(product1.token!!, themeAttributeInfo.first.token!!, listOf(MOTHERS_DAY_THEME, FATHERS_DAY_THEME)) +
                buildOutputTestLineWithDuplicate(
                    product2.token!!,
                    themeAttributeInfo.first.token!!,
                    listOf(SUMMER_THEME),
                )
        s3Client.put(bucket, "$dir/new_testFile", outputTestFile1)
    }

    private fun verifyStep1Tags(source: ProductAttributeValueSource) {
        // Verify that source tags were added and brand tags not changed
        transactor.callPrimaryReadOnly { session ->
            // Product1
            val dbProduct1 = productFetcher.findByToken(session, product1.token!!.toToken())
            val product1BrandTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product1SourceTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == source }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product1BrandTags).containsExactlyInAnyOrder(
                MOTHERS_DAY_THEME,
                FATHERS_DAY_THEME,
                SUMMER_THEME,
            )
            assertThat(product1SourceTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME)
            // Product2
            val dbProduct2 = productFetcher.findByToken(session, product2.token!!.toToken())
            val product2BrandTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product2SourceTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == source }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2BrandTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME, SUMMER_THEME)
            assertThat(product2SourceTags).containsExactlyInAnyOrder(SUMMER_THEME)
        }
    }

    private fun createStep2ImportJsonFiles(dir: String) {
        // Create an input file with different tags
        val outputTestFile =
            buildOutputTestLine(product1.token!!, themeAttributeInfo.first.token!!, listOf(MOTHERS_DAY_THEME, SUMMER_THEME)) +
                buildOutputTestLine(product2.token!!, themeAttributeInfo.first.token!!, listOf(FATHERS_DAY_THEME))
        s3Client.put(bucket, "$dir/new_testFile2", outputTestFile)
    }

    private fun verifyStep2Tags(source: ProductAttributeValueSource) {
        // Verify that only source tags changed and adding tags of one attribute don't change tags of other attributes
        transactor.callPrimaryReadOnly { session ->
            // Product1
            val dbProduct1 = productFetcher.findByToken(session, product1.token!!.toToken())
            val product1BrandTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product1SourceTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == source }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product1BrandTags).containsExactlyInAnyOrder(
                MOTHERS_DAY_THEME,
                FATHERS_DAY_THEME,
                SUMMER_THEME,
            )
            assertThat(product1SourceTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, SUMMER_THEME)
            // Product2
            val dbProduct2 = productFetcher.findByToken(session, product2.token!!.toToken())
            val product2BrandTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product2SourceTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == source }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2BrandTags).containsExactlyInAnyOrder(MOTHERS_DAY_THEME, FATHERS_DAY_THEME, SUMMER_THEME)
            assertThat(product2SourceTags).containsExactlyInAnyOrder(FATHERS_DAY_THEME)
        }
    }

    private fun buildOutputTestLine(
        product_token: String,
        attribute_token: String,
        tags: List<String>,
    ): String {
        return "{\"product_token\": \"$product_token\", \"attribute_token\": \"$attribute_token\", \"prompt_id\": \"0\",\"tags\": ${tags.map { "\"$it\"" }}}\n"
    }

    private fun buildOutputTestLineWithDuplicate(
        product_token: String,
        attribute_token: String,
        tags: List<String>,
    ): String {
        return "{\"product_token\": \"INVALID\", \"product_token\": \"$product_token\", \"attribute_token\": \"$attribute_token\", \"prompt_id\": \"0\",\"tags\": ${tags.map { "\"$it\"" }}}\n"
    }
}
