package com.faire.catalogs.bulk_products.admin.product_csv.imports

import com.faire.api.ApiException
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.ImportProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.BrandInventorySyncStatusChecker
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ConvertResult
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.DuplicateNamedActiveProductsValidator
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.Errors
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.FailedImageUploadException
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.FailedImageUploadException.Type.CANNOT_UPLOAD_IMAGE
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.PosManagedInventorySanitizer
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductConverter
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductCsvImportHelper
import com.faire.catalogs.bulk_products.admin.product_csv.imports.service.ProductRowGroup
import com.faire.catalogs.bulk_products.entities.DbCatalogsProductCsvImportJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.UpdateProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.Clock
import com.faire.csv.CsvResult
import com.faire.csv.rows.IRow
import com.faire.images.ImageDownloader
import com.faire.images.ImageUrlValidator
import com.faire.images.InternalImageClient
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ApparelAttributeSlugs
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductLifecycleStateSanitizer
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCsvError
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.SPECIFIED_BY_BRAND
import com.faire.service.LocalizedMessage
import com.faire.service.ServiceException
import com.faire.taxonomy.BaseTaxonomyLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString.Companion.toByteString

private val logger = Logger.getLogger(ProductArea.CSV_IMPORT)

@Singleton
@TagProductArea(ProductArea.CSV_IMPORT)
internal class ImportProductCsvImportJobHandler @Inject internal constructor(
    private val imageUrlValidator: ImageUrlValidator,
    private val imageDownloader: ImageDownloader,
    private val internalImageClient: InternalImageClient,
    private val catalogsCRUDApiHelper: CatalogsCRUDApiHelper,
    private val transactor: Transactor,
    private val taxonomyLoader: BaseTaxonomyLoader,
    private val clock: Clock,
    private val productConverter: ProductConverter,
    private val productCreationSourceTracker: ProductCreationSourceTracker,
    private val duplicateNamedActiveProductsValidator: DuplicateNamedActiveProductsValidator,
    private val stringTranslator: StringTranslator,
    private val productCsvImportHelper: ProductCsvImportHelper,
    private val brandInventorySyncStatusChecker: BrandInventorySyncStatusChecker,
) : JobHandler<ImportProductCsvImportJob> {

    override fun handle(job: ImportProductCsvImportJob): JobRun {
        val existingJobState = transactor.callPrimaryReadOnly { session -> session.load(job.jobId).state }

        // Skip if already done
        if (existingJobState == DbCatalogsProductCsvImportJob.State.COMPLETED) {
            return JobRun.skip()
        }

        // Skip import if product has been created and we are retrying the job
        if (existingJobState in listOf(null, DbCatalogsProductCsvImportJob.State.NOT_STARTED)) {
            importCsvGroup(job)
        }

        productCsvImportHelper.completeImportAndPerformSideEffects(
            job.fileName,
            job.brandToken,
            job.uploaderUserToken,
        )

        return JobRun.done()
    }

    private fun importCsvGroup(job: ImportProductCsvImportJob) {
        try {
            val apparelAttributeValues = loadApparelAttributes()
            val errors = importProductRowGroup(job, ProductRowGroup(job.rows), apparelAttributeValues)
            productCsvImportHelper.saveErrors(job.fileName, errors)
            saveJobState(job, importSuccessful = errors.isEmpty())
        } catch (e: Exception) {
            logger.error(e, "Exception encountered in Csv Importer")
            productCsvImportHelper.saveFatalError(job.fileName, e)
            productCsvImportHelper.markJobAsFailedWithFatalError(job.fileName)
            saveJobState(job, importSuccessful = false)
        }
    }

    private fun loadApparelAttributes(): List<ProductTaxonomyAttributeValues> {
        val apparelAttributeSlugs = setOf(ApparelAttributeSlugs.CARE_INSTRUCTIONS.id, ApparelAttributeSlugs.SEASON.id)
        return taxonomyLoader.getAllAttributesAndValues()
            .mapNotNull { it.attribute }
            .filter { it.slug in apparelAttributeSlugs }
            .map { taxonomyLoader.getProductAttributeValues(it.token!!.toToken()) }
    }

    private fun importProductRowGroup(
        job: ImportProductCsvImportJob,
        group: ProductRowGroup,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
    ): List<ProductCsvError> {
        val result = duplicateNamedActiveProductsValidator.validate(group, job.brandToken.toToken())
        if (result is CsvResult.Failure) {
            return result.error
        }

        val error = createOrUpdateProducts(job, group, apparelAttributeValues)
        return listOfNotNull(error)
    }

    private fun createOrUpdateProducts(
        job: ImportProductCsvImportJob,
        group: ProductRowGroup,
        apparelAttributeValues: List<ProductTaxonomyAttributeValues>,
    ): ProductCsvError? {
        val brandToken = job.brandToken.toToken<BRAND>()

        try {
            return when (val result = productConverter.convert(group, brandToken, apparelAttributeValues)) {
                is ConvertResult.Failure -> result.error
                is ConvertResult.Success -> createOrUpdateProduct(job, result.product, group.productRow)
            }
        } catch (e: ApiException) {
            return ProductCsvError(
                rowNumber = group.productRow.number.toLong(),
                description = e.message ?: e.javaClass.name,
                type = ProductCsvError.Type.INVALID_PRODUCT,
            )
        } catch (e: Exception) {
            return ProductCsvError(
                rowNumber = group.productRow.number.toLong(),
                description = "Exception building product: ${e.message}",
                type = ProductCsvError.Type.FATAL_EXCEPTION,
            )
        }
    }

    private fun createOrUpdateProduct(
        job: ImportProductCsvImportJob,
        productData: Product,
        row: IRow,
    ): ProductCsvError? {
        val productCreationSource = productCreationSourceTracker.getSourceForUserWith(
            createdWith = Product.CreatedWith.ADMIN_BULK_IMPORT_CSV,
            userToken = job.submittedByUserToken,
        ).toProto()

        return try {
            val productDataWithInventory = stripInventoryIfPosManaged(job, productData, row)
            val productDataWithCdnUrlImages = uploadProductImagesToCdn(job, productDataWithInventory)
            val sanitizedProduct = ProductLifecycleStateSanitizer.sanitizeInputProductState(productDataWithCdnUrlImages)
                .toBrandProductUpdate()
            val returnedProduct = if (sanitizedProduct.token == null) {
                catalogsCRUDApiHelper.createProduct(
                    CreateProductRequest(
                        product = sanitizedProduct,
                        source = productCreationSource,
                    ),
                ).product!!
            } else {
                catalogsCRUDApiHelper.updateProduct(
                    UpdateProductRequest(
                        product = sanitizedProduct,
                        source = productCreationSource,
                        taxonomyTypeSourceStatus = SPECIFIED_BY_BRAND,
                    ),
                ).product!!
            }

            markProductUpdated(job, returnedProduct)
            null
        } catch (e: ApiException) {
            Errors.invalidProductError(row, message = e.message ?: "api validation failed")
        } catch (e: ServiceException) {
            val message = e.localizedMessage?.let {
                stringTranslator.get(LocaleKey.Companion.ENGLISH, it.localizationKey, *it.formatArgs)
            }
            Errors.invalidProductError(row, message = message ?: "api validation failed")
        }
    }

    /**
     * For brands whose inventory is managed by an external POS (Shopify inventory sync), drops the
     * imported available units so the upload cannot overwrite POS-owned inventory and create a false
     * in-stock state (FD-346082). The RPC is only issued when the row actually carries inventory.
     *
     * Surfaces a non-fatal notice in the uploader's import report so they understand why their
     * quantities were ignored, while the product itself still imports successfully.
     */
    private fun stripInventoryIfPosManaged(job: ImportProductCsvImportJob, productData: Product, row: IRow): Product {
        if (!PosManagedInventorySanitizer.hasImportedInventory(productData)) {
            return productData
        }
        val brandToken = job.brandToken.toToken<BRAND>()
        if (!brandInventorySyncStatusChecker.isInventoryManagedByPos(brandToken)) {
            return productData
        }
        logger.warn(
            "Brand $brandToken has POS inventory sync enabled; ignoring imported inventory for " +
                "product '${productData.name}' (${productData.token}) from CSV import ${job.fileName}",
        )
        productCsvImportHelper.saveErrors(
            job.fileName,
            listOf(Errors.inventoryIgnoredForPosSync(rowNumber = row.number, productName = productData.name)),
        )
        return PosManagedInventorySanitizer.stripImportedInventory(productData)
    }

    private fun markProductUpdated(job: ImportProductCsvImportJob, product: Product) {
        transactor.callPrimary { session ->
            val dbJob = session.load(job.jobId)
            dbJob.state = DbCatalogsProductCsvImportJob.State.PRODUCT_UPLOADED
            dbJob.productId = ProductQueries.findIdByToken(session, product.token!!.toToken())
            session.update(dbJob)
        }
    }

    private fun saveJobState(job: ImportProductCsvImportJob, importSuccessful: Boolean) {
        transactor.callPrimary { session ->
            val dbJob = session.load(job.jobId)
            dbJob.state = if (importSuccessful) {
                DbCatalogsProductCsvImportJob.State.COMPLETED
            } else {
                DbCatalogsProductCsvImportJob.State.FAILED
            }
            dbJob.completedAt = clock.currentDateTime()
            session.update(dbJob)
        }
    }

    private fun uploadProductImagesToCdn(job: ImportProductCsvImportJob, productData: Product): Product {
        val ownerUserToken = job.uploaderUserToken.toToken<USER>()
        val productImagesWithCdnUrl = convertToCdnImages(productData.images, ownerUserToken)

        val optionsImagesWithCdnUrl = productData.options.map {
            it.copy(images = convertToCdnImages(it.images, ownerUserToken))
        }

        return productData.copy(images = productImagesWithCdnUrl, options = optionsImagesWithCdnUrl)
    }

    private fun convertToCdnImages(imagesToConvert: List<Image>, ownerUserToken: Token<USER>): List<Image> {
        return imagesToConvert.map { image ->
            val imageUrl = image.url!!.toHttpUrl()

            if (!imageUrlValidator.inFaireCdn(imageUrl)) {
                val imageBytes = imageDownloader.download(imageUrl)
                    ?: throw FailedImageUploadException(
                        type = CANNOT_UPLOAD_IMAGE,
                        localizedMessage = LocalizedMessage("images.failed_upload", imageUrl),
                    )
                val cdnImage = internalImageClient.upload(
                    imageData = imageBytes.toByteString(),
                    ownerUserToken = ownerUserToken,
                )
                image.copy(url = cdnImage.url)
            } else {
                image
            }
        }.filter { it.url != null }
    }
}
