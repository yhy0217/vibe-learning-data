package com.faire.catalogs.bulk_products.admin.product_csv.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.CsvImageColumnCountResolver
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.CsvWriteConfig
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.PriceColumnWriterFactory
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.ProductCatalogCsvWriter
import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.PrepareProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportJobStatusWireConverter
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJobStatus
import com.faire.catalogs.bulk_products.queries.CatalogsProductCsvQueries
import com.faire.catalogs.bulk_products.service.BulkExportInventoryReader
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.csv.CsvKey
import com.faire.documents.InternalDocumentClient
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCsvImportJobStatus
import com.faire.proto.data.ProductCsvUploadSummary
import com.faire.settings.AdminBrandSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.io.BufferedWriter
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import kotlin.math.max

@Singleton
internal class RealProductCsvService @Inject constructor(
    private val s3Client: S3Client,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val sessionDataProvider: SessionDataProvider,
    private val wireCache: WireCache,
    private val dbProductCsvImportJobStatusFactory: DbCatalogsProductCsvImportJobStatus.Factory,
    private val internalDocumentClient: InternalDocumentClient,
    private val settings: Settings,
    private val priceColumnWriterFactory: PriceColumnWriterFactory,
    private val productOptionSorter: ProductOptionSorter,
    private val bulkExportInventoryReader: BulkExportInventoryReader,
    @Named("documents-bucket-name") private val documentsBucketName: String,
) : ProductCsvService {
    override fun getImportStatus(csvKey: CsvKey): ProductCsvImportJobStatus {
        checkDocumentExists(csvKey)
        return transactor.callPrimaryReadOnly { session ->
            val dbStatus = CatalogsProductCsvQueries.findJobStatusByFileName(
                session,
                csvKey.fileName,
            )
                ?: throw notFound()
            ProductCsvImportJobStatusWireConverter.toWire(session, dbStatus)
        }
    }

    private fun checkDocumentExists(csvKey: CsvKey) {
        if (!s3Client.exists(documentsBucketName, csvKey.fileName)) {
            throw badRequest("There has been no document uploaded with the file name ${csvKey.fileName}")
        }
    }

    override fun createProductsFromUploadedCsv(
        authorizedUserToken: Token<USER>,
        brandToken: Token<BRAND>,
        csvKey: CsvKey,
    ) {
        checkDocumentExists(csvKey)

        transactor.callPrimary { session ->
            if (CatalogsProductCsvQueries.existsJobStatusForFileName(session, csvKey.fileName)) {
                throw badRequest("This CSV has already been imported ${csvKey.fileName}")
            }

            val dbBrand = BrandQueries.findByToken(session, brandToken)
            val dbUser = UserQueries.findByToken(session, authorizedUserToken)
            dbProductCsvImportJobStatusFactory.create(
                session,
                token = Token.generate(),
                brand = dbBrand,
                user = dbUser,
                fileName = csvKey.fileName,
            )
        }

        val sessionData = sessionDataProvider.get()
        jobPublisher.publish(
            PrepareProductCsvImportJob(
                brandToken = brandToken.id,
                fileName = csvKey.fileName,
                uploaderUserToken = authorizedUserToken.id,
                submittedByUserToken = sessionData?.userToken,
            ),
        )
    }

    override fun writeProductCsv(brandToken: Token<BRAND>, out: OutputStream) {
        writeAllProductsCsv(
            brandToken = brandToken,
            withHeaderDescriptions = false,
            out = out,
        )
    }

    private fun writeAllProductsCsv(brandToken: Token<BRAND>, withHeaderDescriptions: Boolean, out: OutputStream) {
        var maxNumImages = 0
        for (productPage in fetchPaginatedProducts(brandToken)) {
            maxNumImages = max(maxNumImages, CsvImageColumnCountResolver.countImageColumnsIn(productPage))
        }

        BufferedWriter(OutputStreamWriter(out)).use { writer ->
            val productCsvWriter = ProductCatalogCsvWriter(
                writer,
                priceColumnWriterFactory,
                productOptionSorter,
                CsvWriteConfig(numImageColumns = maxNumImages, withHeaderDescriptions = withHeaderDescriptions),
            )
            productCsvWriter.writeHeader()
            for (productPage in fetchPaginatedProducts(brandToken)) {
                productCsvWriter.writeProducts(productPage)
            }
        }
    }

    private fun fetchPaginatedProducts(brandToken: Token<BRAND>): Iterator<List<Product>> {
        val iterator = PaginatedProductCatalogIterator(
            transactor,
            wireCache,
            brandToken,
            getPaginatedProductsPageSize(),
        )

        return iterator.asSequence()
            .map { withAvailableUnits(brandToken, it) }
            .iterator()
    }

    private fun withAvailableUnits(brandToken: Token<BRAND>, products: List<Product>): List<Product> {
        val availableUnitsByOptionToken = bulkExportInventoryReader.getBrandLocationAvailableUnits(brandToken, products)
        return products.map { product ->
            product.copy(
                options = product.options.map { option ->
                    val availableUnits = option.token?.let { availableUnitsByOptionToken[it.toToken()] }
                    option.copy(availableUnits = availableUnits?.asNullableLong)
                },
            )
        }
    }

    private fun getPaginatedProductsPageSize(): Int {
        return settings.get(AdminBrandSetting.BRAND_ADMIN_PRODUCTS_CSV_DOWNLOAD_PAGE_SIZE)
    }

    override fun uploadProductCsv(
        brandToken: Token<BRAND>,
        csvStream: InputStream,
    ): ProductCsvUploadSummary {
        val fileName = getProductCsvFileName(brandToken, clock)
        internalDocumentClient.saveDocumentStreamToS3(fileName, csvStream)
        return ProductCsvUploadSummary(newProductCount = 0, updatedProductCount = 0, fileName = fileName)
    }

    private fun getProductCsvFileName(brandToken: Token<BRAND>, clock: Clock): String {
        return "createProductsFromUploadedCsv-$brandToken-${clock.currentTimeMillis()}.csv"
    }
}
