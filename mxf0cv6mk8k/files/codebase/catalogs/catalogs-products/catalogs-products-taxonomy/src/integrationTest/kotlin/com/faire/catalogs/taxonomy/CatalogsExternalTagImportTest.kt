package com.faire.catalogs.taxonomy

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.taxonomy.task.GptTagStorageTask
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
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import com.faire.proto.data.ProductAttributeValueSource.GPT_TAG
import com.faire.proto.data.TaxonomyAttribute
import com.faire.proto.data.TaxonomyAttribute.DataSource.ALL
import com.faire.proto.data.TaxonomyAttribute.DataSource.BRAND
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
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsExternalTagImportTest {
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
    private lateinit var bathCaddyColorAttributeInfo: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var bathCaddySizeAttributeInfo: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var bathCaddyStyleAttributeInfo: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var bathCaddyMaterialAttributeInfo: Pair<TaxonomyAttribute, List<TaxonomyAttributeValue>>
    private lateinit var gptTagImportService: ExternalTagImportService
    private lateinit var parseTagImportService: ExternalTagImportService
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
        bathCaddyColorAttributeInfo = adminUser.createTaxonomyAttributeValues(
            attributeName = "Color",
            attributeValues = listOf("Red", "Green", "Blue"),
            dataSource = ALL,
        )
        adminUser.linkAttributeValuesToTaxonomyType(
            taxonomyType = taxonomyType,
            attributeToken = bathCaddyColorAttributeInfo.first.token!!,
            attributeValueTokens = bathCaddyColorAttributeInfo.second.map { it.token!! },
        )
        bathCaddySizeAttributeInfo = adminUser.createTaxonomyAttributeValues(
            attributeName = "Size",
            attributeValues = listOf("Small", "Medium", "Very large"),
            dataSource = ALL,
        )
        adminUser.linkAttributeValuesToTaxonomyType(
            taxonomyType = taxonomyType,
            attributeToken = bathCaddySizeAttributeInfo.first.token!!,
            attributeValueTokens = bathCaddySizeAttributeInfo.second.map { it.token!! },
        )
        bathCaddyStyleAttributeInfo = adminUser.createTaxonomyAttributeValues(
            attributeName = "Style",
            attributeValues = listOf("Simple", "Complex"),
            dataSource = ALL,
            maxNumberOfValues = 1,
        )
        adminUser.linkAttributeValuesToTaxonomyType(
            taxonomyType = taxonomyType,
            attributeToken = bathCaddyStyleAttributeInfo.first.token!!,
            attributeValueTokens = bathCaddyStyleAttributeInfo.second.map { it.token!! },
        )
        bathCaddyMaterialAttributeInfo = adminUser.createTaxonomyAttributeValues(
            attributeName = "Material",
            attributeValues = listOf("Wood", "Plastic"),
            dataSource = BRAND,
            maxNumberOfValues = 2,
        )
        adminUser.linkAttributeValuesToTaxonomyType(
            taxonomyType = taxonomyType,
            attributeToken = bathCaddyMaterialAttributeInfo.first.token!!,
            attributeValueTokens = bathCaddyMaterialAttributeInfo.second.map { it.token!! },
        )
        gptTagImportService = externalTagImportServiceFactory.create(
            ExternalTagImportService.ExternalTagImportServiceParams.CatalogsGptParams,
        )
        parseTagImportService = externalTagImportServiceFactory.create(
            ExternalTagImportService.ExternalTagImportServiceParams.CatalogsDsParseParams,
        )
        // Get s3 bucket
        bucket = S3Buckets.getDataScienceBucket(env)
        // Add brand attributes to the products
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product1, bathCaddyColorAttributeInfo.second)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product1, bathCaddySizeAttributeInfo.second)

        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product2, bathCaddyColorAttributeInfo.second)
    }

    @Test
    fun `ExternalTagImportService read input files and create results file`() {
        val gptOutputTestFile = buildOutputTestLine("", "", listOf(""))

        s3Client.put(bucket, "chatgpt-tags/new_testFile1", gptOutputTestFile)
        s3Client.put(bucket, "chatgpt-tags/new_testFile2", gptOutputTestFile)
        gptTagImportService.getUpdateElementList()
        assertThat(s3Client.exists(bucket, "chatgpt-tags/new_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "chatgpt-tags/new_testFile2")).isTrue()
        assertThat(s3Client.exists(bucket, "chatgpt-tags/catalogs_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "chatgpt-tags/catalogs_testFile2")).isTrue()

        s3Client.put(bucket, "dsparse-tags/new_testFile1", gptOutputTestFile)
        s3Client.put(bucket, "dsparse-tags/new_testFile2", gptOutputTestFile)
        parseTagImportService.getUpdateElementList()
        assertThat(s3Client.exists(bucket, "dsparse-tags/new_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "dsparse-tags/new_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "dsparse-tags/catalogs_testFile1")).isTrue()
        assertThat(s3Client.exists(bucket, "dsparse-tags/catalogs_testFile2")).isTrue()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `ExternalTagImportService logs warning when info is not found in file`() {
        val gptOutputTestFile1 = "invalid format 1\ninvalid format 2"
        s3Client.put(bucket, "chatgpt-tags/new_testFile1", gptOutputTestFile1)

        val gptOutputTestFile2 = "invalid format 3"
        s3Client.put(bucket, "chatgpt-tags/new_testFile2", gptOutputTestFile2)

        TestWarningAppender.reset()

        gptTagImportService.getUpdateElementList()

        assertThat(TestWarningAppender.messages).containsExactlyInAnyOrder(
            "GptTag could not find info when processing file chatgpt-tags/new_testFile1 at line 1",
            "GptTag could not find info when processing file chatgpt-tags/new_testFile1 at line 2",
            "GptTag could not find info when processing file chatgpt-tags/new_testFile2 at line 1",
        )
    }

    @Test
    @RunJobs
    fun `gptTagStorageTask read input files and MatchNameAndUpdateProductAttributeValuesJob process the contents correctly`() {
        // Test for GptTagStorageTask
        createStep1ImportJsonFiles("chatgpt-tags")
        taskRunner.runTask<GptTagStorageTask>()
        verifyStep1Tags(GPT_TAG)
        createStep2ImportJsonFiles("chatgpt-tags")
        taskRunner.runTask<GptTagStorageTask>()
        verifyStep2Tags(GPT_TAG)
    }

    @Test
    @RunJobs
    fun `Tags are not updated when import file is marked as processed`() {
        // Setup
        val bucket = S3Buckets.getDataScienceBucket(env)
        val brand = brandBuilderProvider.get().build()

        // Create products and add brand tags
        val product1 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product1, bathCaddyColorAttributeInfo.second)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product1, bathCaddySizeAttributeInfo.second)
        val product2 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        productTaxonomyAttributeTestUtils.addBrandAttributeValuesToProduct(product2, bathCaddyColorAttributeInfo.second)

        // Create an input json file with GPT tags
        val gptOutputTestFile1 =
            buildOutputTestLine(product1.token!!, bathCaddyColorAttributeInfo.first.token!!, listOf("Red", "Green")) +
                buildOutputTestLine(product1.token!!, bathCaddySizeAttributeInfo.first.token!!, listOf("Small")) +
                buildOutputTestLine(product2.token!!, bathCaddyColorAttributeInfo.first.token!!, listOf("Blue"))
        s3Client.put(bucket, "chatgpt-tags/new_testFile", gptOutputTestFile1)
        // Mark this file as already processed
        s3Client.put(bucket, "chatgpt-tags/catalogs_testFile", gptOutputTestFile1)
        taskRunner.runTask<GptTagStorageTask>()

        // Verify that gpt tags were added and brand tags not changed
        transactor.callPrimaryReadOnly { session ->
            // Product1
            val dbProduct1 = productFetcher.findByToken(session, product1.token!!.toToken())
            val product1BrandTags = dbProduct1.getTaxonomyAttributeValues(false)
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product1GptTags = dbProduct1.getTaxonomyAttributeValues(false).filter { it.source == GPT_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product1BrandTags).containsExactlyInAnyOrder(
                "Red",
                "Green",
                "Blue",
                "Small",
                "Medium",
                "Very large",
            )
            assertThat(product1GptTags).isEmpty()
            // Product2
            val dbProduct2 = productFetcher.findByToken(session, product2.token!!.toToken())
            val product2BrandTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product2GptTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == GPT_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2BrandTags).containsExactlyInAnyOrder("Red", "Green", "Blue")
            assertThat(product2GptTags).isEmpty()
        }
    }

    private fun createStep1ImportJsonFiles(dir: String) {
        // Create an input json file with GPT tags
        val outputTestFile1 =
            buildOutputTestLine(product1.token!!, bathCaddyColorAttributeInfo.first.token!!, listOf("Red", "GrEen")) +
                buildOutputTestLine(product1.token!!, bathCaddySizeAttributeInfo.first.token!!, listOf("Small")) +
                buildOutputTestLineWithDuplicate(
                    product2.token!!,
                    bathCaddyColorAttributeInfo.first.token!!,
                    listOf("Blue"),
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
                "Red",
                "Green",
                "Blue",
                "Small",
                "Medium",
                "Very large",
            )
            assertThat(product1SourceTags).containsExactlyInAnyOrder("Red", "Green", "Small")
            // Product2
            val dbProduct2 = productFetcher.findByToken(session, product2.token!!.toToken())
            val product2BrandTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product2SourceTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == source }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2BrandTags).containsExactlyInAnyOrder("Red", "Green", "Blue")
            assertThat(product2SourceTags).containsExactlyInAnyOrder("Blue")
        }
    }

    private fun createStep2ImportJsonFiles(dir: String) {
        // Create an input file with different tags
        val outputTestFile =
            buildOutputTestLine(product1.token!!, bathCaddyColorAttributeInfo.first.token!!, listOf("Red", "Blue")) +
                buildOutputTestLine(product2.token!!, bathCaddySizeAttributeInfo.first.token!!, listOf("Medium"))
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
                "Red",
                "Green",
                "Blue",
                "Small",
                "Medium",
                "Very large",
            )
            assertThat(product1SourceTags).containsExactlyInAnyOrder("Red", "Blue", "Small")
            // Product2
            val dbProduct2 = productFetcher.findByToken(session, product2.token!!.toToken())
            val product2BrandTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == BRAND_TAG }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            val product2SourceTags = dbProduct2.getTaxonomyAttributeValues(false).filter { it.source == source }
                .map { it.taxonomyAttributeValue!!.toProductTaxonomyAttributeValue(wireAdapter).value_!! }
            assertThat(product2BrandTags).containsExactlyInAnyOrder("Red", "Green", "Blue")
            assertThat(product2SourceTags).containsExactlyInAnyOrder("Blue", "Medium")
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
