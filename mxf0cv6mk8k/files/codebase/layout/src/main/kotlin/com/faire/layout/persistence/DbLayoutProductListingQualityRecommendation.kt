package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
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
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendations")
internal class DbLayoutProductListingQualityRecommendation :
    DbReplicatedEntity<ProductListingQualityRecommendationEvent>,
    SerializableForHibernateBugHHH7668,
    DbExposedEntity<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {

    override val id: Id<DbLayoutProductListingQualityRecommendation>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>
        protected set

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: ProductListingQualityRecommendationState

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var recommendationType: ProductListingQualityRecommendation.Type

    @Column
    var replacedTitle: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var replacedTitleModelVersion: ModelVersion? = null

    @Column
    var replacedDescription: String? = null

    @JoinColumn(name = "replaced_image_token", referencedColumnName = "token")
    @ManyToOne(fetch = FetchType.LAZY)
    var replacedImage: DbLayoutImage? = null

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val descriptionRecommendations = mutableSetOf<DbLayoutProductListingQualityRecommendationDescription>()

    val descriptionRecommendation: DbLayoutProductListingQualityRecommendationDescription?
        get() = descriptionRecommendations.singleOrNull()

    override fun sync(event: ProductListingQualityRecommendationEvent) {
        productToken = event.productToken
        state = event.state
        recommendationType = event.type
        sourceVersion = event.version

        replacedTitle = event.titleRecommendation?.replacedTitle
        replacedTitleModelVersion = event.titleRecommendation?.modelVersion
        replacedDescription = event.descriptionRecommendation?.replacedDescription
    }

    override fun syncChildEntities(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
        if (event.heroImageRecommendation?.replacedImage != null) {
            replacedImage = DbLayoutImage.syncImage(session, replacedImage, event.heroImageRecommendation!!.replacedImage!!)
        } else {
            replacedImage = null
        }
        if (event.descriptionRecommendation != null) {
            syncDescriptionRecommendation(session, event.descriptionRecommendation!!)
        } else {
            // Catalogs publishes full snapshots, so a null sub-object means the child was removed at the source.
            DbEntityCollectionPersistor.deleteAllAndClear(session, listOf(descriptionRecommendations))
        }
    }

    override fun initialize(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
        this.token = event.token
    }

    private fun syncDescriptionRecommendation(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.DescriptionRecommendation,
    ) {
        if (descriptionRecommendation == null) {
            DbLayoutProductListingQualityRecommendationDescription.Factory.insert(
                session = session,
                recommendationToken = token,
                event = event,
            )
        } else {
            descriptionRecommendation!!.sync(session, event)
        }
    }
}
