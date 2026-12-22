package com.faire.catalogs.persistence.prepack.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollectionItem
import com.faire.catalogs.persistence.replicated.DbCatalogBrand
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.persistence.translations.entities.DbCatalogsExposedLocalizableEntity
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.UserTranslateStringUtils
import com.faire.common.filterNotNullValues
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.LocaleKey
import com.faire.localization.Translation
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.prepack.ProductCollectionDatabaseConstants.EN_DASH
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.UserTranslatedString
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

private val logger = Logger.getLogger(ProductArea.PREPACKS)

@TagProductArea(ProductArea.PREPACKS)
@YawnEntity
@Entity
@Table(name = "product_collections")
class DbCatalogProductCollection() :
    DbTimestampedEntity(),
    Wireable<ProductCollection>,
    PublishableEntity<ProductCollectionEvent>,
    DbCatalogsExposedLocalizableEntity<DbCatalogProductCollection.DbLocalizedData, PREPACK>,
    SerializableForHibernateBugHHH7668 {

    @Column(insertable = true, updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogProductCollection>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PREPACK>

    @Column
    @Enumerated(EnumType.STRING)
    var state: ProductCollection.State = ProductCollection.State.DRAFT
        protected set

    @Column
    var name: String? = null
        protected set

    fun setName(
        session: WriteSession,
        newName: String,
        localeKey: LocaleKey,
    ) {
        name = newName
        setNullableField(
            session,
            localeKey,
            newName,
            DbLocalizedData::nameTranslation,
        )
    }

    @Column
    var description: String? = null

    fun setDescription(
        session: WriteSession,
        newDescription: String,
        localeKey: LocaleKey,
    ) {
        description = newDescription
        setNullableField(
            session,
            localeKey,
            newDescription,
            DbLocalizedData::descriptionTranslation,
        )
    }

    @Column
    @Enumerated(EnumType.STRING)
    var bundle: ProductCollection.CollectionBundle? = null

    @Column(name = "brand_token", insertable = true, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @NotFound(action = NotFoundAction.IGNORE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brandReference: DbCatalogBrand? = null
        protected set

    @Column
    var ordering: Int? = null

    @Column(updatable = false)
    var idempotenceToken: String? = null
        protected set

    @Column
    var hasPreorders = false

    val isActive: Boolean
        get() = state == ProductCollection.State.PUBLISHED

    fun getActiveItems(): List<DbCatalogProductCollectionItem> = items.filter { it.isActive() }

    fun getItemsSortedBySize(): List<DbCatalogProductCollectionItem> {
        val activeItems = getActiveItems()
        if (activeItems.isEmpty()) {
            return listOf()
        }

        val dbProduct = activeItems.first().productOption.product
        if (dbProduct == null) {
            logger.error("Prepack $token has null products")
            return listOf()
        }
        val variationMap = dbProduct.variationMap

        val sizeVariationEntries = variationMap.entries.filter {
            it.type == ProductVariationType.SIZE
        }

        if (sizeVariationEntries.size > 1) {
            logger.error("Prepack $token has product ${dbProduct.token} with more than one size variation")
        } else if (sizeVariationEntries.isEmpty()) {
            logger.warn(
                "Prepack $token has product ${dbProduct.token} with no size attribute (possibly it was deleted)",
            )
            return listOf()
        }

        val sizeVariationEntry = sizeVariationEntries.first()
        val sizeToOrderIndex = activeItems.asSequence()
            .mapNotNull { it.productOption.getSizeVariationValue() }
            // Map each size value to its order_index
            .map { it to sizeVariationEntry.values.indexOf(it) }
            .toMap()
        return activeItems.sortedBy { sizeToOrderIndex[it.productOption.getSizeVariationValue()] ?: 0 }
    }

    /**
     * Set this prepack product collection's description to be a prepack structure string (ie of the form 1–2–1; S–L).
     * The structure string is based on the collection's active items only.
     */
    fun setPrepackStructure() {
        val sortedItems = getItemsSortedBySize()
        if (sortedItems.isEmpty()) {
            description = ""
            return
        }

        val firstSize = sortedItems.first().productOption.getSizeVariationValue()
        val lastSize = sortedItems.last().productOption.getSizeVariationValue()
        val sizes = sortedItems.map { it.quantity }
        description = "${sizes.joinToString(EN_DASH)}; $firstSize$EN_DASH$lastSize"
    }

    fun addItems(items: Collection<DbCatalogProductCollectionItem>): DbCatalogProductCollection {
        this.items.addAll(items)
        return this
    }

    fun removeItems(
        session: WriteSession,
        itemTokens: Set<Token<PREPACK_ITEM>>,
    ): DbCatalogProductCollection {
        val toRemove = mutableListOf<DbCatalogProductCollectionItem>()
        for (item in items) {
            if (itemTokens.contains(item.token)) {
                toRemove.add(item)
            }
        }
        for (entity in toRemove) {
            session.delete(entity)
        }
        session.flush()
        items.removeAll(toRemove)
        return this
    }

    fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val dbLocalizedData = DbLocalizedData.create(
            session = session,
            productCollection = this,
            localeKey = localeKey,
            nameTranslation = name?.let { name -> Translation.userProvided(text = name) },
            descriptionTranslation = description?.let { description -> Translation.userProvided(text = description) },
        )
        localizedData.add(dbLocalizedData)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCollection {
        wireAdapter.validateContext()

        val pairsOfItemAndProduct = getActiveItems().asSequence()
            .map { productCollectionItem ->
                val product = productCollectionItem.product
                    ?: error("Prepack $token has item ${productCollectionItem.token} with null product")
                productCollectionItem to product
            }
            .sortedWith(
                compareByDescending<Pair<DbCatalogProductCollectionItem, DbCatalogProduct>> {
                    it.second.id
                }.thenBy { it.first.ordering ?: Int.MAX_VALUE },
            )

        val distinctProductsInCollection = pairsOfItemAndProduct
            .map { it.second }
            .distinctBy { it.id }
            .toList()

        val wiredProductsByToken = wireAdapter
            .toWire(distinctProductsInCollection)
            .associateBy { requireNotNull(it.token) }

        val productUntranslatedDescriptions = distinctProductsInCollection
            .associate { it.token to it.getUntranslatedDescription() }
            .filterNotNullValues()

        val collectionItems = pairsOfItemAndProduct
            .map { (productCollectionItem, product) ->
                val collectionItemProduct = wiredProductsByToken.getValue(product.token.id)
                productCollectionItem.toWireWithProduct(wireAdapter, collectionItemProduct)
            }
            .toList()

        val translatedProductNames = mutableMapOf<String, UserTranslatedString>()
        val translatedProductDescriptions = mutableMapOf<String, UserTranslatedString>()
        val dbLocalizedData = wireAdapter.getDataForLocale(this)

        for (product in wiredProductsByToken.values) {
            if (product.name != null) {
                translatedProductNames[product.token!!] = UserTranslateStringUtils.createForLocale(
                    translatedString = product.name!!,
                    translatedLocaleId = dbLocalizedData?.localeKey?.toLocaleId(),
                    originalString = product.untranslatedName,
                    originalLocaleId = product.originalLocaleId,
                )
            }

            if (product.description != null) {
                translatedProductDescriptions[product.token!!] = UserTranslateStringUtils.createForLocale(
                    translatedString = product.description!!,
                    translatedLocaleId = dbLocalizedData?.localeKey?.toLocaleId(),
                    originalString = productUntranslatedDescriptions[product.token!!.toToken()],
                    originalLocaleId = product.originalLocaleId,
                )
            }
        }

        return ProductCollection(
            token = token.id,
            idempotenceToken = idempotenceToken,
            state = state,
            name = dbLocalizedData?.nameTranslation?.text ?: name,
            description = description!!,
            items = collectionItems,
            collectionBundle = bundle,
            type = ProductCollection.Type.PREPACK,
            brandToken = brandToken.id,
            products = wiredProductsByToken.values.toList(),
            productNames = translatedProductNames,
            productDescriptions = translatedProductDescriptions,
            hasPreorders = hasPreorders,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }

    constructor(
        brandToken: Token<BRAND>,
        state: ProductCollection.State,
        idempotenceToken: String?,
        name: String?,
        description: String?,
    ) : this() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.brandToken = brandToken
        this.idempotenceToken = idempotenceToken
        this.state = state
        this.name = name
        this.description = description
    }

    @TagProductArea(ProductArea.PREPACKS)
    @YawnEntity
    @Entity
    @Table(name = "product_collections_localized_data")
    class DbLocalizedData internal constructor() :
        DbLocalizedEntity(),
        PublishableEntity<ProductCollectionLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @NotFound(action = NotFoundAction.IGNORE)
        @JoinColumn(
            name = "productCollectionToken",
            referencedColumnName = "token",
            nullable = false,
            insertable = false,
            updatable = false,
        )
        var productCollection: DbCatalogProductCollection? = null
            protected set

        @Column(nullable = false, insertable = true, updatable = false)
        lateinit var productCollectionToken: Token<PREPACK>
            protected set

        @Column(nullable = true, insertable = true, updatable = false)
        lateinit var brandToken: Token<BRAND>
            protected set

        @Column
        @Version
        override var version: Long = 0L

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var nameTranslation: DbCatalogTranslation? = null

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var descriptionTranslation: DbCatalogTranslation? = null

        override fun getEvent(wireAdapter: WireAdapter): ProductCollectionLocalizedDataEvent {
            return ProductCollectionLocalizedDataEvent(
                version = version,
                localeKey = localeKey,
                parentToken = productCollection!!.token,
                brandToken = brandToken,
                nameTranslation = nameTranslation?.toTranslation(),
                descriptionTranslation = descriptionTranslation?.toTranslation(),
            )
        }

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()

            setParent(parent as DbCatalogProductCollection)

            super.init(parent, localeKey)
        }

        private constructor(
            productCollection: DbCatalogProductCollection,
            localeKey: LocaleKey,
        ) : this() {
            this.id = Id.generate()
            setParent(productCollection)
            this.setLocale(localeKey)
        }

        private fun setParent(parent: DbCatalogProductCollection) {
            this.productCollection = parent
            this.productCollectionToken = parent.token
            this.brandToken = parent.brandToken
        }

        companion object {
            fun create(
                session: WriteSession,
                productCollection: DbCatalogProductCollection,
                localeKey: LocaleKey,
                nameTranslation: Translation?,
                descriptionTranslation: Translation?,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData(productCollection, localeKey)

                dbLocalizedData.nameTranslation = nameTranslation?.let { translation ->
                    DbCatalogTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbCatalogProductCollection::class,
                        localizableEntityToken = productCollection.token,
                        property = DbCatalogProductCollection.DbLocalizedData::nameTranslation,
                        localeKey = localeKey,
                        translation = translation,
                    )
                }
                dbLocalizedData.descriptionTranslation = descriptionTranslation?.let { translation ->
                    DbCatalogTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbCatalogProductCollection::class,
                        localizableEntityToken = productCollection.token,
                        property = DbCatalogProductCollection.DbLocalizedData::descriptionTranslation,
                        localeKey = localeKey,
                        translation = translation,
                    )
                }
                return session.save(dbLocalizedData)
            }
        }
    }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCollection", cascade = [CascadeType.ALL])
    override val localizedData: MutableList<DbLocalizedData> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCollection")
    val items = mutableListOf<DbCatalogProductCollectionItem>()

    override fun getEvent(wireAdapter: WireAdapter): ProductCollectionEvent {
        return ProductCollectionEvent(
            token = token,
            brandToken = brandToken,
            version = version,
            state = state,
            description = description,
            prepackItems = getActiveItems().map { item ->
                ProductCollectionEvent.Item(
                    token = item.token,
                    productOptionToken = item.productOptionToken!!,
                    productToken = item.productOption.productToken,
                    quantity = item.quantity,
                )
            },
            inactivePrepackItems = items
                .filter { !it.isActive() }
                .map { item ->
                    ProductCollectionEvent.Item(
                        token = item.token,
                        productOptionToken = item.productOptionToken!!,
                        productToken = item.productOption.productToken,
                        quantity = item.quantity,
                    )
                },
            extraDataForCatalogSync = ProductCollectionEvent.ExtraDataForCatalogSync(
                name = name,
                bundle = bundle,
                ordering = ordering,
                idempotenceToken = idempotenceToken,
                hasPreorders = hasPreorders,
                items = items.map { it.toEventItem() },
            ),
            createdAt = createdAt,
            updatedAt = updatedAt,
        )
    }

    fun modifyState(state: ProductCollection.State) {
        this.state = state
    }
}
