package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "listing_quality_hero_image_suggestions")
@IdClass(DbLayoutListingQualityHeroImageSuggestion.PrimaryKey::class)
internal class DbLayoutListingQualityHeroImageSuggestion :
    DbEntity,
    DbReplicatedEntity<ListingQualityHeroImageSuggestionEvent> {
    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbLayoutListingQualityHeroImageSuggestion> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbLayoutListingQualityHeroImageSuggestion> {
        @Column(name = "product_token")
        private lateinit var productToken: Token<PRODUCT>

        @Column(name = "model_version")
        @Enumerated(EnumType.STRING)
        private lateinit var modelVersion: HeroImageRecommendation.ModelVersion
    }

    @javax.persistence.Id
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "suggested_image_token", nullable = false)
    lateinit var suggestedImageToken: Token<IMAGE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "suggested_image_token", referencedColumnName = "token", insertable = false, updatable = false)
    var suggestedImage: DbLayoutImage? = null

    @Column(name = "current_image_token", nullable = false)
    lateinit var currentImageToken: Token<IMAGE>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var modelVersion: HeroImageRecommendation.ModelVersion
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: ListingQualityHeroImageSuggestionState
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: ListingQualityHeroImageSuggestionType
        protected set

    override fun sync(event: ListingQualityHeroImageSuggestionEvent) {
        productToken = event.productToken
        suggestedImageToken = event.suggestedImage.token!!.toToken()
        currentImageToken = event.currentImageToken!!
        modelVersion = event.modelVersion
        state = event.state
        type = event.type
    }

    override fun syncChildEntities(session: WriteSession, event: ListingQualityHeroImageSuggestionEvent) {
        suggestedImage = DbLayoutImage.syncImage(session, currentImage = null, newImage = event.suggestedImage)
    }

    override fun initialize(session: WriteSession, event: ListingQualityHeroImageSuggestionEvent) = Unit
}
