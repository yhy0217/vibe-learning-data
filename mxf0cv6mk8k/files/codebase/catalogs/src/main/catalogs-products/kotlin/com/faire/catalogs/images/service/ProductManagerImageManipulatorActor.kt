package com.faire.catalogs.images.service

import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.product.BrandProductUpdate

/**
 * Provides service-specific operations for updating images based on content from product updates.
 */
internal interface ProductManagerImageManipulatorActor {
    /**
     * Calls out to the Images service to create or fetch any missing images, and fixes up [brandProductUpdate] to have
     * valid image tokens to locally-stored image entities.  To be called before applying the changes to a product.
     */
    fun resolveImages(brandProductUpdate: BrandProductUpdate, ownerUserToken: Token<USER>?): BrandProductUpdate

    fun updateImages(
        existingImages: Set<Image>,
        displayableEntityHumanIdentifier: String,
        ownerUserToken: Token<USER>?,
        images: List<Image>,
    ): List<Image>

    /**
     * Reconciles image payloads after ProductManager has identified which image parents participate in the update.
     *
     * [existingImages] is parent-scoped, and [brandOwnerUserTokenProvider] is create-scoped. Implementations must not
     * invoke the provider until they know at least one valid image will be created; existing-image updates are
     * token-addressed and must stay independent of brand-owner reads.
     */
    fun updateImagesForProduct(
        productData: ValidatedProductData,
        productToken: Token<PRODUCT>?,
        productUpdateMask: FieldMaskTree<BrandProductUpdate>,
        brandOwnerUserTokenProvider: () -> Token<USER>?,
        existingImages: Map<Token<*>, Set<Image>>,
    ): ValidatedProductData

    fun linkImagesToEntity(
        session: WriteSession,
        displayableEntity: DbDisplayableEntity<*>,
        imageTokens: List<Token<IMAGE>>,
    )

    /**
     * Returns image tokens only for the product/option image parents participating in the current image update.
     *
     * The map keys are parent entity tokens, not image tokens: product-level images are keyed by [productToken], and
     * option-level images by their option tokens. That parent scope is part of the image-matching contract; an image URL
     * or token match must not let one product/option claim another product/option's mutable image entity.
     */
    fun fetchProductAndOptionImageTokens(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        includeProductImages: Boolean,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<Any>, List<Token<IMAGE>>>

    fun fetchImageEntities(
        session: ReadSession,
        imageTokens: Collection<Token<IMAGE>>,
    ): List<Image>

    data class NewImageAndIdempotenceToken(
        val image: Image,
        val humanIdentifier: String,
        val idempotenceToken: String,
    )
}
