package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.BulkImportImageMatcher.ImageReconciliationResult.Error
import com.faire.catalogs.bulk_products.BulkImportImageMatcher.ImageReconciliationResult.ImagesMissing
import com.faire.catalogs.bulk_products.BulkImportImageMatcher.ImageReconciliationResult.Success
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.images.AssignedImageSelector
import com.faire.catalogs.bulk_products.images.FolderFoldedImageKeys
import com.faire.catalogs.bulk_products.images.ImageCellSplitter
import com.faire.catalogs.bulk_products.images.ImageLinkDownloadTally
import com.faire.catalogs.bulk_products.images.TooManyImageCellSeparatorsException
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric
import com.faire.catalogs.bulk_products.service.BulkImageIngestionMetricsRecorder
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator.ImageValidationResult
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MATCHED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MISSING_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_SKIPPED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.ImageDownloadFailureReasonResolver
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.catalogs.bulk_products.service.ImageHostClassResolver
import com.faire.catalogs.bulk_products.service.ImageNameNormalizer
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.SkippedImage
import com.faire.catalogs.bulk_products.service.UploadedImageKeysRedisCache
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.bulk_products.service.toWire
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.images.events.ImageEventConsumer
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.CatalogAccountUserQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.images.InternalImageClient
import com.faire.images.toImage
import com.faire.images.toImageEvent
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayInputStream

private const val MISSING_IMAGE_FILES_ERROR_KEY = "xlsx_bulk_uploader.error.missing_image_files"

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class BulkImportImageMatcher @Inject constructor(
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore,
    private val bulkImportImageDownloader: BulkImportImageDownloader,
    private val bulkProductImageValidator: BulkProductImageValidator,
    private val internalImageClient: InternalImageClient,
    private val imageEventConsumer: ImageEventConsumer,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val stringTranslator: StringTranslator,
    private val uploadedImageKeysRedisCache: UploadedImageKeysRedisCache,
    private val settings: Settings,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
    private val bulkProductUploadPeteRecorder: BulkProductUploadPeteRecorder,
) {
    fun reconcileImagesAndLogAnyErrors(
        brandToken: Token<BRAND>,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        productOrOptionDataList: List<ProductOrOptionData>,
        isDraft: Boolean,
        isEdit: Boolean,
        importLogger: ImportLogger,
        persistImages: Boolean = true,
        assignedImages: List<AssignedImage>? = null,
    ): ReconciledImages? {
        val downloadFailures = mutableListOf<ImageDownloadResult.Error>()
        val imageLinkTally = if (persistImages) ImageLinkDownloadTally() else null
        val result = reconcileImages(
            brandToken = brandToken,
            importRunToken = importRunToken,
            productOrOptionDataRows = productOrOptionDataRows,
            isDraft = isDraft,
            isEdit = isEdit,
            persistImages = persistImages,
            downloadFailures = downloadFailures,
            assignedImages = assignedImages,
            imageLinkTally = imageLinkTally,
        )
        logDownloadFailures(downloadFailures, importRunToken)
        if (imageLinkTally != null && imageLinkTally.linkCount > 0) {
            bulkProductUploadPeteRecorder.recordImageLinks(
                brandToken = brandToken,
                runToken = importRunToken,
                linkCount = imageLinkTally.linkCount,
                downloadedCount = imageLinkTally.downloadedCount,
                failedCount = imageLinkTally.failedCount,
                failedByReason = imageLinkTally.failedByReason,
                failedByHost = imageLinkTally.failedByHost,
                llmXpEnabled = imageLinkTally.llmXpEnabled,
            )
        }
        logSkippedImages(
            productOrOptionDataList = productOrOptionDataList,
            skippedImages = result.skippedImages,
            isEdit = isEdit,
            importLogger = importLogger,
        )
        return when (result) {
            is Success -> ReconciledImages(
                images = result.reconciledImages,
                processingWarnings = setOfNotNull(
                    IMAGE_SKIPPED_SAVE_AS_DRAFT.takeIf { result.skippedImages.isNotEmpty() && !isEdit },
                    IMAGE_MATCHED_SAVE_AS_DRAFT.takeIf { result.stayDraftImageAttached && !isEdit },
                ),
            )
            is ImagesMissing -> ReconciledImages(processingWarnings = setOf(IMAGE_MISSING_SAVE_AS_DRAFT))
            is Error -> {
                importLogger.logRowErrors(productOrOptionDataRows, result.error)
                null
            }
        }
    }

    /**
     * Match file names of images in sheet against any previously uploaded images.
     * If a row has no image file name and [BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728]
     * is enabled for the brand, fall back to matching an uploaded image whose file name matches the product name.
     * When [CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008] is enabled, URL downloads are
     * retried on temporary failures, image references that can't be used are skipped and returned as skipped images
     * instead of failing the product, and a new product left with no images returns [ImagesMissing].
     * When [CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113] is enabled, each row's
     * Product Images are re-read with the run's uploaded files, because the column splits the cell on spaces without
     * knowing which files were uploaded. Otherwise the Product Images stay as the column delivered them.
     * The same setting, not the Core one, turns on downloading Google Drive and Dropbox file links from the URL that
     * serves the file, and trying the GET when the HEAD is answered 400 or 403.
     * While that setting is on, non-null [assignedImages] replace the product-name fallback with the pass's planned
     * photos, which are moved from storage without consulting the cached upload listing.
     * A null from that move covers a missing object and also a failed read, because the shared S3 reader returns
     * null on both, so the job skips the photo and keeps the product either way. An exception from the move, such as a
     * brand with no owner or a failed image RPC, is never counted as a missing photo and propagates so the job retries.
     * Each distinct reference is counted once in the match and download metrics, and a failing reference counts once
     * even when it is downloaded again on later rows.
     */
    private fun reconcileImages(
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        isDraft: Boolean,
        isEdit: Boolean,
        persistImages: Boolean,
        downloadFailures: MutableList<ImageDownloadResult.Error>,
        assignedImages: List<AssignedImage>?,
        imageLinkTally: ImageLinkDownloadTally?,
    ): ImageReconciliationResult {
        val uploadedImageKeys = getImageKeys(brandToken, importRunToken)
        val uploadedImageKeysNoFileExtensions = uploadedImageKeys.associateWith { it.removeFileExtension() }
        val coreImprovementsEnabled = settings.get(
            brandToken,
            CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008,
        )
        val llmBulkUploadEnabled = llmBulkUploadAndActionsExperiment.isEnabled(brandToken)
        imageLinkTally?.llmXpEnabled = llmBulkUploadEnabled
        val folderFoldedKeys = FolderFoldedImageKeys(uploadedImageKeys.takeIf { llmBulkUploadEnabled }.orEmpty())
        val productSkus = productOrOptionDataRows.map { it.productOrOptionData.sku }
        val recordMatch = { path: BulkImageMatchMetric.Path ->
            BulkImageIngestionMetricsRecorder.recordMatch(path, coreImprovementsEnabled, dryRun = !persistImages)
        }

        if (llmBulkUploadEnabled) {
            for (row in productOrOptionDataRows) {
                row.productOrOptionData.productImages = splitProductImages(
                    productImages = row.productOrOptionData.productImages,
                    uploadedImageKeys = uploadedImageKeys,
                    isEdit = isEdit,
                )
            }
        }
        val attachedImagesByKey = assignedImages?.takeIf { llmBulkUploadEnabled }?.let {
            attachAssignedImages(it, productOrOptionDataRows, isEdit, uploadedImageKeys)
        }
        val matchImagesByProductName = attachedImagesByKey == null && settings.get(
            brandToken,
            BulkProductsMigratingSharedSetting.ENABLE_BULK_IMAGE_MATCH_BY_PRODUCT_NAME_260728,
        )

        var anyImages = false

        val imageFileNameToImage = mutableMapOf<String, Image>()
        // Make sure we can reconcile all image names in spreadsheet with what's in S3
        val unmatchedFileNames = mutableListOf<String>()
        val imageFileNameToMatchedKeys = mutableMapOf<String, MatchedKeySequencePair>()
        val imageFileNameToImageData = mutableMapOf<String, ImageDataSequencePair>()
        val skippedImages = mutableListOf<SkippedImage>()
        val recordedFailureReferences = mutableSetOf<String>()

        val errors = mutableMapOf<String, BulkImportError>()
        for (row in productOrOptionDataRows) {
            val productOrOptionData = row.productOrOptionData
            var imageFileNames = (
                productOrOptionData.productImages + listOfNotNull(productOrOptionData.optionImage)
                ).filter { it.isNotBlank() }
            var matchedByProductName = false

            if (imageFileNames.isEmpty() && matchImagesByProductName) {
                val matchedKeyByName = productOrOptionData.name?.takeIf { it.isNotBlank() }?.let { productName ->
                    val normalizedProductName = ImageNameNormalizer.normalize(productName)
                    uploadedImageKeys.firstOrNull { key ->
                        uploadedImageKeysNoFileExtensions[key].equals(normalizedProductName, ignoreCase = true)
                    } ?: folderFoldedKeys.matchProductName(normalizedProductName, productSkus)
                }

                if (matchedKeyByName != null) {
                    matchedByProductName = true
                    productOrOptionData.productImages = listOf(matchedKeyByName)
                    imageFileNames = listOf(matchedKeyByName)
                }
            }

            if (imageFileNames.isNotEmpty()) {
                anyImages = true
            }

            val existingOption = productOrOptionData.getExistingOption()
            var sequence = 0L
            for (imageFileName in imageFileNames) {
                // we've already matched the cell value, `imageFileName`, to either an uploaded image (for a file name value)
                // or downloaded the image (for url values). No need to re-process.
                if (
                    imageFileNameToImage[imageFileName] != null ||
                    imageFileNameToImageData[imageFileName] != null ||
                    imageFileNameToMatchedKeys[imageFileName] != null
                ) {
                    continue
                }

                val previouslySkipped = skippedImages.firstOrNull { it.reference == imageFileName }
                if (previouslySkipped != null) {
                    skippedImages.maybeRecordSkip(row = row, reference = imageFileName, reason = previouslySkipped.reason)
                    continue
                }

                val attachedImage = attachedImagesByKey?.get(imageFileName)
                if (attachedImage != null) {
                    imageFileNameToMatchedKeys[imageFileName] = MatchedKeySequencePair(imageFileName, sequence)
                    sequence++
                    recordMatch(BulkImageMatchMetric.Path.ofAssignedMatcherName(attachedImage.matcherName))
                    continue
                }

                // attempt to match existing images first
                val image = imageFileName.toHttpUrlOrNull()?.let { url ->
                    val stringUrl = url.toString()
                    existingOption?.images?.find { it.url == stringUrl }
                        ?: productOrOptionData.existingProduct?.images?.find { it.url == stringUrl }
                        ?: getImageBelongingToBrandByUrl(url, brandToken)
                }

                if (image != null) {
                    imageFileNameToImage[imageFileName] = image
                    recordMatch(BulkImageMatchMetric.Path.REUSED)
                    continue
                }

                val uploadedKeyMatch = matchUploadedKey(
                    normalizedImageFileName = ImageNameNormalizer.normalize(imageFileName),
                    uploadedImageKeys = uploadedImageKeys,
                    uploadedImageKeysNoFileExtensions = uploadedImageKeysNoFileExtensions,
                    folderFoldedKeys = folderFoldedKeys,
                    productSkus = productSkus,
                )

                if (uploadedKeyMatch != null) {
                    imageFileNameToMatchedKeys[imageFileName] = MatchedKeySequencePair(uploadedKeyMatch.key, sequence)
                    sequence++
                    recordMatch(if (matchedByProductName) BulkImageMatchMetric.Path.PRODUCT_NAME else uploadedKeyMatch.path)
                    continue
                }

                // If there is no match but the image is url, attempt to download and store the image
                if (imageFileName.startsWith("http://") || imageFileName.startsWith("https://")) {
                    val result = downloadImage(
                        url = imageFileName,
                        persistImages = persistImages,
                        coreImprovementsEnabled = coreImprovementsEnabled,
                        llmBulkUploadEnabled = llmBulkUploadEnabled,
                    )
                    if (result !is DownloadedImage.Failed || imageFileName !in recordedFailureReferences) {
                        recordDownload(
                            url = imageFileName,
                            result = result,
                            persistImages = persistImages,
                            coreImprovementsEnabled = coreImprovementsEnabled,
                            imageLinkTally = imageLinkTally,
                        )
                        if (result is DownloadedImage.Failed) {
                            downloadFailures.add(result.failure)
                        }
                    }
                    when (result) {
                        is DownloadedImage.Downloaded -> {
                            imageFileNameToImageData[imageFileName] = ImageDataSequencePair(result.imageBytes, sequence)
                            sequence++
                            recordMatch(BulkImageMatchMetric.Path.DOWNLOADED)
                            continue
                        }
                        is DownloadedImage.Validated -> {
                            imageFileNameToImage[imageFileName] = Image(url = imageFileName, sequence = sequence)
                            sequence++
                            recordMatch(BulkImageMatchMetric.Path.DOWNLOADED)
                            continue
                        }
                        is DownloadedImage.Failed -> errors[imageFileName] = result.failure.error
                    }
                } else if (errors[imageFileName] == null) {
                    // If no other errors were specified, attach "could not match image" error
                    errors[imageFileName] = stringTranslator.getError("xlsx_bulk_uploader.error.failed_to_match_image_file_name")
                }
                if (recordedFailureReferences.add(imageFileName)) {
                    recordMatch(BulkImageMatchMetric.Path.UNMATCHED)
                }

                if (coreImprovementsEnabled) {
                    skippedImages.maybeRecordSkip(row = row, reference = imageFileName, reason = errors.getValue(imageFileName))
                } else {
                    unmatchedFileNames.add(imageFileName)
                }
            }
        }

        val anyImagesLeft = imageFileNameToImage.isNotEmpty() ||
            imageFileNameToMatchedKeys.isNotEmpty() ||
            imageFileNameToImageData.isNotEmpty()
        if (!isEdit && coreImprovementsEnabled && !anyImagesLeft) {
            return ImagesMissing(skippedImages = skippedImages)
        }
        if (!isEdit && !anyImages && !isDraft) {
            return Error(stringTranslator.getError("xlsx_bulk_uploader.error.image_required_for_active_products"))
        }
        if (isEdit) {
            keepCurrentProductImagesIfAnySkipped(
                productOrOptionDataRows = productOrOptionDataRows,
                skippedReferences = skippedImages.mapToSet { it.reference },
                imageFileNameToImage = imageFileNameToImage,
                imageFileNameToMatchedKeys = imageFileNameToMatchedKeys,
                imageFileNameToImageData = imageFileNameToImageData,
            )
        }

        // If any images could not be matched, return an error and do not continue
        if (unmatchedFileNames.isNotEmpty()) {
            return Error(getBulkImportErrorForImages(unmatchedFileNames, errors))
        }

        if (!persistImages) {
            for ((imageFileName, matchedKeySequencePair) in imageFileNameToMatchedKeys) {
                imageFileNameToImage[imageFileName] = Image(url = imageFileName, sequence = matchedKeySequencePair.sequence)
            }
            return Success(
                reconciledImages = imageFileNameToImage,
                skippedImages = skippedImages,
                stayDraftImageAttached = attachedImagesByKey.orEmpty().values.any { it.stayDraft },
            )
        }

        // Only move all images in S3 once we're sure we don't have any matching issues (to minimize litter in image bucket)
        val missingAttachedKeys = mutableSetOf<String>()
        for ((imageFileName, matchedKeySequencePair) in imageFileNameToMatchedKeys) {
            val image = brandBulkProductImageFileStore.moveToImageBucket(
                brandToken,
                importRunToken,
                matchedKeySequencePair.matchedKey,
                matchedKeySequencePair.sequence,
            )
            if (image != null) {
                imageFileNameToImage[imageFileName] = image
                continue
            }
            val moveError = stringTranslator.getError("xlsx_bulk_uploader.error.image_unexpected_error", imageFileName)
            if (attachedImagesByKey?.containsKey(imageFileName) != true) {
                return Error(moveError)
            }
            missingAttachedKeys += imageFileName
            skippedImages.maybeRecordSkip(productOrOptionDataRows.first(), imageFileName, moveError)
        }
        if (missingAttachedKeys.isNotEmpty()) {
            if (isEdit) {
                keepCurrentProductImagesIfAnySkipped(
                    productOrOptionDataRows = productOrOptionDataRows,
                    skippedReferences = missingAttachedKeys,
                    imageFileNameToImage = imageFileNameToImage,
                    imageFileNameToMatchedKeys = imageFileNameToMatchedKeys,
                    imageFileNameToImageData = imageFileNameToImageData,
                )
            } else if (imageFileNameToImage.isEmpty() && imageFileNameToImageData.isEmpty()) {
                return ImagesMissing(skippedImages = skippedImages)
            }
        }

        val stayDraftImageAttached = attachedImagesByKey.orEmpty().values.any { assignedImage ->
            assignedImage.stayDraft && assignedImage.key in imageFileNameToImage && assignedImage.key !in missingAttachedKeys
        }
        if (imageFileNameToImageData.isEmpty()) {
            return Success(imageFileNameToImage, skippedImages, stayDraftImageAttached)
        }

        val ownerUserToken = transactor.callReplicaReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).ownerUserToken
        }
        checkNotNull(ownerUserToken) { "Brand $brandToken has no owner user to own downloaded images" }

        // Only create image records when we have successfully downloaded all images to minimize litter in the database
        for ((imageFileName, imageDataSequencePair) in imageFileNameToImageData) {
            imageFileNameToImage[imageFileName] = createImageRecord(
                imageDataSequencePair.imageBytes,
                imageDataSequencePair.sequence,
                ownerUserToken,
            )
        }

        return Success(imageFileNameToImage, skippedImages, stayDraftImageAttached)
    }

    /**
     * Rebuilds the cell from the column's space-split pieces so the splitter both bulk uploaders share reads it the
     * same way. The result replaces the row's Product Images, because the skip notes, the keep-current-images check and
     * the parser look references up there. A cell with too many separators to split safely keeps the column's pieces.
     * An edit whose cell held only placeholders also keeps them, because a blank cell on an edit clears the product's
     * photos and a placeholder must not.
     */
    private fun splitProductImages(
        productImages: List<String>,
        uploadedImageKeys: Set<String>,
        isEdit: Boolean,
    ): List<String> {
        val splitImages = try {
            ImageCellSplitter.split(productImages.joinToString(separator = " "), uploadedImageKeys)
        } catch (_: TooManyImageCellSeparatorsException) {
            return productImages
        }
        val onlyPlaceholdersOnEdit = isEdit && splitImages.isEmpty() && productImages.any { it.isNotBlank() }
        return if (onlyPlaceholdersOnEdit) productImages else splitImages
    }

    /**
     * A new product's placeholder Option Image is cleared the way the planner reads it, so it neither blocks the
     * product's assigned photos nor fails later as a broken reference.
     * A photo matched to options is written into their empty Option Image cells as well as the first row's Product
     * Images, so the parser makes it each option's image while the product keeps it once among its photos. A filled
     * Option Image cell keeps the brand's image, and the selector keeps the product within its 10-image limit counting
     * those cells, because the parser adds them to the product's images too. The returned map holds only the product
     * entries, because those are the photos the job moves and counts; an option entry reuses its product entry's photo.
     */
    private fun attachAssignedImages(
        assignedImages: List<AssignedImage>,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        isEdit: Boolean,
        uploadedImageKeys: Set<String>,
    ): Map<String, AssignedImage> {
        if (!isEdit) {
            clearPlaceholderOptionImages(productOrOptionDataRows, uploadedImageKeys)
        }
        val imagesToAttach = AssignedImageSelector.imagesToAttach(
            assignedImages = assignedImages,
            isEdit = isEdit,
            rows = productOrOptionDataRows.map { row ->
                AssignedImageSelector.Row(
                    rowNumber = row.rowNumber,
                    productImageNames = row.productOrOptionData.productImages,
                    optionImage = row.productOrOptionData.optionImage,
                )
            },
        )
        val (productImages, optionImages) = imagesToAttach.partition { it.slot == AssignedImage.PRODUCT_SLOT }
        if (productImages.isNotEmpty()) {
            productOrOptionDataRows.first().productOrOptionData.productImages = productImages.map { it.key }
        }
        val rowsByNumber = productOrOptionDataRows.associateBy { it.rowNumber }
        for (optionImage in optionImages) {
            rowsByNumber[optionImage.rowNumber]?.productOrOptionData?.optionImage = optionImage.key
        }
        return productImages.associateBy { it.key }
    }

    private fun clearPlaceholderOptionImages(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        uploadedImageKeys: Set<String>,
    ) {
        for (row in productOrOptionDataRows) {
            val optionImage = row.productOrOptionData.optionImage ?: continue
            val namesNoImage = try {
                ImageCellSplitter.split(optionImage, uploadedImageKeys).isEmpty()
            } catch (_: TooManyImageCellSeparatorsException) {
                false
            }
            if (namesNoImage) {
                row.productOrOptionData.optionImage = null
            }
        }
    }

    private fun getImageBelongingToBrandByUrl(url: HttpUrl, brandToken: Token<BRAND>): Image? {
        return transactor.callReplicaReadOnly { session ->
            val brandUserTokens = CatalogAccountUserQueries.findActiveUserTokensByBrandToken(session, brandToken)
            val image = ImageQueries.singleByUrlForOwnerTokensOrNull(session, url, brandUserTokens)
                ?.let { wireAdapter.toWire(it) }
                ?: return@callReplicaReadOnly null

            // strip the existing image of tags and type and remove token to create a new DbImage later
            image.copy(tags = listOf(), type = null, token = null)
        }
    }

    private fun getFileErrorsMessage(files: List<String>, errorsByFile: Map<String, String>): String {
        val fileMessages = files.map { fileName -> errorsByFile[fileName]?.let { "$fileName ($it)" } ?: fileName }
        return stringTranslator.concatenateListWithAnd(fileMessages)
    }

    private fun MutableList<SkippedImage>.maybeRecordSkip(
        row: ProductOrOptionDataRow,
        reference: String,
        reason: BulkImportError,
    ) {
        val productOrOptionData = row.productOrOptionData
        val productLevelNoted = any { it.reference == reference && it.columnIdentifier == PRODUCT_IMAGES }
        if (reference in productOrOptionData.productImages && !productLevelNoted) {
            add(SkippedImage(row, PRODUCT_IMAGES, reference, reason))
        }
        val optionNoted = any { it.row == row && it.reference == reference && it.columnIdentifier == OPTION_IMAGE }
        if (reference == productOrOptionData.optionImage && !optionNoted) {
            add(SkippedImage(row, OPTION_IMAGE, reference, reason))
        }
    }

    private fun keepCurrentProductImagesIfAnySkipped(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        skippedReferences: Set<String>,
        imageFileNameToImage: MutableMap<String, Image>,
        imageFileNameToMatchedKeys: MutableMap<String, MatchedKeySequencePair>,
        imageFileNameToImageData: MutableMap<String, ImageDataSequencePair>,
    ) {
        val productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData }
        if (productOrOptionDataList.none { data -> data.productImages.any { it in skippedReferences } }) return
        for (productOrOptionData in productOrOptionDataList) {
            val currentImages = productOrOptionData.existingProduct?.images.orEmpty()
                .mapNotNull { image -> image.url?.let { url -> url to image } }
            for ((url, image) in currentImages) {
                imageFileNameToImage.putIfAbsent(url, image)
            }
            productOrOptionData.productImages = currentImages.map { (url, _) -> url }
        }
        val referencedNames = productOrOptionDataList.flatMapTo(mutableSetOf()) { data ->
            data.productImages + listOfNotNull(data.optionImage)
        }
        imageFileNameToMatchedKeys.keys.retainAll(referencedNames)
        imageFileNameToImageData.keys.retainAll(referencedNames)
    }

    private fun logSkippedImages(
        productOrOptionDataList: List<ProductOrOptionData>,
        skippedImages: List<SkippedImage>,
        isEdit: Boolean,
        importLogger: ImportLogger,
    ) {
        for (skippedImage in skippedImages) {
            importLogger.logRowWarning(
                skippedImage.row,
                BulkImportSkippedImageNotes.warning(
                    stringTranslator = stringTranslator,
                    productOrOptionDataList = productOrOptionDataList,
                    skippedImage = skippedImage,
                    isEdit = isEdit,
                ),
            )
        }
    }

    /**
     * Finds the uploaded key for a cell value and tells which path matched it, so the match counter can be split by
     * exact name and name without extension. A brand who drops a folder of photos still types each photo's own name in
     * the template, so a name that matches no whole key falls back to [folderFoldedKeys], which holds keys only while
     * the LLM Bulk Upload and Actions experiment is on for the brand. A file in several folders goes to the one folder
     * named after one of [productSkus] or their style, or to none.
     */
    private fun matchUploadedKey(
        normalizedImageFileName: String,
        uploadedImageKeys: Set<String>,
        uploadedImageKeysNoFileExtensions: Map<String, String>,
        folderFoldedKeys: FolderFoldedImageKeys,
        productSkus: List<String?>,
    ): UploadedKeyMatch? {
        return matchWholeUploadedKey(normalizedImageFileName, uploadedImageKeys, uploadedImageKeysNoFileExtensions)
            ?: folderFoldedKeys.match(normalizedImageFileName, productSkus)?.let { match ->
                val path = if (match.withExtension) {
                    BulkImageMatchMetric.Path.EXACT_NAME
                } else {
                    BulkImageMatchMetric.Path.NAME_WITHOUT_EXTENSION
                }
                UploadedKeyMatch(match.key, path)
            }
    }

    private fun matchWholeUploadedKey(
        normalizedImageFileName: String,
        uploadedImageKeys: Set<String>,
        uploadedImageKeysNoFileExtensions: Map<String, String>,
    ): UploadedKeyMatch? {
        val exactKey = uploadedImageKeys.firstOrNull { it.equals(normalizedImageFileName, ignoreCase = true) }
        if (exactKey != null) {
            return UploadedKeyMatch(exactKey, BulkImageMatchMetric.Path.EXACT_NAME)
        }
        // If there isn't an exact match, try to match image name without extension
        val keyWithoutExtension = uploadedImageKeys.firstOrNull { imageKey ->
            // we support excluding the file extension in the spreadsheet, and expect that to be a more common use
            // compare the file names assuming the cell value has no file extension
            uploadedImageKeysNoFileExtensions[imageKey].equals(normalizedImageFileName, ignoreCase = true)
        } ?: uploadedImageKeys.firstOrNull { imageKey ->
            // if there's still no match, then remove the file extension from the value in the sheet as well
            uploadedImageKeysNoFileExtensions[imageKey].equals(normalizedImageFileName.removeFileExtension(), ignoreCase = true)
        }
        return keyWithoutExtension?.let { UploadedKeyMatch(it, BulkImageMatchMetric.Path.NAME_WITHOUT_EXTENSION) }
    }

    /**
     * Maps a download that throws to a failed result with a typed reason, so the failure can be counted like any other
     * failed download while brands still see the generic fetch error.
     */
    private fun downloadImage(
        url: String,
        persistImages: Boolean,
        coreImprovementsEnabled: Boolean,
        llmBulkUploadEnabled: Boolean,
    ): DownloadedImage {
        return try {
            downloadAndStoreImage(
                url = url,
                limits = ImageDownloadLimits.forExperiment(llmBulkUploadEnabled),
                persistImages = persistImages,
                retryTransientFailures = coreImprovementsEnabled,
                tryGetWhenHeadRejected = llmBulkUploadEnabled,
                rewriteShareLinks = llmBulkUploadEnabled,
                mentionWebp = llmBulkUploadEnabled,
            )
        } catch (exception: Exception) {
            logger.warn(exception, "Error while downloading image for bulk upload")
            DownloadedImage.Failed(
                ImageDownloadResult.Error(
                    error = stringTranslator.getError("xlsx_bulk_uploader.error.failed_to_fetch_image"),
                    reason = ImageDownloadFailureReasonResolver.forException(exception),
                ),
            )
        }
    }

    /**
     * Counts a download by the class of its host and, when it failed, by its reason, so failures can be traced to a
     * hosting provider without tagging raw URLs.
     */
    private fun recordDownload(
        url: String,
        result: DownloadedImage,
        persistImages: Boolean,
        coreImprovementsEnabled: Boolean,
        imageLinkTally: ImageLinkDownloadTally?,
    ) {
        val hostClass = ImageHostClassResolver.resolve(url)
        val failureReason = (result as? DownloadedImage.Failed)?.failure?.reason
        BulkImageIngestionMetricsRecorder.recordDownload(hostClass, failureReason, coreImprovementsEnabled, dryRun = !persistImages)
        imageLinkTally?.record(hostClass.name, failureReason?.name)
    }

    /**
     * Writes one line per call that summarizes the failed downloads by reason and HTTP status, so a brand's failures
     * are visible without a line per URL.
     */
    private fun logDownloadFailures(
        downloadFailures: List<ImageDownloadResult.Error>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ) {
        if (downloadFailures.isEmpty()) return
        logger.info(
            message = "Image downloads failed during bulk upload",
            metadata = mapOf(
                "bulk-product-import-run-token" to importRunToken.id,
                "failure-count" to downloadFailures.size,
                "failures-by-reason" to downloadFailures.groupingBy { it.reason.name }.eachCount(),
                "failures-by-http-status" to downloadFailures.mapNotNull { it.httpStatus?.toString() }.groupingBy { it }.eachCount(),
            ),
        )
    }

    private fun downloadAndStoreImage(
        url: String,
        limits: ImageDownloadLimits,
        persistImages: Boolean,
        retryTransientFailures: Boolean,
        tryGetWhenHeadRejected: Boolean,
        rewriteShareLinks: Boolean,
        mentionWebp: Boolean,
    ): DownloadedImage {
        var downloadedImageBytes: ByteArray? = null
        val result = bulkImportImageDownloader.downloadImage(
            url,
            limits,
            retryTransientFailures,
            tryGetWhenHeadRejected,
            rewriteShareLinks,
        ) { inputStream ->
            val imageBytes = inputStream.readAllBytes()
            val simpleImageInfo = ByteArrayInputStream(imageBytes).use { byteInputStream ->
                val typeValidationResult = bulkProductImageValidator.validateImageType(byteInputStream, mentionWebp)
                when (typeValidationResult) {
                    is ImageValidationResult.Success -> typeValidationResult.simpleImageInfo
                    is ImageValidationResult.Error -> return@downloadImage ImageDownloadResult.Error(
                        error = typeValidationResult.error,
                        reason = typeValidationResult.reason,
                    )
                }
            }

            val dimensionValidationResult = bulkProductImageValidator.validateImageDimensionsAndSize(
                simpleImageInfo,
                imageBytes!!.size,
                limits.maxSizeInBytes,
            )
            if (dimensionValidationResult is ImageValidationResult.Error) {
                return@downloadImage ImageDownloadResult.Error(
                    error = dimensionValidationResult.error,
                    reason = dimensionValidationResult.reason,
                )
            }

            downloadedImageBytes = imageBytes
            ImageDownloadResult.SuccessWithoutPersist
        }
        return when (result) {
            is ImageDownloadResult.Error -> DownloadedImage.Failed(result)
            is ImageDownloadResult.Success, ImageDownloadResult.SuccessWithoutPersist -> {
                val imageBytes = downloadedImageBytes
                if (persistImages && imageBytes != null) {
                    DownloadedImage.Downloaded(imageBytes)
                } else {
                    DownloadedImage.Validated
                }
            }
        }
    }

    private fun getBulkImportErrorForImages(
        unmatchedFileNames: List<String>,
        errors: Map<String, BulkImportError>,
    ): BulkImportError {
        return BulkImportError(
            englishMessage = stringTranslator.get(
                LocaleKey.ENGLISH,
                MISSING_IMAGE_FILES_ERROR_KEY,
                getFileErrorsMessage(unmatchedFileNames, errors.mapValues { it.value.englishMessage }),
            ),
            localizedMessage = stringTranslator.get(
                MISSING_IMAGE_FILES_ERROR_KEY,
                getFileErrorsMessage(unmatchedFileNames, errors.mapValues { it.value.localizedMessage }),
            ),
            key = MISSING_IMAGE_FILES_ERROR_KEY,
            code = BulkImportIssueCodeInfo.codeForKey(MISSING_IMAGE_FILES_ERROR_KEY),
        )
    }

    private fun createImageRecord(
        imageBytes: ByteArray,
        sequence: Long,
        ownerUserToken: Token<USER>,
    ): Image {
        val uploadedImage = internalImageClient.upload(
            imageData = imageBytes.toByteString(),
            ownerUserToken = ownerUserToken,
        )
        val sequencedImage = internalImageClient.updateImages(
            listOf(UpdateImagesRequest.ImageUpdate(token = uploadedImage.token, sequence = sequence)),
        ).single()
        imageEventConsumer.consumeBatch(listOf(sequencedImage.toImageEvent()))
        return sequencedImage.toImage()
    }

    private fun getImageKeys(
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): Set<String> {
        return uploadedImageKeysRedisCache.getCacheValue(importRunToken) ?: run {
            val imageKeys = brandBulkProductImageFileStore.getImageKeys(brandToken, importRunToken)
            uploadedImageKeysRedisCache.setCacheValue(importRunToken, imageKeys)
            imageKeys
        }
    }

    sealed interface ImageReconciliationResult {
        val skippedImages: List<SkippedImage>

        /**
         * [stayDraftImageAttached] tells that a photo the pass assigned from a matcher configured to keep new products
         * in Draft is on the product, so the job can save it as Draft for the brand to check the match first. It is
         * read from the photos attached in this call, not from the job's list, so a list the experiment turned off at
         * job time never raises it. A commit counts only photos moved from storage; a dry run counts every attached
         * photo, because nothing is moved.
         */
        class Success(
            val reconciledImages: Map<String, Image>,
            override val skippedImages: List<SkippedImage> = listOf(),
            val stayDraftImageAttached: Boolean = false,
        ) : ImageReconciliationResult

        class ImagesMissing(override val skippedImages: List<SkippedImage> = listOf()) : ImageReconciliationResult

        class Error(val error: BulkImportError) : ImageReconciliationResult {
            override val skippedImages: List<SkippedImage> = listOf()
        }
    }
}

internal class ReconciledImages(
    val images: Map<String, Image> = mapOf(),
    val processingWarnings: Set<BulkProductsProcessingWarning> = setOf(),
)

private fun String.removeFileExtension(): String {
    return if (indexOf(".") < 0) {
        this
    } else {
        replaceAfterLast(".", "").dropLast(1)
    }
}

private class UploadedKeyMatch(val key: String, val path: BulkImageMatchMetric.Path)
private class MatchedKeySequencePair(val matchedKey: String, val sequence: Long)
private class ImageDataSequencePair(val imageBytes: ByteArray, val sequence: Long)

private sealed interface DownloadedImage {
    class Downloaded(val imageBytes: ByteArray) : DownloadedImage
    data object Validated : DownloadedImage
    class Failed(val failure: ImageDownloadResult.Error) : DownloadedImage
}
