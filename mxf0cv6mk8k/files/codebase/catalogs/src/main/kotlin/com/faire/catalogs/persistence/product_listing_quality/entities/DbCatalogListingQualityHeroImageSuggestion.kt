package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogsListingQualityProductReference
import com.faire.catalogs.persistence.product_listing_quality.entities.DbListingQualityImageReference
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityProductReferenceQueries
import com.faire.catalogs.product_listing_quality.DbListingQualityMigratingReplicatedEntity
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.DbListingQualityHeroImageSuggestionEntity
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "listing_quality_hero_image_suggestions")
class DbCatalogListingQualityHeroImageSuggestion :
    DbListingQualityHeroImageSuggestionEntity,
    DbListingQualityMigratingReplicatedEntity<ListingQualityHeroImageSuggestionEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogListingQualityHeroImageSuggestion>
        protected set

    @Column
    @Version
    override var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "suggestedImageToken", nullable = false)
    override lateinit var suggestedImageToken: Token<IMAGE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "suggestedImageToken", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var suggestedImage: DbListingQualityImageReference
        protected set

    @Column(name = "productToken", updatable = false)
    override lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY, targetEntity = DbCatalogsListingQualityProductReference::class)
    @JoinColumn(
        name = "productToken",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var product: DbCatalogsListingQualityProductReference
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var modelVersion: ModelVersion

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var type: ListingQualityHeroImageSuggestionType

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var state: ListingQualityHeroImageSuggestionState

    @Column(name = "currentImageToken", nullable = false)
    override lateinit var currentImageToken: Token<IMAGE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "currentImageToken", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var currentImage: DbListingQualityImageReference
        protected set

    override fun sync(event: ListingQualityHeroImageSuggestionEvent) {
        productToken = event.productToken
        suggestedImageToken = event.suggestedImage.token!!.toToken()
        state = event.state
        currentImageToken = event.currentImageToken!!
        type = event.type
        modelVersion = event.modelVersion
        storedBrandToken = event.brandToken
    }

    override fun syncChildEntities(session: WriteSession, event: ListingQualityHeroImageSuggestionEvent) {
        if (!this::product.isInitialized) {
            this.product = ListingQualityProductReferenceQueries.referenceByToken(session, event.productToken)
        }
    }

    override fun initialize(session: WriteSession, event: ListingQualityHeroImageSuggestionEvent) {
        this.id = Id.generate()
    }

    @Column(name = "brand_token")
    var storedBrandToken: Token<BRAND>? = null

    // Falls back to the lazy product join so legacy rows persisted before `brand_token` was populated keep working.
    override val brandToken: Token<BRAND>
        get() = storedBrandToken ?: product.brandToken

    @Transient
    override val creationSource: ProductListingQualityRecommendationCreationSource = OFFLINE

    @Transient
    override val recommendationType: ProductListingQualityRecommendation.Type = HERO_IMAGE_SUGGESTION

    @Transient
    override var wasReplicated: Boolean = false

    override fun getEvent(wireAdapter: WireAdapter): ListingQualityHeroImageSuggestionEvent {
        return ListingQualityHeroImageSuggestionEvent(
            version = version,
            suggestedImage = wireAdapter.toWire(suggestedImage),
            productToken = productToken,
            currentImageToken = currentImageToken,
            state = state,
            modelVersion = modelVersion,
            brandToken = brandToken,
            type = type,
        )
    }

    companion object {
        fun create(
            session: WriteSession,
            suggestedImageToken: Token<IMAGE>,
            product: DbCatalogsListingQualityProductReference,
            currentImageToken: Token<IMAGE>,
            modelVersion: ModelVersion,
            type: ListingQualityHeroImageSuggestionType,
            brandToken: Token<BRAND>,
            state: ListingQualityHeroImageSuggestionState = ACTIVE,
        ): DbCatalogListingQualityHeroImageSuggestion {
            return DbCatalogListingQualityHeroImageSuggestion().apply {
                this.id = Id.generate()
                this.suggestedImageToken = suggestedImageToken
                this.productToken = product.token
                this.product = product
                this.currentImageToken = currentImageToken
                this.modelVersion = modelVersion
                this.type = type
                this.state = state
                this.storedBrandToken = brandToken
                session.save(this)
            }
        }
    }
}
