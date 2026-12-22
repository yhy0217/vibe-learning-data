package com.faire.catalogs.products.service

import com.faire.api.common.toValidatedToken
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.brand.shop_preferences.service.DefaultProductImageTagFetcher
import com.faire.catalogs.images.service.ProductManagerImageManipulatorActor
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.entity_version.images.ImageParentVersionBumpConfig
import com.faire.images.ImageUpdater
import com.faire.images.ImageUpdater.HumanIdentifierAndImages
import com.faire.localization.StringTranslator
import com.faire.metrics.MetricsClient
import com.faire.metrics.simpleTrackExecutionTimeV2
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductImageTags
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS_API)
@Singleton
internal class ProductManagerImageManipulator @Inject constructor(
    private val defaultProductImageTagFetcher: DefaultProductImageTagFetcher,
    private val metricsClient: MetricsClient,
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider,
    private val stringTranslator: StringTranslator,
    private val transactor: Transactor,
    private val actor: ProductManagerImageManipulatorActor,
    private val imageParentVersionBumpConfig: ImageParentVersionBumpConfig,
) {
    /**
     * Calls out to the Images service to create or fetch any missing images, and fixes up [brandProductUpdate] to have
     * valid image tokens to locally-stored image entities.  To be called before applying the changes to a product.
     */
    fun resolveExistingImages(
        brandProductUpdate: BrandProductUpdate,
        ownerUserToken: Token<USER>?,
    ): BrandProductUpdate {
        return actor.resolveImages(brandProductUpdate, ownerUserToken)
    }

    /**
     * Prepares image payloads only when a create/update is actually carrying image work.
     *
     * ProductManager calls this before the product write transaction for all mutations. Keeping non-image updates on
     * the cheap path avoids brand-owner/default-tag reads and existing-image fetches that are only needed to merge or
     * create image rows. Empty option image lists are intentionally excluded from Images-service work: they still flow
     * through [productData] so the later DB write path can clear existing option image links.
     *
     * Brand-owner lookup is deliberately separated from default-tag lookup. Default tags can affect both creates and
     * updates, but the brand owner is only an Images-service create dependency; forcing it earlier makes safe
     * existing-image updates depend on unrelated brand-owner reads.
     */
    fun createAndUpdateImagesForProductData(
        productData: ValidatedProductData,
        productToken: Token<PRODUCT>?,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
    ): ValidatedProductData {
        check(!transactor.inTransaction()) {
            "Can not be called in a transaction"
        }

        if (!hasImagesToProcess(productData, productUpdateMask)) {
            return productData
        }

        val brandToken = productData.brandToken!!.toToken<BRAND>()
        // Passing the provider must not evaluate this read before the actor proves there is create work.
        val brandOwnerUserToken by lazy {
            transactor.callPrimaryReadOnly { session ->
                BrandQueries.findByToken(session, brandToken).ownerUserToken
            }
        }

        // Image parent version bumps are already covered by the surrounding ProductManager write: creates have no
        // parents yet, and updates touch the product/options in band even when only their images change.

        val payloadWithDefaultTags =
            tagImagesWithDefaultTagsIfNotAlreadyTagged(brandToken, productData, productUpdateMask)

        return metricsClient.simpleTrackExecutionTimeV2("updateImages") {
            imageParentVersionBumpConfig.skipImageParentLookupsForInBandOperation(shouldSkip = true) {
                createAndUpdateImagesForProductDataImpl(
                    productData = payloadWithDefaultTags,
                    productToken = productToken,
                    productUpdateMask = productUpdateMask,
                    brandOwnerUserTokenProvider = { brandOwnerUserToken },
                )
            }
        }
    }

    /**
     * Images-service work is needed only when there are incoming images to merge or create.
     *
     * Empty product image lists are already treated as ignore by the link step. Empty option image lists are meaningful
     * clears, but clearing links does not need owner lookup, default tags, or existing Image entities.
     */
    private fun hasImagesToProcess(
        productData: ValidatedProductData,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
    ): Boolean {
        if (productUpdateMask.contains(BrandProductUpdate::images) && productData.images.isNotEmpty()) {
            return true
        }

        return productData.validatedOptions.any { validatedOption ->
            validatedOption.updateMask.contains(BrandProductOptionUpdate::images) &&
                validatedOption.option.images.isNotEmpty()
        }
    }

    /**
     * Threads the owner provider through the merge/split stage without evaluating it.
     *
     * The actor is the first layer that can distinguish real creates from blank-url placeholders, so it owns the
     * obligation to invoke the provider only after that filtering is complete.
     */
    private fun createAndUpdateImagesForProductDataImpl(
        productData: ValidatedProductData,
        productToken: Token<PRODUCT>?,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        brandOwnerUserTokenProvider: () -> Token<USER>?,
    ): ValidatedProductData {
        val existingImages = if (productToken != null) {
            // Updating rather than creating product
            fetchImagesForProduct(
                productToken = productToken,
                includeProductImages = productUpdateMask.contains(BrandProductUpdate::images),
                productOptionTokens = productData.validatedOptions.asSequence()
                    .filter { it.updateMask.contains(BrandProductOptionUpdate::images) }
                    .mapNotNullToSet { it.option.token?.toValidatedToken() },
            )
        } else {
            // When creating a new product, there are no existing images
            mapOf()
        }

        return actor.updateImagesForProduct(
            productData = productData,
            productToken = productToken,
            productUpdateMask = productUpdateMask,
            brandOwnerUserTokenProvider = brandOwnerUserTokenProvider,
            existingImages = existingImages,
        )
    }

    fun linkImagesToEntity(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<out DbImageEntity>,
        untaggedImages: List<Image>,
    ) {
        metricsClient.simpleTrackExecutionTimeV2("linkImagesToEntity") {
            if (untaggedImages.isNotEmpty()) {
                // We ignore empty images as an empty list is considered "ignore"
                actor.linkImagesToEntity(session, displayableEntity, untaggedImages.map { it.token!!.toToken() })
            }
        }
    }

    fun updateImages(
        existingImages: Set<Image>,
        displayableEntityHumanIdentifier: String,
        ownerUserToken: Token<USER>?,
        images: List<Image>,
    ): List<Image> {
        if (images.isEmpty()) {
            return images
        }

        ImageUpdater.validateHeroImageCount(
            imagesWithIdentifiers = listOf(HumanIdentifierAndImages(displayableEntityHumanIdentifier, images)),
            catalogLocaleKey = brandCatalogLocaleKeyProvider.getDefaultLocaleKeyForCurrentSession(),
            stringTranslator = stringTranslator,
        )

        return actor.updateImages(existingImages, displayableEntityHumanIdentifier, ownerUserToken, images)
    }

    /**
     * Fetches existing images for only the image parents whose image fields are part of the current update.
     *
     * Matching is intentionally parent-scoped: product images should not satisfy option updates, and unselected options
     * should not participate in URL/token matching. The parent selection comes from the update mask so the database
     * read scales with requested image changes instead of total option count.
     */
    fun fetchImagesForProduct(
        productToken: Token<PRODUCT>,
        includeProductImages: Boolean,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<*>, Set<Image>> {
        if (!includeProductImages && productOptionTokens.isEmpty()) {
            return mapOf()
        }

        return transactor.callPrimaryReadOnly { session ->
            val entityImageTokens = actor.fetchProductAndOptionImageTokens(
                session = session,
                productToken = productToken,
                includeProductImages = includeProductImages,
                productOptionTokens = productOptionTokens,
            )

            val allImageTokens = entityImageTokens.values.asSequence()
                .flatten()

            val wiredImages = allImageTokens
                .chunked(50) { imageTokenChunk -> actor.fetchImageEntities(session, imageTokenChunk) }
                .flatten()

            val allWiredImagesByToken = wiredImages.associateBy { it.token!!.toToken<IMAGE>() }

            entityImageTokens.mapValues { (_, imageTokens) ->
                imageTokens.mapNotNullToSet { allWiredImagesByToken[it] }
            }
        }
    }

    private fun tagImagesWithDefaultTagsIfNotAlreadyTagged(
        brandToken: Token<BRAND>,
        productData: ValidatedProductData,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
    ): ValidatedProductData {
        val productImageTags = defaultProductImageTagFetcher.getDefaultProductImageTag(brandToken)
        if (productImageTags == null) {
            return productData
        }
        val taggedProductData = if (productUpdateMask.contains(BrandProductUpdate::images)) {
            productData.copy(
                images = tagImagesWithDefaultTagsIfNotAlreadyTagged(productData.images, productImageTags),
            )
        } else {
            productData
        }

        return taggedProductData.copy(
            validatedOptions = productData.validatedOptions.map { validatedOption ->
                val (option, mask) = validatedOption.option to validatedOption.updateMask
                if (!mask.contains(BrandProductOptionUpdate::images)) {
                    return@map validatedOption
                }
                validatedOption.copy(
                    option = option.copy(
                        images = tagImagesWithDefaultTagsIfNotAlreadyTagged(option.images, productImageTags),
                    ),
                )
            },
        )
    }

    private fun tagImagesWithDefaultTagsIfNotAlreadyTagged(
        imagesToUpdate: List<Image>,
        defaultImageTag: String,
    ): List<Image> {
        return imagesToUpdate.map { untaggedImage ->
            // Only apply shop preferences image tag to images not already tagged -- we can only support one
            if (untaggedImage.tags.intersect(ProductImageTags.ALL_IMAGE_TAGS).isEmpty()) {
                untaggedImage.copy(tags = untaggedImage.tags + defaultImageTag)
            } else {
                untaggedImage
            }
        }
    }
}
