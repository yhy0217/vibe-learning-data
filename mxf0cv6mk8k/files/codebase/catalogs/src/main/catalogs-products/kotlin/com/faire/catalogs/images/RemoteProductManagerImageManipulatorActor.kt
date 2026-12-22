package com.faire.catalogs.images

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.images.events.ImageEventConsumer
import com.faire.catalogs.images.service.NewImageIdempotenceTokenResolver
import com.faire.catalogs.images.service.ProductManagerImageManipulatorActor
import com.faire.catalogs.images.service.ProductManagerImageManipulatorActor.NewImageAndIdempotenceToken
import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage
import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.getStyleName
import com.faire.core.session.SessionData
import com.faire.images.ImageUpdater
import com.faire.images.ImageUpdater.HumanIdentifierAndImages
import com.faire.images.InternalImageClient
import com.faire.images.toImage
import com.faire.images.toImageEvent
import com.faire.localization.StringTranslator
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.retailers.internal_service.UpdateImagesRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

/**
 * Ensures image tokens in product mutations refer to image rows that exist locally before the write transaction starts.
 *
 * ProductManager invokes this before validation for all mutations, including name/description-only updates. No-image
 * payloads intentionally stay out of the read-transaction/RPC path so non-image edits do not pay product/option lookup
 * costs. Variation-map images are the exception: token-bearing entries may need to be fetched from Images service into
 * catalogs, but this actor must not create new variation-map images.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class RemoteProductManagerImageManipulatorActor @Inject constructor(
    private val catalogsDatabase: CatalogsDatabase,
    private val wireAdapter: WireAdapter,
    private val internalImageClient: InternalImageClient,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val catalogsImageFactory: CatalogsImageFactory,
    private val imageEventConsumer: ImageEventConsumer,
    private val sessionDataProvider: ActionScopedOptional<SessionData>,
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) : ProductManagerImageManipulatorActor {

    /**
     * Resolves image tokens only when a ProductManager mutation can require local image rows.
     *
     * ProductManager calls this for every mutation before validation. The short-circuit is intentional: non-image
     * updates should not open a read transaction or touch Images service plumbing, while empty option image lists must
     * continue downstream so the write path can clear existing option image links.
     */
    override fun resolveImages(
        brandProductUpdate: BrandProductUpdate,
        ownerUserToken: Token<USER>?,
    ): BrandProductUpdate {
        if (!hasImagesToResolve(brandProductUpdate)) {
            return brandProductUpdate
        }

        val variationEntryValueImages = brandProductUpdate.variationMap?.entries
            ?.flatMap { entry -> entry.entryValues.mapNotNullToSet { it.image } } ?: setOf()

        val (filteredBrandProductUpdate, imageTokensToFetch) = transactor.callPrimaryReadOnly { session ->
            filterExistingImageTokens(session, brandProductUpdate) to
                filterMissingImageTokens(
                    session = session,
                    imageTokens = variationEntryValueImages.mapNotNullToSet { it.token?.toToken() },
                )
        }
        if (imageTokensToFetch.isNotEmpty()) {
            val fetchedTokens = catalogsImageFactory.fetchExistingImages(imageTokensToFetch)
                .mapToSet { it.token!!.toToken<IMAGE>() }
            if (imageTokensToFetch.size != fetchedTokens.size) {
                val missingTokens = imageTokensToFetch - fetchedTokens
                logger.warn("Failed to fetchExistingTokens: $missingTokens")
            }
        }
        return filteredBrandProductUpdate
    }

    /**
     * Token resolution is only useful when the payload can change image identity or require local image rows.
     *
     * Empty product/option image lists are handled later as ignore/clear operations and do not need token resolution.
     * Variation-map images are resolved only when a token exists because this path may fetch existing Images-service
     * rows but must not create new ones for variation-map entries.
     */
    private fun hasImagesToResolve(brandProductUpdate: BrandProductUpdate): Boolean {
        if (brandProductUpdate.images.isNotEmpty()) {
            return true
        }

        if (brandProductUpdate.options.any { option -> option.images.isNotEmpty() }) {
            return true
        }

        return brandProductUpdate.variationMap?.entries?.any { entry ->
            entry.entryValues.any { it.image?.token != null }
        } ?: false
    }

    /**
     * Only updates. Use the token to map them.
     */
    private fun updateImagesForAll(
        inputUpdateImages: List<Image>,
    ): List<Image> {
        if (inputUpdateImages.isEmpty()) return inputUpdateImages
        require(inputUpdateImages.all { it.token != null }) {
            "All images must have a token to be updated"
        }
        val updateImages = inputUpdateImages.map { inputImage ->
            UpdateImagesRequest.ImageUpdate(
                token = inputImage.token!!,
                sequence = inputImage.sequence,
                tags = inputImage.tags,
                type = inputImage.type,
            )
        }

        val updatedImages = if (updateImages.isNotEmpty()) {
            internalImageClient.updateImages(updateImages)
        } else {
            listOf()
        }
        imageEventConsumer.consumeBatch(updatedImages.map { it.toImageEvent() })
        return updatedImages.map { it.toImage() }
    }

    /**
     * Creates are the only product-image mutation that needs a user owner.
     *
     * Keep owner resolution behind the empty-create guard so update-only mutations do not depend on brand-owner
     * replication just to send token-addressed image updates. The returned [String] is the pre-create idempotence token;
     * callers use it to map batched create responses back to the product/option payload that requested them.
     */
    private fun createImagesForAll(
        inputCreateImages: List<NewImageAndIdempotenceToken>,
        ownerUserTokenProvider: () -> Token<USER>?,
        brandToken: Token<BRAND>?,
    ): List<Pair<Image, String>> {
        if (inputCreateImages.isEmpty()) return listOf()
        val resolvedOwnerUserToken = ownerUserTokenProvider() ?: sessionDataProvider.getOrThrow().userToken!!
        val createImages = inputCreateImages.map { (image, _, idempotenceToken) ->
            image.toImageCreateRequest(
                ownerUserToken = resolvedOwnerUserToken,
                idempotenceToken = idempotenceToken,
            )
        }
        val createdImages = catalogsImageFactory.createImagesFromRequests(createImages, brandToken)

        return createdImages.map { image ->
            image.toImage() to image.idempotenceToken!!
        }
    }

    override fun updateImages(
        existingImages: Set<Image>, // by entity (product or specific option)
        displayableEntityHumanIdentifier: String,
        ownerUserToken: Token<USER>?,
        images: List<Image>,
    ): List<Image> {
        if (images.isEmpty()) return images

        val updateImages = mutableMapOf<Image, IndexedValue<Image>>()
        val newImages = mutableListOf<IndexedValue<Image>>()
        val matchedTokens = mutableSetOf<String>()

        for ((sequence, image) in images.asSequence().withIndex()) {
            val existingImage = findMatchingImage(
                candidates = existingImages,
                inputToken = image.token,
                inputUrl = image.url,
                matchedTokens = matchedTokens,
            )

            if (existingImage != null) {
                if (existingImage.token != null) {
                    matchedTokens.add(existingImage.token!!)
                }
                updateImages[image] = IndexedValue(sequence, existingImage)
            } else {
                newImages.add(IndexedValue(sequence, image))
            }
        }

        val imageUpdates = updateImages.map { entry ->
            val image = entry.key
            val (defaultSequence, existingImage) = entry.value

            UpdateImagesRequest.ImageUpdate(
                token = existingImage.token!!,
                sequence = image.sequence ?: existingImage.sequence ?: defaultSequence.toLong(),
                tags = image.tags,
                type = image.type ?: existingImage.type,
            )
        }

        val createdImages = if (newImages.isNotEmpty()) {
            val resolvedOwnerUserToken = ownerUserToken ?: sessionDataProvider.getOrThrow().userToken!!
            catalogsImageFactory.createImages(
                images = newImages.map { (s, im) -> im.copy(sequence = im.sequence ?: s.toLong()) },
                ownerUserToken = resolvedOwnerUserToken,
            )
        } else {
            listOf()
        }

        val updatedImages = internalImageClient.updateImages(imageUpdates)
        imageEventConsumer.consumeBatch(updatedImages.map { it.toImageEvent() })
        return (createdImages + updatedImages.map { it.toImage() }).sortedBy { it.sequence!! }
    }

    override fun linkImagesToEntity(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<*>,
        imageTokens: List<Token<IMAGE>>,
    ) {
        val images = ImageQueries.findByTokens(session, imageTokens)
        (displayableEntity as DbDisplayableEntity<DbCatalogImage>).setImages(images)
        session.update(displayableEntity)
    }

    override fun fetchImageEntities(session: ReadSession, imageTokens: Collection<Token<IMAGE>>): List<Image> {
        return ImageQueries.findByTokens(session, imageTokens).map { wireAdapter.toWire(it) }
    }

    override fun fetchProductAndOptionImageTokens(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        includeProductImages: Boolean,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<Any>, List<Token<IMAGE>>> {
        // Keep product and option image-parent reads separate instead of using the broad UNION query. Product updates
        // often target one option on products with many options, so fetching unselected parents would waste work and
        // make the parent-scoped matching contract easier to violate accidentally.
        val productImageTokens = if (includeProductImages) {
            catalogsDatabase.productImageQueries.fetchProductImageTokens(productToken.id) { token, imageToken ->
                token.toToken<Any>() to imageToken.toToken<IMAGE>()
            }.executeAsList()
        } else {
            listOf()
        }

        val optionImageTokens = if (productOptionTokens.isNotEmpty()) {
            catalogsDatabase.productImageQueries.fetchSelectedOptionImageTokens(
                productToken = productToken.id,
                productOptionTokens = productOptionTokens.map { it.id },
            ) { token, imageToken ->
                token.toToken<Any>() to imageToken.toToken<IMAGE>()
            }.executeAsList()
        } else {
            listOf()
        }

        return (productImageTokens + optionImageTokens).groupBy({ it.first }, { it.second })
    }

    override fun updateImagesForProduct(
        productData: ValidatedProductData,
        productToken: Token<PRODUCT>?,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        brandOwnerUserTokenProvider: () -> Token<USER>?,
        existingImages: Map<Token<*>, Set<Image>>,
    ): ValidatedProductData {
        var result = productData
        val brandToken = productData.brandToken?.toToken<BRAND>()
        val useStableIdempotenceTokens = brandToken != null &&
            settings.get(brandToken, ENABLE_STABLE_PRODUCT_IMAGE_IDEMPOTENCE_TOKENS_261112)

        fun newImageIdempotenceToken(option: BrandProductOptionUpdate?): (Int, Image) -> String = { imageIndex, image ->
            NewImageIdempotenceTokenResolver.resolve(
                stableTokensEnabled = useStableIdempotenceTokens,
                productToken = productToken,
                productIdempotenceToken = productData.idempotenceToken,
                option = option,
                imageIndex = imageIndex,
                image = image,
            )
        }

        // Keep per-parent buckets until batched RPC results return; a flat image batch cannot reconstruct which product
        // or option payload should receive each result.
        var productNewImages = listOf<NewImageAndIdempotenceToken>()
        var productUpdateImages = listOf<Image>()
        val optionNewImages = mutableMapOf<ValidatedProductOptionData, List<NewImageAndIdempotenceToken>>()
        val optionUpdateImages = mutableMapOf<ValidatedProductOptionData, List<Image>>()

        if (productUpdateMask.contains(BrandProductUpdate::images)) {
            val productImages = productData.images
            val humanIdentifier = productData.name ?: "New product"
            val newAndMergedImages = mergeExistingAndSplitImages(
                inputImages = productImages,
                existingImages = existingImages,
                parentToken = productToken,
                humanIdentifier = humanIdentifier,
                newImageIdempotenceToken = newImageIdempotenceToken(option = null),
            )
            productNewImages = newAndMergedImages.first
            productUpdateImages = newAndMergedImages.second
        }

        for (validatedOption in productData.validatedOptions) {
            val (option, mask) = validatedOption.option to validatedOption.updateMask
            if (!mask.contains(BrandProductOptionUpdate::images)) {
                continue
            }

            if (mask.contains(BrandProductOptionUpdate::images)) {
                val optionImages = option.images
                val optionToken = option.token?.toToken<PRODUCT_OPTION>()
                val humanIdentifier = option.getStyleName() ?: "New Option"
                val newAndMergedImages = mergeExistingAndSplitImages(
                    inputImages = optionImages,
                    existingImages = existingImages,
                    parentToken = optionToken,
                    humanIdentifier = humanIdentifier,
                    newImageIdempotenceToken = newImageIdempotenceToken(option),
                )
                optionNewImages[validatedOption] = newAndMergedImages.first
                optionUpdateImages[validatedOption] = newAndMergedImages.second
            }
        }

        optionNewImages.putAll(NewImageIdempotenceTokenResolver.withRepeatedTokensRandomized(optionNewImages))

        // Filter invalid create candidates before resolving the owner; blank-image payloads should not turn an
        // update-only mutation into a brand-owner read.
        val newImagesToCreate =
            (productNewImages + optionNewImages.values.flatten())
                .filter { !it.image.url.isNullOrBlank() }

        // Create first: a create rejected for an undownloadable URL must fail the mutation before any update is sent.
        val createdImages = createImagesForAll(
            inputCreateImages = newImagesToCreate,
            ownerUserTokenProvider = brandOwnerUserTokenProvider,
            brandToken = brandToken?.takeIf { useStableIdempotenceTokens },
        ).associateBy { it.second } // associate by idempotence token

        val updatedImages = updateImagesForAll(
            inputUpdateImages = productUpdateImages + optionUpdateImages.values.flatten(),
        ).associateBy { it.token!! }

        // Assign the resulting images back to their payload using the same mechanism to generate idempotence tokens.
        if (productUpdateMask.contains(BrandProductUpdate::images)) {
            val productImages =
                productUpdateImages.map { updatedImages.getValue(it.token!!) } +
                    productNewImages.map { createdImages.getValue(it.idempotenceToken).first }
            result = result.copy(images = productImages)
        }

        val updatedOptions = productData.validatedOptions.map { validatedOption ->
            val (option, mask) = validatedOption.option to validatedOption.updateMask
            if (mask.contains(BrandProductOptionUpdate::images)) {
                val optionImages =
                    optionUpdateImages.getValue(validatedOption).map { updatedImages.getValue(it.token!!) } +
                        optionNewImages.getValue(validatedOption)
                            .map { createdImages.getValue(it.idempotenceToken).first }
                validatedOption.copy(option = option.copy(images = optionImages))
            } else {
                validatedOption
            }
        }

        return result.run { copy(validatedOptions = updatedOptions) }
    }

    private fun mergeExistingAndSplitImages(
        inputImages: List<Image>,
        existingImages: Map<Token<*>, Set<Image>>,
        parentToken: Token<*>?,
        humanIdentifier: String,
        newImageIdempotenceToken: (imageIndex: Int, image: Image) -> String,
    ): Pair<List<NewImageAndIdempotenceToken>, List<Image>> {
        val matchedTokens = mutableSetOf<String>()
        val mergedImages = inputImages.mapIndexed { idx, image ->
            existingImages.mergeExistingImage(parentToken, image, idx.toLong(), matchedTokens)
        }

        // FD-296774: Band-aid fix to unblock brands with invalid hero image data.
        // Only validate when hero images actually change to avoid blocking non-image updates.
        // This allows updates like name changes to succeed even with invalid hero state.

        // Get existing hero image tokens
        val existingHeroTokens = existingImages[parentToken]
            ?.filter { it.type == Image.Type.HERO }
            ?.mapNotNull { it.token }
            ?.toSet()
            ?: setOf()

        // Get all merged hero images and identify which are new (without tokens)
        val mergedHeroImages = mergedImages.filter { it.type == Image.Type.HERO }
        val newHeroImages = mergedHeroImages.filter { it.token == null }
        val mergedHeroTokens = mergedHeroImages.mapNotNullToSet { it.token }

        // Validate if:
        // 1. New hero images are being added (images without tokens), OR
        // 2. The set of existing hero image tokens changed (different hero images)
        val heroImagesChanged = newHeroImages.isNotEmpty() || (existingHeroTokens != mergedHeroTokens)

        if (heroImagesChanged) {
            ImageUpdater.validateHeroImageCount(
                imagesWithIdentifiers = listOf(HumanIdentifierAndImages(humanIdentifier, mergedImages)),
                catalogLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession(),
                stringTranslator = stringTranslator,
            )
        }

        val mergedExistingImages = mergedImages.filter { it.token != null }
        val newImages = mergedImages.mapIndexedNotNull { imageIndex, image ->
            if (image.token != null) {
                null
            } else {
                NewImageAndIdempotenceToken(image, humanIdentifier, newImageIdempotenceToken(imageIndex, image))
            }
        }
        return Pair(newImages, mergedExistingImages)
    }

    private fun Map<Token<*>, Set<Image>>.mergeExistingImage(
        token: Token<*>?,
        inputImage: Image,
        sequence: Long,
        matchedTokens: MutableSet<String>,
    ): Image {
        val parentImages = token?.let { this[it] }

        val existingImage = parentImages?.let { images ->
            findMatchingImage(
                candidates = images,
                inputToken = inputImage.token,
                inputUrl = inputImage.url,
                matchedTokens = matchedTokens,
            )
        }?.copy()

        if (existingImage?.token != null) {
            matchedTokens.add(existingImage.token!!)
        }

        return if (existingImage == null) {
            inputImage.copy(
                token = null,
                sequence = inputImage.sequence ?: sequence.toLong(),
            )
        } else {
            inputImage.copy(
                token = existingImage.token,
                sequence = inputImage.sequence ?: existingImage.sequence ?: sequence.toLong(),
                tags = inputImage.tags,
                type = inputImage.type ?: existingImage.type,
            )
        }
    }

    /**
     * Finds a matching image from [candidates] by token or URL. Prioritizes exact token match;
     * falls back to URL if no token match is found (clients often send stale/wrong tokens, so we
     * use URL to infer intent). URL matching uses [singleOrNull] so that ambiguous cases (multiple
     * images sharing the same URL) safely return null.
     * Images whose tokens are in [matchedTokens] are excluded to prevent double-claiming.
     */
    private fun findMatchingImage(
        candidates: Collection<Image>,
        inputToken: String?,
        inputUrl: String?,
        matchedTokens: Set<String>,
    ): Image? {
        val unmatched = candidates.filter { it.token !in matchedTokens }
        val tokenMatch = inputToken?.let { token ->
            unmatched.firstOrNull { it.token == token }
        }
        if (tokenMatch != null) {
            return tokenMatch
        }
        val parsedUrl = inputUrl?.toHttpUrlOrNull() ?: return null
        return unmatched.singleOrNull { it.url?.toHttpUrlOrNull() == parsedUrl }
    }

    private fun filterMissingImageTokens(
        session: ReadSession,
        imageTokens: Set<Token<IMAGE>>,
    ): Set<Token<IMAGE>> {
        val existingTokens = ImageQueries.filterExistingTokens(session, imageTokens)
        return imageTokens - existingTokens
    }

    /**
     * Narrows client-supplied image tokens to images already attached to the same product/option owner.
     *
     * ProductManager updates carry mutable image tokens from clients that may be stale or copied from another owner.
     * Keeping this pass owner-scoped preserves the no-sharing invariant without hydrating full product/option entities:
     * same-owner tokens are preserved, stale tokens can recover through a unique same-owner URL, and all other tokens
     * are cleared so the later create/update flow creates a separate image.
     */
    private fun filterExistingImageTokens(
        session: ReadSession,
        brandProductUpdate: BrandProductUpdate,
    ): BrandProductUpdate {
        val productToken = brandProductUpdate.token?.toToken<PRODUCT>()
        val productImages = brandProductUpdate.images.filter { it.hasTokenOrUrl() }
        // The targeted option ownership query is product-scoped. Without a product token this is a create flow, so no
        // existing product/option image owner can safely participate in matching.
        val optionTokensWithImages = if (productToken != null) {
            brandProductUpdate.options
                .asSequence()
                .filter { option -> option.images.any { it.hasTokenOrUrl() } }
                .mapNotNullToSet { it.token?.toToken<PRODUCT_OPTION>() }
        } else {
            setOf()
        }
        val existingImagesByOwner = if (productToken != null) {
            fetchExistingImagesByOwner(
                session = session,
                productToken = productToken,
                includeProductImages = productImages.isNotEmpty(),
                productOptionTokens = optionTokensWithImages,
            )
        } else {
            mapOf()
        }

        val productMatchedTokens = mutableSetOf<String>()
        return brandProductUpdate.copy(
            images = productImages.map { image ->
                image.copy(
                    token = findMatchingImageToken(
                        candidates = productToken?.let { existingImagesByOwner[it] }.orEmpty(),
                        inputImage = image,
                        matchedTokens = productMatchedTokens,
                    ),
                )
            },
            options = brandProductUpdate.options.map { option ->
                val optionToken = option.token?.toToken<PRODUCT_OPTION>()
                val optionMatchedTokens = mutableSetOf<String>()
                option.copy(
                    images = option.images.filter { it.hasTokenOrUrl() }.map { image ->
                        image.copy(
                            token = findMatchingImageToken(
                                candidates = optionToken?.let { existingImagesByOwner[it] }.orEmpty(),
                                inputImage = image,
                                matchedTokens = optionMatchedTokens,
                            ),
                        )
                    },
                )
            },
        )
    }

    /**
     * Loads the minimal owner-scoped image snapshot needed for resolveImages matching.
     *
     * Ownership and image content are intentionally fetched in two steps: the SQLDelight ownership queries avoid the
     * full product/option graph, while [fetchImageEntities] keeps matching behavior based on the same wire [Image]
     * values used by the create/update path.
     */
    private fun fetchExistingImagesByOwner(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        includeProductImages: Boolean,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<*>, Set<Image>> {
        val imageTokensByOwner = fetchProductAndOptionImageTokens(
            session = session,
            productToken = productToken,
            includeProductImages = includeProductImages,
            productOptionTokens = productOptionTokens,
        )
        val imageTokens = imageTokensByOwner.values.asSequence().flatten().toSet()
        if (imageTokens.isEmpty()) {
            return mapOf()
        }

        val imagesByToken = fetchImageEntities(session, imageTokens)
            .mapNotNull { image -> image.token?.toToken<IMAGE>()?.let { it to image } }
            .toMap()

        return imageTokensByOwner.mapValues { entry ->
            entry.value.mapNotNullToSet { imagesByToken[it] }
        }
    }

    /**
     * Records successful matches in [matchedTokens] so repeated inputs for one owner cannot claim the same mutable image.
     */
    private fun findMatchingImageToken(
        candidates: Collection<Image>,
        inputImage: Image,
        matchedTokens: MutableSet<String>,
    ): String? {
        val existingToken = findMatchingImage(
            candidates = candidates,
            inputToken = inputImage.token,
            inputUrl = inputImage.url,
            matchedTokens = matchedTokens,
        )?.token
        if (existingToken != null) {
            matchedTokens.add(existingToken)
        }
        return existingToken
    }

    private fun Image.hasTokenOrUrl(): Boolean {
        return token != null || !url.isNullOrBlank()
    }
}
