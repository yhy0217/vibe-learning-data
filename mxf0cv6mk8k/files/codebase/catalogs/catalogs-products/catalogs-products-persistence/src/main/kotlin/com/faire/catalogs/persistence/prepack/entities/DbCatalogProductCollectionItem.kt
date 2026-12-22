package com.faire.catalogs.persistence.prepack.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.images.ProductImageViews
import com.faire.images.asProductImageCandidates
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductOption
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

@YawnEntity
@Entity
@Table(name = "product_collection_items")
class DbCatalogProductCollectionItem :
    DbTimestampedEntity,
    DbExposedEntity<PREPACK_ITEM>,
    Wireable<ProductCollectionItem> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductCollectionItem>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PREPACK_ITEM>

    @Column
    @Version
    var version: Long = 0
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_collection_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    lateinit var productCollection: DbCatalogProductCollection
        protected set

    @Column(name = "product_collection_token")
    var productCollectionToken: Token<PREPACK>? = null

    /**
     * Must be non-null. Will be made non-null in a future PR.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    private var _productOption: DbCatalogProductOption? = null

    val product: DbCatalogProduct?
        get() = when {
            // If the checkNotNull fails, something was wrong because we created the Prepack _before_ the option.
            hasProductOption() -> checkNotNull(_productOption) { "productOption must exist" }.product
            else -> null
        }

    @Column(name = "product_option_token")
    var productOptionToken: Token<PRODUCT_OPTION>? = null

    fun hasProductOption(): Boolean = productOptionToken != null

    val productOption: DbCatalogProductOption
        get() {
            if (productOptionToken == null) {
                error(
                    "Prepacks in starters do not have productOption set. " +
                        "Did you mean to access childProductCollection?",
                )
            }
            return _productOption ?: error("Product Option is not synced yet, please try later.")
        }

    @Column(nullable = false)
    var quantity: Long = 0

    @Column
    var ordering: Int? = null

    private constructor(
        collection: DbCatalogProductCollection,
        productOption: DbCatalogProductOption,
        quantity: Long,
        ordering: Int?,
    ) : super() {
        id = Id.generate()
        token = Token.generate()
        productCollection = collection
        productCollectionToken = collection.token
        _productOption = productOption
        productOptionToken = productOption.token
        this.quantity = quantity
        this.ordering = ordering
    }

    fun isActive(): Boolean = hasProductOption() && !productOption.states.isDeleted

    override fun toWire(wireAdapter: WireAdapter): ProductCollectionItem {
        val product = productOption.product?.let { wireAdapter.toWire(it) }
        return toWireWithProduct(wireAdapter, product)
    }

    internal fun toWireWithProduct(wireAdapter: WireAdapter, product: Product?): ProductCollectionItem {
        require(product?.id == productOption.product?.id?.longValue()) {
            "given product needs to be the product of collection item"
        }
        // We first try to extract the option from the wired DbProduct. This lets us take advantage of the product
        // wire-cache. If for some reason that doesn't find the option properly, then we fall back to wiring the option
        // directly.
        val option = product?.options?.singleOrNull { it.token == productOptionToken!!.id }
            ?: wireAdapter.toWire(productOption)

        val optionDisplayName = getOptionDisplayName(product, option)
        val productOptionName = option.name

        return ProductCollectionItem(
            token = token.id,
            brandToken = product?.brandToken,
            productToken = product?.token,
            productOptionToken = productOptionToken?.id,
            quantity = quantity,
            productName = product?.name,
            productLifecycleState = product?.lifecycleState,
            productOptionName = productOptionName,
            image = selectPrepackItemImage(option = option, product = product),
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            productOptionDisplayName = optionDisplayName,
            productOption = option,
            childProductCollection = null,
            ordering = ordering,
        )
    }

    private fun getOptionDisplayName(product: Product?, option: ProductOption): String {
        return if (product?.options?.size != 1) {
            option.displayName!!
        } else {
            ""
        }
    }

    /** Preserves legacy prepack display behavior: option's own best image first, then full parent product fallback. */
    private fun selectPrepackItemImage(option: ProductOption, product: Product?): Image? {
        return ProductImages.selectImage(
            candidates = option.images.asProductImageCandidates(ProductImages.Relationship.DIRECT_OPTION),
            selection = ProductImages.Selection.PRIMARY_WITHIN_SCOPE,
            imageView = ProductImageViews.protoImage,
        ) ?: product?.let(::selectProductImage)
    }

    private fun selectProductImage(product: Product): Image? {
        val candidates = product.images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT) +
            product.options.flatMap { option ->
                option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
            }

        return ProductImages.selectImage(
            candidates = candidates,
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.protoImage,
        )
    }

    internal fun toEventItem(): ProductCollectionEvent.ItemForCatalogSync = ProductCollectionEvent.ItemForCatalogSync(
        token = token,
        productOptionToken = productOptionToken,
        productToken = productOption.productToken,
        quantity = quantity,
        childProductCollectionToken = null,
        ordering = ordering,
    )

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            collection: DbCatalogProductCollection,
            productOption: DbCatalogProductOption,
            quantity: Long,
            ordering: Int?,
        ): DbCatalogProductCollectionItem {
            require(quantity > 0)
            return session.save(
                DbCatalogProductCollectionItem(
                    collection = collection,
                    productOption = productOption,
                    quantity = quantity,
                    ordering = ordering,
                ),
            )
        }
    }
}
