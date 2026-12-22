package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityProductReferenceQueries
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.product_listing_quality.DbListingQualityMigratingReplicatedEntity
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.localization.LocaleKey
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.NEW
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.REVERTED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION_FORMATTING
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendations")
class DbCatalogProductListingQualityRecommendation :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
    Wireable<ProductListingQualityRecommendation>,
    DbListingQualityMigratingReplicatedEntity<ProductListingQualityRecommendationEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityRecommendation>
        protected set

    @Column
    override lateinit var token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>
        protected set

    @Column
    @Version
    override var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0L

    @ManyToOne(fetch = FetchType.LAZY, targetEntity = DbCatalogsListingQualityProductReference::class)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var product: DbCatalogsListingQualityProductReference

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "product_listing_quality_recommendation_batch_token")
    var batchToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>? = null
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.LISTING_QUALITY_RECOMMENDATIONS)
    @Column
    @Enumerated(EnumType.STRING)
    var state: ProductListingQualityRecommendationState = NEW
        protected set

    override val brandToken: Token<TokenType.BRAND>
        get() = product.brandToken

    @Column
    @Enumerated(EnumType.STRING)
    override var creationSource: ProductListingQualityRecommendationCreationSource = OFFLINE

    @Column(name = "review_required", nullable = false, updatable = false)
    var reviewRequired: Boolean = true
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val titleRecommendations = mutableListOf<DbCatalogProductListingQualityRecommendationTitle>()

    // Each recommendation can contain at most 1 title recommendation
    val titleRecommendation: DbCatalogProductListingQualityRecommendationTitle?
        get() = titleRecommendations.singleOrNull()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val descriptionRecommendations = mutableListOf<DbCatalogProductListingQualityRecommendationDescription>()

    // Each recommendation can contain at most 1 description recommendation
    val descriptionRecommendation: DbCatalogProductListingQualityRecommendationDescription?
        get() = descriptionRecommendations.singleOrNull()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val heroImageRecommendations = mutableListOf<DbCatalogProductListingQualityRecommendationHeroImage>()

    // Each recommendation can contain at most 1 hero image recommendation
    val heroImageRecommendation: DbCatalogProductListingQualityRecommendationHeroImage?
        get() = heroImageRecommendations.singleOrNull()

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var recommendationType: ProductListingQualityRecommendation.Type

    @Transient
    override var wasReplicated: Boolean = false

    override fun toWire(wireAdapter: WireAdapter): ProductListingQualityRecommendation {
        checkNotNull(product)
        return ProductListingQualityRecommendation(
            token = token.id,
            productView = ProductListingQualityRecommendation.ProductView(
                token = product.token.id,
                name = product.getUntranslatedName(),
                description = product.description,
                image = product.getBestImage()?.let { wireAdapter.toWire(it.asImageReference()) },
                sku = product.getNonDeletedOptions().singleOrNull()?.brandCode,
            ),
            titleRecommendation = titleRecommendation?.let { wireAdapter.toWire(it) },
            descriptionRecommendation = descriptionRecommendation?.let { wireAdapter.toWire(it) },
            heroImageRecommendation = heroImageRecommendation?.let { wireAdapter.toWire(it) },
            type = recommendationType,
            source = creationSource.toProto(),
        )
    }

    override fun sync(event: ProductListingQualityRecommendationEvent) {
        this.token = event.token
        this.productToken = event.productToken
        this.batchToken = event.batchToken
        this.state = event.state
        this.recommendationType = event.type
        this.reviewRequired = event.reviewRequired
        this.creationSource = event.recommendationCreationSource
    }

    override fun syncChildEntities(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
        if (!this::product.isInitialized) {
            this.product = ListingQualityProductReferenceQueries.referenceByToken(session, event.productToken)
        }

        syncChildEntity(session, event.titleRecommendation, this.titleRecommendation) {
            this.titleRecommendation ?: DbCatalogProductListingQualityRecommendationTitle.create()
        }
        syncChildEntity(session, event.descriptionRecommendation, this.descriptionRecommendation) {
            this.descriptionRecommendation ?: DbCatalogProductListingQualityRecommendationDescription.create()
        }
        syncChildEntity(session, event.heroImageRecommendation, this.heroImageRecommendation) {
            this.heroImageRecommendation ?: DbCatalogProductListingQualityRecommendationHeroImage.create()
        }
    }

    override fun initialize(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
        this.id = Id.generate()
    }

    fun revert() {
        this.state = REVERTED
        descriptionRecommendation?.applyReverted()
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductListingQualityRecommendationEvent {
        return ProductListingQualityRecommendationEvent(
            version = version,
            token = token,
            productToken = productToken,
            batchToken = batchToken,
            state = state,
            type = recommendationType,
            titleRecommendation = titleRecommendation?.let { titleRecommendation ->
                ProductListingQualityRecommendationEvent.TitleRecommendation(
                    recommendedTitle = titleRecommendation.recommendedTitle,
                    overrideTitle = titleRecommendation.overrideTitle,
                    replacedTitle = titleRecommendation.replacedTitle,
                    applicationRule = titleRecommendation.applicationRule,
                    modelVersion = null, // TODO - populate once title has model version in catalogs
                )
            },
            descriptionRecommendation = descriptionRecommendation?.let { descriptionRecommendation ->
                ProductListingQualityRecommendationEvent.DescriptionRecommendation(
                    recommendedDescription = descriptionRecommendation.recommendedDescription,
                    localeKey = descriptionRecommendation.localeKey?.toLocaleId(),
                    overrideDescription = descriptionRecommendation.overrideDescription,
                    replacedDescription = descriptionRecommendation.replacedDescription,
                    applicationRule = descriptionRecommendation.applicationRule,
                )
            },
            heroImageRecommendation = heroImageRecommendation?.let { heroImageRecommendation ->
                ProductListingQualityRecommendationEvent.HeroImageRecommendation(
                    recommendedImageToken = heroImageRecommendation.recommendedImageToken,
                    overrideImageToken = heroImageRecommendation.overrideImageToken,
                    replacedImageToken = heroImageRecommendation.replacedImageToken,
                    applicationRule = heroImageRecommendation.applicationRule,
                    recommendedImage = wireAdapter.toWire(heroImageRecommendation.recommendedImage),
                    overrideImage = heroImageRecommendation.overrideImage?.let { wireAdapter.toWire(it) },
                    replacedImage = heroImageRecommendation.replacedImage?.let { wireAdapter.toWire(it) },
                    modelVersion = heroImageRecommendation.modelVersion,
                )
            },
            reviewRequired = reviewRequired,
            brandToken = brandToken,
            recommendationCreationSource = creationSource,
            recommendationType = recommendationType,
        )
    }

    private inline fun <T> syncChildEntity(
        session: WriteSession,
        event: T?,
        existingChildEntity: DbCatalogProductListingQualityRecommendationChildEntity<T>?,
        childEntitySelector: (event: T) -> DbCatalogProductListingQualityRecommendationChildEntity<T>,
    ) {
        if (event == null) return
        val childEntityExists = existingChildEntity == null
        val dbChildEntity = childEntitySelector(event)
        dbChildEntity.recommendationToken = this.token
        dbChildEntity.sync(event)
        if (childEntityExists) session.save(dbChildEntity) else session.update(dbChildEntity)
    }

    fun markApplied() {
        this.state = ProductListingQualityRecommendationState.APPLIED
        descriptionRecommendation?.applyRecommended()
    }

    fun markStale() {
        this.state = ProductListingQualityRecommendationState.STALE
    }

    fun markOverwritten(overrideDescription: String?) {
        this.state = ProductListingQualityRecommendationState.OVERWRITTEN
        descriptionRecommendation?.applyEdited(overrideDescription)
    }

    fun bumpVersionForChildEntityUpdate() {
        version++
    }

    companion object {
        fun createHeroImageRecommendation(
            session: WriteSession,
            dbProduct: DbCatalogsListingQualityProductReference,
            recommendedHeroImageToken: Token<IMAGE>,
            replacedHeroImageToken: Token<IMAGE>,
            recommendationType: ProductListingQualityRecommendation.Type,
            creationSource: ProductListingQualityRecommendationCreationSource,
            state: ProductListingQualityRecommendationState,
            reviewRequired: Boolean,
            modelVersion: HeroImageRecommendation.ModelVersion =
                HeroImageRecommendation.ModelVersion.MODEL_VERSION_UNKNOWN,
        ): DbCatalogProductListingQualityRecommendation {
            val dbRecommendation = DbCatalogProductListingQualityRecommendation().apply {
                this.id = Id.generate()
                this.token = Token.generate()
                this.product = dbProduct
                this.productToken = dbProduct.token
                this.recommendationType = recommendationType
                this.reviewRequired = reviewRequired
                this.creationSource = creationSource
                this.state = state
                session.save(this)
            }

            val dbHeroImageRecommendation = DbCatalogProductListingQualityRecommendationHeroImage
                .create(
                    session = session,
                    dbRecommendation = dbRecommendation,
                    recommendedImageToken = recommendedHeroImageToken,
                    replacedImageToken = replacedHeroImageToken,
                    modelVersion = modelVersion,
                )

            dbRecommendation.heroImageRecommendations.add(dbHeroImageRecommendation)

            session.update(dbRecommendation)

            return dbRecommendation
        }

        fun createDescriptionRecommendation(
            session: WriteSession,
            dbProduct: DbCatalogsListingQualityProductReference,
            recommendedDescription: String,
            replacedDescription: String?,
            creationSource: ProductListingQualityRecommendationCreationSource,
            localeKey: LocaleKey?,
            reviewRequired: Boolean = false,
        ): DbCatalogProductListingQualityRecommendation {
            val dbRecommendation = DbCatalogProductListingQualityRecommendation().apply {
                this.id = Id.generate()
                this.token = Token.generate()
                this.product = dbProduct
                this.productToken = dbProduct.token
                this.recommendationType = DESCRIPTION
                this.reviewRequired = reviewRequired
                this.creationSource = creationSource
                this.state = NEW
                session.save(this)
            }

            val dbDescriptionRecommendation = DbCatalogProductListingQualityRecommendationDescription.create(
                session = session,
                dbRecommendation = dbRecommendation,
                recommendedDescription = recommendedDescription,
                replacedDescription = replacedDescription,
                localeKey = localeKey,
            )

            dbRecommendation.descriptionRecommendations.add(dbDescriptionRecommendation)

            session.update(dbRecommendation)

            return dbRecommendation
        }

        fun createDescriptionFormattingRecommendation(
            session: WriteSession,
            dbProduct: DbCatalogsListingQualityProductReference,
            recommendedDescription: String,
            replacedDescription: String?,
            creationSource: ProductListingQualityRecommendationCreationSource,
            state: ProductListingQualityRecommendationState,
        ): DbCatalogProductListingQualityRecommendation {
            val dbRecommendation = DbCatalogProductListingQualityRecommendation().apply {
                this.id = Id.generate()
                this.token = Token.generate()
                this.product = dbProduct
                this.productToken = dbProduct.token
                this.recommendationType = DESCRIPTION_FORMATTING
                this.reviewRequired = reviewRequired
                this.creationSource = creationSource
                this.state = state
                session.save(this)
            }

            val dbDescriptionRecommendation = DbCatalogProductListingQualityRecommendationDescription.create(
                session = session,
                dbRecommendation = dbRecommendation,
                recommendedDescription = recommendedDescription,
                replacedDescription = replacedDescription,
                localeKey = LocaleKey.ENGLISH,
            )

            dbRecommendation.descriptionRecommendations.add(dbDescriptionRecommendation)

            session.update(dbRecommendation)

            return dbRecommendation
        }
    }
}

private fun ProductListingQualityRecommendationCreationSource.toProto(): ProductListingQualityRecommendation.Source {
    return when (this) {
        OFFLINE -> ProductListingQualityRecommendation.Source.OFFLINE
        REAL_TIME -> ProductListingQualityRecommendation.Source.REAL_TIME
    }
}
