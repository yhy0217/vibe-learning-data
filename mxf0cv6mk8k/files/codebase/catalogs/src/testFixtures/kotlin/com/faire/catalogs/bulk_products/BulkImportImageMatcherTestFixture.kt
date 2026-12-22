package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.HostClass
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.Outcome
import com.faire.catalogs.bulk_products.metrics.BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS
import com.faire.catalogs.bulk_products.metrics.BulkImageIngestionLabelScope.Labels.DRY_RUN
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric.Path
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.IMAGE
import com.faire.core.cache.WireAdapter
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.images.InternalImageClient
import com.faire.images.SimpleImageInfo
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.retailers.internal_service.InternalImage
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.faire.settings.Settings
import com.google.inject.Provider
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import okio.ByteString
import java.io.ByteArrayInputStream
import java.io.InputStream

private const val FETCH_FAILED_REASON_KEY = "xlsx_bulk_uploader.error.failed_to_fetch_image"

internal class BulkImportImageMatcherTestFixture @Inject constructor(
    private val transactor: Transactor,
    private val brandBuilderProvider: Provider<BrandBuilder>,
    private val stringTranslator: StringTranslator,
    private val wireAdapter: WireAdapter,
) {
    fun assertMatchCount(path: Path, coreImprovements: Boolean, dryRun: Boolean, count: Int) {
        matchMetric(path, coreImprovements, dryRun).hasCountOf(count)
    }

    fun matchMetric(path: Path, coreImprovements: Boolean, dryRun: Boolean): MetricAssert.CounterAssert<BulkImageMatchMetric, Long> =
        assertThatMetric(BulkImageMatchMetric).withLabels(
            BulkImageMatchMetric.Labels.PATH withValue path,
            CORE_IMPROVEMENTS withValue coreImprovements,
            DRY_RUN withValue dryRun,
        )

    fun downloadMetric(
        outcome: Outcome,
        reason: BulkImageFailureReason?,
        hostClass: HostClass,
        coreImprovements: Boolean = true,
        dryRun: Boolean = true,
    ): MetricAssert.CounterAssert<BulkImageDownloadMetric, Long> = assertThatMetric(BulkImageDownloadMetric).withLabels(
        BulkImageDownloadMetric.Labels.OUTCOME withValue outcome,
        BulkImageDownloadMetric.Labels.REASON withValue reason,
        BulkImageDownloadMetric.Labels.HOST_CLASS withValue hostClass,
        CORE_IMPROVEMENTS withValue coreImprovements,
        DRY_RUN withValue dryRun,
    )

    fun seedBrandWithOwner(): Token<BRAND> {
        return brandBuilderProvider.get().build().token
    }

    fun skippedNote(key: String, image: String, reasonKey: String): String {
        return stringTranslator.get(key, mapOf("image" to image, "reason" to stringTranslator.get(reasonKey)))
    }

    fun reconcileNewProduct(
        matcher: BulkImportImageMatcher,
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        rows: List<ProductOrOptionDataRow>,
        importLogger: RecordingImportLogger,
        assignedImages: List<AssignedImage>? = null,
        persistImages: Boolean = true,
    ): ReconciledImages? {
        return matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = rows,
            importRunToken = importRunToken,
            productOrOptionDataList = rows.map { it.productOrOptionData },
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = persistImages,
            assignedImages = assignedImages,
        )
    }

    fun buildMatcher(
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        uploadedImageKeys: Set<String>,
        movedKeys: MutableList<String> = mutableListOf(),
        movedSequences: MutableList<Long> = mutableListOf(),
        keysMissingFromStorage: Set<String> = setOf(),
        keysFailingOnMove: Set<String> = setOf(),
        uploadedImageCount: MutableList<ByteArray> = mutableListOf(),
        downloadedUrls: MutableList<String> = mutableListOf(),
        failingUrls: Set<String> = setOf(),
        throwingUrls: Map<String, Exception> = mapOf(),
        downloadRetryFlags: MutableList<Boolean> = mutableListOf(),
        headRejectionGetFlags: MutableList<Boolean> = mutableListOf(),
        shareLinkRewriteFlags: MutableList<Boolean> = mutableListOf(),
        coreImprovementsEnabled: Boolean = false,
        llmBulkUploadAndActionsEnabled: Boolean = true,
        matchImagesByProductName: Boolean = false,
        dimensionValidationFailure: BulkImageFailureReason? = null,
        bulkImportImageDownloader: BulkImportImageDownloader? = null,
        bulkProductImageValidator: BulkProductImageValidator? = null,
    ): BulkImportImageMatcher {
        val brandBulkProductImageFileStore = mockk<BrandBulkProductImageFileStore> {
            every { getImageKeys(brandToken, importRunToken) } returns uploadedImageKeys
            every { moveToImageBucket(brandToken, importRunToken, any(), any()) } answers {
                val key = arg<String>(2)
                check(key !in keysFailingOnMove) { "Moving $key to the image bucket failed" }
                if (key in keysMissingFromStorage) {
                    null
                } else {
                    movedKeys.add(key)
                    movedSequences.add(arg(3))
                    Image(url = "https://cdn.example.com/$key")
                }
            }
        }
        val internalImageClient = mockk<InternalImageClient> {
            every { upload(any(), any(), any()) } answers {
                uploadedImageCount.add(firstArg<ByteString>().toByteArray())
                InternalImage(token = Token.generate<IMAGE>().id, url = "https://cdn.example.com/uploaded")
            }
            every { updateImages(any()) } answers {
                firstArg<List<UpdateImagesRequest.ImageUpdate>>().map { update ->
                    InternalImage(
                        token = update.token,
                        version = 1L,
                        url = "https://cdn.example.com/uploaded",
                        sequence = update.sequence,
                    )
                }
            }
        }
        val settings = mockk<Settings>(relaxed = true) {
            every {
                get(brandToken, BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728)
            } returns matchImagesByProductName
            every { get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns coreImprovementsEnabled
        }

        val simpleImageInfo = mockk<SimpleImageInfo>(relaxed = true)
        val mockBulkProductImageValidator = mockk<BulkProductImageValidator> {
            every { validateImageType(any(), any()) } returns
                BulkProductImageValidator.ImageValidationResult.Success(simpleImageInfo)
            every { validateImageDimensionsAndSize(any(), any(), any()) } returns if (dimensionValidationFailure == null) {
                BulkProductImageValidator.ImageValidationResult.Success(simpleImageInfo)
            } else {
                BulkProductImageValidator.ImageValidationResult.Error(
                    error = stringTranslator.getError("xlsx_bulk_uploader.error.image_dimension_too_large", 12_000),
                    reason = dimensionValidationFailure,
                )
            }
        }

        return BulkImportImageMatcher(
            brandBulkProductImageFileStore = brandBulkProductImageFileStore,
            bulkImportImageDownloader = bulkImportImageDownloader ?: mockk<BulkImportImageDownloader> {
                every { downloadImage(any(), any(), any(), any(), any(), any()) } answers {
                    downloadedUrls.add(firstArg())
                    downloadRetryFlags.add(arg(2))
                    headRejectionGetFlags.add(arg(3))
                    shareLinkRewriteFlags.add(arg(4))
                    throwingUrls[firstArg()]?.let { throw it }
                    if (firstArg<String>() in failingUrls) {
                        ImageDownloadResult.Error(
                            error = stringTranslator.getError(FETCH_FAILED_REASON_KEY),
                            reason = BulkImageFailureReason.HTTP_4XX,
                            httpStatus = 404,
                        )
                    } else {
                        val inputStreamProcessor = invocation.args[5] as (InputStream) -> ImageDownloadResult
                        inputStreamProcessor(ByteArrayInputStream(byteArrayOf(1, 2, 3)))
                    }
                }
            },
            bulkProductImageValidator = bulkProductImageValidator ?: mockBulkProductImageValidator,
            internalImageClient = internalImageClient,
            imageEventConsumer = mockk(relaxed = true),
            transactor = transactor,
            wireAdapter = wireAdapter,
            stringTranslator = stringTranslator,
            uploadedImageKeysRedisCache = mockk {
                every { getCacheValue(importRunToken) } returns null
                every { setCacheValue(importRunToken, any()) } returns Unit
            },
            settings = settings,
            llmBulkUploadAndActionsExperiment = LlmBulkUploadAndActionsTestSupport.withLlmBulkUploadAndActions(
                brandToken,
                llmBulkUploadAndActionsEnabled,
            ),
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
        )
    }

    fun imageRow(
        productImages: List<String>,
        optionImage: String? = null,
        status: ProductOrOptionStatus = ProductOrOptionStatus.PUBLISHED,
        existingProduct: Product? = null,
        rowNumber: Int = 0,
        sku: String? = null,
        option1Name: String? = null,
        option1Value: String? = null,
    ): ProductOrOptionDataRow {
        return ProductOrOptionDataRow(
            rowNumber = rowNumber,
            productOrOptionData = ProductOrOptionData(
                existingProduct = existingProduct,
                name = "Test Product",
                optionImage = optionImage,
                productImages = productImages,
                status = status,
                sku = sku,
                option1Name = option1Name,
                option1Value = option1Value,
            ),
            rowGroupHasErrors = false,
        )
    }
}
