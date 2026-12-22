package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.createUser
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.ImportProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.BrandInventorySyncStatusChecker
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.DuplicateNamedActiveProductsValidator
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.Errors
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductConverter
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportHelper
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportJobStatusWireConverter
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvRowGroupPreparer
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowParseData
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.csv.CsvResult
import com.faire.csv.rows.NonEmptyRowSequence
import com.faire.csv.rows.ParsedRow
import com.faire.images.ImageDownloader
import com.faire.images.ImageUrlValidator
import com.faire.images.InternalImageClient
import com.faire.images.SimpleImageInfo
import com.faire.internal_service.FakeInternalAdminServiceApi
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.admin.AdminComment
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductCsvImportJobStatus
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.InternalImage
import com.faire.taxonomy.BaseTaxonomyLoader
import com.google.inject.Provider
import com.opencsv.CSVReader
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString.Companion.encodeUtf8
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.StringReader
import java.nio.file.Path

private const val CSV_FILE_NAME = "uploadProductCsv-NotRandom.csv"
private val CDN_HOST = "https://cdn.faire.test/".toHttpUrl()

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImportProductCsvImportJobHandlerComponentTest {
    @MiskTestModule
    private val module = ProductCsvImportHelperTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var duplicateNamedActiveProductsValidator: DuplicateNamedActiveProductsValidator

    @Inject
    private lateinit var helper: ProductCsvImportHelper

    @Inject
    private lateinit var statusFactory: DbCatalogsProductCsvImportJobStatus.Factory

    @Inject
    private lateinit var jobFactory: DbCatalogsProductCsvImportJob.Factory

    @Inject
    private lateinit var internalAdminServiceApi: FakeInternalAdminServiceApi

    private val imageUrlValidator: ImageUrlValidator = mockk()
    private val imageDownloader = FakeCdnImageDownloader()
    private val internalImageClient: InternalImageClient = mockk()
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper = mockk()
    private val taxonomyLoader: BaseTaxonomyLoader = mockk()
    private val brandInventorySyncStatusChecker: BrandInventorySyncStatusChecker = mockk()
    private val createdProducts = mutableListOf<BrandProductUpdate>()

    private lateinit var seededBrand: BrandEvent
    private lateinit var uploaderUserToken: Token<USER>

    private val handler by lazy {
        every { taxonomyLoader.getAllAttributesAndValues() } returns listOf()
        every { imageUrlValidator.inFaireCdn(any<HttpUrl>()) } answers {
            firstArg<HttpUrl>().toString().startsWith(CDN_HOST.toString())
        }
        every { internalImageClient.upload(any(), any(), any()) } answers {
            InternalImage(url = CDN_HOST.newBuilder().encodedPath(firstArg<okio.ByteString>().utf8()).build().toString())
        }
        ImportProductCsvImportJobHandler(
            imageUrlValidator = imageUrlValidator,
            imageDownloader = imageDownloader,
            internalImageClient = internalImageClient,
            catalogsCRUDApiHelper = catalogsCRUDApiHelper,
            transactor = transactor,
            taxonomyLoader = taxonomyLoader,
            clock = clock,
            productConverter = ProductConverter(
                transactor = transactor,
                wireAdapter = wireAdapter,
                productVariationHelper = mockk(),
                taxonomyLoader = taxonomyLoader,
                productOptionSorter = ProductOptionSorter(),
            ),
            productCreationSourceTracker = FixedProductCreationSourceTracker,
            duplicateNamedActiveProductsValidator = duplicateNamedActiveProductsValidator,
            stringTranslator = FakeEnglishStringTranslator(),
            productCsvImportHelper = helper,
            brandInventorySyncStatusChecker = brandInventorySyncStatusChecker,
        )
    }

    @Test
    fun `uploads product images to the faire cdn, keeping the hero and product sequencing`() {
        val brandToken = seedBrand()
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Image,Image,Image
            Vanilla Candle,True,$6.00,$11.99,2,   ,  ,http://i/vc-h.jpg,http://i/vc-p1.jpg,http://i/vc-p2.jpg
            """.trimIndent(),
        )

        val product = createdProducts.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        assertThat(product.unitMultiplier).isEqualTo(2L)
        assertThat(product.images.map { it.type to it.url }).containsExactly(
            Image.Type.HERO to "${CDN_HOST}vc-h.jpg",
            Image.Type.PRODUCT to "${CDN_HOST}vc-p1.jpg",
            Image.Type.PRODUCT to "${CDN_HOST}vc-p2.jpg",
        )
        assertThat(product.images.map { it.sequence }).containsExactly(1L, 2L, 3L)
        assertThat(savedErrors()).isEmpty()
    }

    @Test
    fun `uploads each option's own image to the faire cdn`() {
        val brandToken = seedBrand()
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Image,Image
            Shrek T-Shirt,True,$8.00,$17.99,2,Size,  ,http://i/st-h.jpg,http://i/st-p1.jpg
                         ,True,     ,      , ,    ,S ,http://i/st-S.jpg,
                         ,True,     ,      , ,    ,M ,http://i/st-M.jpg,
                         ,True,     ,      , ,    ,L ,http://i/st-L.jpg,
                         ,True,     ,      , ,    ,XL,http://i/st-XL.jpg,
            """.trimIndent(),
        )

        val product = createdProducts.single()
        assertThat(product.images.map { it.type to it.url }).containsExactly(
            Image.Type.HERO to "${CDN_HOST}st-h.jpg",
            Image.Type.PRODUCT to "${CDN_HOST}st-p1.jpg",
        )
        assertThat(product.optionImageUrl("S")).isEqualTo("${CDN_HOST}st-S.jpg")
        assertThat(product.optionImageUrl("M")).isEqualTo("${CDN_HOST}st-M.jpg")
        assertThat(product.optionImageUrl("L")).isEqualTo("${CDN_HOST}st-L.jpg")
        assertThat(product.optionImageUrl("XL")).isEqualTo("${CDN_HOST}st-XL.jpg")
    }

    @Test
    fun `leaves an image that is already in the faire cdn alone`() {
        val brandToken = seedBrand()
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Image
            Vanilla Candle,True,$6.00,$11.99,2,${CDN_HOST}already-there.jpg
            """.trimIndent(),
        )

        assertThat(createdProducts.single().images.single().url).isEqualTo("${CDN_HOST}already-there.jpg")
        assertThat(imageDownloader.downloadedUrls).isEmpty()
    }

    @Test
    fun `records a fatal row error and creates nothing when the cdn upload fails`() {
        val brandToken = seedBrand()
        imageDownloader.downloadException = Exception("simulated failure")
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value,Image,Image,Image
            Vanilla Candle,True,$6.00,$11.99,2,   ,  ,http://i/vc-h.jpg,http://i/vc-p1.jpg,http://i/vc-p2.jpg
            Shrek T-Shirt,True,$8.00,$17.99,2,Size,  ,http://i/st-h.jpg,http://i/st-p1.jpg,
                         ,True,     ,      , ,    ,S ,http://i/st-S.jpg,                  ,
                         ,True,     ,      , ,    ,M ,http://i/st-M.jpg,                  ,
                         ,True,     ,      , ,    ,L ,http://i/st-L.jpg,                  ,
                         ,True,     ,      , ,    ,XL,http://i/st-XL.jpg,                 ,
            """.trimIndent(),
        )

        assertThat(savedErrors()).containsExactlyInAnyOrder(
            ProductCsvError(
                rowNumber = 2,
                description = "Exception building product: simulated failure",
                type = ProductCsvError.Type.FATAL_EXCEPTION,
            ),
            ProductCsvError(
                rowNumber = 3,
                description = "Exception building product: simulated failure",
                type = ProductCsvError.Type.FATAL_EXCEPTION,
            ),
        )
        assertThat(createdProducts).isEmpty()
    }

    @Test
    fun `drops imported inventory and tells the uploader when the brand's inventory is managed by pos`() {
        // Shopify is the source of truth for this brand's inventory, so a CSV-supplied "Available
        // Units" must not create a false in-stock state that could be oversold (FD-346082).
        val brandToken = seedBrand(inventoryManagedByPos = true)
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Available Units
            Vanilla Candle,False,$6.00,$11.99,2,5
            """.trimIndent(),
        )

        val product = createdProducts.single()
        assertThat(product.name).isEqualTo("Vanilla Candle")
        assertThat(product.options.single().availableUnits).isEqualTo(0L)
        assertThat(savedErrors()).containsExactly(
            Errors.inventoryIgnoredForPosSync(rowNumber = 2, productName = "Vanilla Candle"),
        )
        assertThat(jobStatus().resultType).isEqualTo(ProductCsvImportJobStatus.ResultType.SUCCEEDED)
    }

    @Test
    fun `imports inventory for a brand without pos inventory sync`() {
        val brandToken = seedBrand(inventoryManagedByPos = false)
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size,Available Units
            Vanilla Candle,False,$6.00,$11.99,2,5
            """.trimIndent(),
        )

        assertThat(createdProducts.single().options.single().availableUnits).isEqualTo(5L)
        assertThat(savedErrors()).isEmpty()
    }

    @Test
    fun `never asks about pos inventory sync when the row carries no inventory`() {
        val brandToken = seedBrand()
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
            Vanilla Candle,False,$6.00,$11.99,2
            """.trimIndent(),
        )

        assertThat(createdProducts.single().options.single().availableUnits).isNull()
        assertThat(savedErrors()).isEmpty()
    }

    @Test
    fun `copies a catalogs api rejection's message into the row error verbatim and fails that row's job`() {
        val brandToken = seedBrand()
        every { catalogsCRUDApiHelper.createProduct(any()) } throws badRequest("Test exception.")

        val jobIds = importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
            Vanilla Candle,True,$6.00,$11.99,2
            """.trimIndent(),
        )

        assertThat(savedErrors()).containsExactly(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_PRODUCT,
                cellContents = null,
                columnHeader = null,
                rowNumber = 2,
                columnNumber = null,
                description = "Test exception.",
            ),
        )
        assertThat(jobState(jobIds.single())).isEqualTo(DbCatalogsProductCsvImportJob.State.FAILED)
        assertThat(jobStatus().failureCount).isEqualTo(1)
        assertThat(jobStatus().successCount).isEqualTo(0)
    }

    @Test
    fun `translates a catalogs service exception's localized message into english for the row error`() {
        val brandToken = seedBrand()
        every { catalogsCRUDApiHelper.createProduct(any()) } throws
            ProductValidationException(ProductValidationException.Type.NAME_TOO_LONG)

        val jobIds = importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
            Vanilla Candle,True,$6.00,$11.99,2
            """.trimIndent(),
        )

        assertThat(savedErrors()).containsExactly(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_PRODUCT,
                rowNumber = 2,
                description = "Product name exceeds maximum length",
            ),
        )
        assertThat(jobState(jobIds.single())).isEqualTo(DbCatalogsProductCsvImportJob.State.FAILED)
    }

    @Test
    fun `completes the import only once every job of a multi group import has finished`() {
        val brandToken = seedBrand()
        captureCreatedProducts()
        every {
            catalogsCRUDApiHelper.createProduct(match { it.product?.name == "Sage Candle" })
        } throws badRequest("Test exception.")

        val jobIds = importAllGroups(
            brandToken,
            """
            Product Name,Active,Wholesale Price,Retail Price,Case Size
            Vanilla Candle,True,$6.00,$11.99,2
            Sage Candle,True,$7.00,$12.99,2
            """.trimIndent(),
        )

        assertThat(jobIds).hasSize(2)
        assertThat(jobState(jobIds.first())).isEqualTo(DbCatalogsProductCsvImportJob.State.COMPLETED)
        assertThat(jobState(jobIds.last())).isEqualTo(DbCatalogsProductCsvImportJob.State.FAILED)
        assertThat(jobStatus().successCount).isEqualTo(1)
        assertThat(jobStatus().failureCount).isEqualTo(1)
        assertThat(importProductCsvCommentTexts(brandToken))
            .containsExactly("Bulk upload for $CSV_FILE_NAME succeeded with 1 errors")
    }

    @Test
    fun `attributes a missing variation name to the product row, not the option rows that carry it`() {
        val brandToken = seedBrand()
        captureCreatedProducts()

        importAllGroups(
            brandToken,
            """
            Product Name  ,Active,Description                ,Wholesale Price,Retail Price,Case Size,Option 1 Name,Option 1 Value
            Shrek T-Shirt ,False ,Funny shirt that kids love.,               ,            ,2        ,             ,
                          ,True  ,                           ,$4.00          , $9.99      ,         ,             ,Baby
                          ,True  ,                           ,$9.00          ,$18.99      ,         ,             ,Adult
            """.trimIndent(),
        )

        assertThat(savedErrors()).containsExactly(
            ProductCsvError(
                type = ProductCsvError.Type.INVALID_PRODUCT,
                rowNumber = 2,
                columnNumber = null,
                columnHeader = null,
                cellContents = null,
                description = "No variation name specified",
            ),
        )
        assertThat(createdProducts).isEmpty()
    }

    private fun captureCreatedProducts() {
        every { catalogsCRUDApiHelper.createProduct(any()) } answers {
            val sentProduct = firstArg<CreateProductRequest>().product!!
            createdProducts.add(sentProduct)
            CreateProductResponse(product = Product(token = seedProductToken(sentProduct.name!!).id))
        }
    }

    private fun seedProductToken(name: String): Token<PRODUCT> {
        return productBuilderProvider.get()
            .setName(name)
            .build(seededBrand)
            .token!!
            .toToken()
    }

    private fun seedBrand(inventoryManagedByPos: Boolean? = null): Token<BRAND> {
        seededBrand = brandBuilderProvider.get().build()
        uploaderUserToken = serviceEventFixture.createUser().token
        if (inventoryManagedByPos != null) {
            every {
                brandInventorySyncStatusChecker.isInventoryManagedByPos(seededBrand.token)
            } returns inventoryManagedByPos
        }
        transactor.callPrimary { session ->
            statusFactory.create(
                session = session,
                token = Token.generate(),
                brand = BrandQueries.findByToken(session, seededBrand.token),
                user = UserQueries.findByToken(session, uploaderUserToken),
                fileName = CSV_FILE_NAME,
            )
        }
        return seededBrand.token
    }

    private fun importAllGroups(brandToken: Token<BRAND>, csv: String): List<Id<DbCatalogsProductCsvImportJob>> {
        val rows = CSVReader(StringReader(csv)).use { NonEmptyRowSequence(it.iterator()).toList() }
        val groups = when (val result = ProductCsvRowGroupPreparer.prepare(rows).rowGroups) {
            is CsvResult.Success -> result.value
            is CsvResult.Failure -> error("csv failed to prepare: ${result.error}")
        }

        val jobIds = transactor.callPrimary { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(session, CSV_FILE_NAME)!!
            groups.map { jobFactory.create(session, Token.generate(), dbStatus).id }
        }

        groups.zip(jobIds).forEach { (group, jobId) ->
            handler.handle(
                ImportProductCsvImportJob(
                    jobId = jobId,
                    brandToken = brandToken.id,
                    fileName = CSV_FILE_NAME,
                    uploaderUserToken = uploaderUserToken.id,
                    submittedByUserToken = uploaderUserToken,
                    totalGroups = groups.size.toLong(),
                    rows = (listOf(group.productRow) + group.optionRows)
                        .map { row -> row as ParsedRow<ProductRowParseData> },
                ),
            )
        }

        return jobIds
    }

    private fun importProductCsvCommentTexts(brandToken: Token<BRAND>): List<String?> {
        return internalAdminServiceApi.getAdminComments(brandToken)
            .filter { it.reason == AdminComment.Reason.IMPORT_PRODUCT_CSV }
            .map { it.comment }
    }

    private fun savedErrors(): List<ProductCsvError> = jobStatus().errors

    private fun jobStatus(): ProductCsvImportJobStatus = transactor.callPrimaryReadOnly { session ->
        ProductCsvImportJobStatusWireConverter.toWire(
            session,
            CatalogsProductCsvQueries.findJobStatusByFileName(session, CSV_FILE_NAME)!!,
        )
    }

    private fun jobState(jobId: Id<DbCatalogsProductCsvImportJob>): DbCatalogsProductCsvImportJob.State? =
        transactor.callPrimaryReadOnly { session -> session.load(jobId).state }

    private class FakeCdnImageDownloader : ImageDownloader {
        var downloadException: Exception? = null
        val downloadedUrls = mutableListOf<HttpUrl>()

        override fun download(imageUrl: HttpUrl, isUserSuppliedUrl: Boolean): ByteArray {
            val exception = downloadException
            if (exception != null) throw exception
            downloadedUrls.add(imageUrl)
            return imageUrl.encodedPath.encodeUtf8().toByteArray()
        }

        override fun download(imageUrl: HttpUrl, outputPath: Path, addExtension: Boolean): Path =
            error("the importer downloads image bytes")

        override fun imageInfo(imageUrl: HttpUrl): SimpleImageInfo = error("the importer does not read image info")
    }

    private object FixedProductCreationSourceTracker : ProductCreationSourceTracker {
        private val source = ProductCreationSource(
            createdBy = Product.CreatedBy.FAIRE,
            createdByUserToken = null,
            createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
            createdWithApiPartnerToken = null,
        )

        override fun getSourceForCurrentUserWith(createdWith: Product.CreatedWith): ProductCreationSource = source

        @Deprecated("Use the other overload instead")
        override fun getSourceForUserWith(createdWith: Product.CreatedWith, userId: Long?): ProductCreationSource = source

        override fun getSourceForUserWith(createdWith: Product.CreatedWith, userToken: Token<USER>?): ProductCreationSource = source

        override fun getSourceForCurrentApiPartner(createdWith: Product.CreatedWith): ProductCreationSource = source
    }
}

private fun BrandProductUpdate.optionImageUrl(variationValue: String): String? =
    options.single { option -> option.variations.single().value_ == variationValue }.images.single().url
