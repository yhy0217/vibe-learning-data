package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendations")
internal class DbProductListingQualityRecommendation :
    DbReplicatedEntity<ProductListingQualityRecommendationEvent>,
    SerializableForHibernateBugHHH7668 {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductListingQualityRecommendation>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false)
    lateinit var token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>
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

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val titleRecommendations = mutableSetOf<DbProductListingQualityRecommendationTitle>()
    val titleRecommendation: DbProductListingQualityRecommendationTitle?
        get() = titleRecommendations.singleOrNull()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val descriptionRecommendations = mutableSetOf<DbProductListingQualityRecommendationDescription>()

    val descriptionRecommendation: DbProductListingQualityRecommendationDescription?
        get() = descriptionRecommendations.singleOrNull()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_token", referencedColumnName = "token")
    private val heroImageRecommendations = mutableSetOf<DbProductListingQualityRecommendationHeroImage>()

    val heroImageRecommendation: DbProductListingQualityRecommendationHeroImage?
        get() = heroImageRecommendations.singleOrNull()

    override fun sync(event: ProductListingQualityRecommendationEvent) {
        token = event.token
        productToken = event.productToken
        state = event.state
        recommendationType = event.type
    }

    override fun syncChildEntities(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
        deleteClearedChildRecommendations(session, event)
        if (event.titleRecommendation != null) {
            syncTitleRecommendation(session, event.titleRecommendation!!)
        }
        if (event.descriptionRecommendation != null) {
            syncDescriptionRecommendation(session, event.descriptionRecommendation!!)
        }
        if (event.heroImageRecommendation != null) {
            syncHeroImageRecommendation(session, event.heroImageRecommendation!!)
        }
    }

    /**
     * Catalogs is the only producer of [ProductListingQualityRecommendationEvent] and always publishes a full
     * snapshot: each child sub-object is present iff that child row exists at the source. A null sub-object therefore
     * means the child was removed upstream, so the replica copy is deleted rather than left stale.
     */
    private fun deleteClearedChildRecommendations(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent,
    ) {
        DbEntityCollectionPersistor.deleteAllAndClear(
            session = session,
            collections = listOfNotNull(
                titleRecommendations.takeIf { event.titleRecommendation == null },
                descriptionRecommendations.takeIf { event.descriptionRecommendation == null },
                heroImageRecommendations.takeIf { event.heroImageRecommendation == null },
            ),
        )
    }

    override fun initialize(session: WriteSession, event: ProductListingQualityRecommendationEvent) {
        id = Id.generate()
    }

    private fun syncTitleRecommendation(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.TitleRecommendation,
    ) {
        if (titleRecommendation == null) {
            DbProductListingQualityRecommendationTitle.Factory.insert(
                session = session,
                recommendationToken = token,
                event = event,
            )
        } else {
            titleRecommendation!!.sync(session, event)
        }
    }

    private fun syncDescriptionRecommendation(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.DescriptionRecommendation,
    ) {
        if (descriptionRecommendation == null) {
            DbProductListingQualityRecommendationDescription.Factory.insert(
                session = session,
                recommendationToken = token,
                event = event,
            )
        } else {
            descriptionRecommendation!!.sync(session, event)
        }
    }

    private fun syncHeroImageRecommendation(
        session: WriteSession,
        event: ProductListingQualityRecommendationEvent.HeroImageRecommendation,
    ) {
        if (heroImageRecommendation == null) {
            DbProductListingQualityRecommendationHeroImage.Factory.insert(
                session = session,
                recommendationToken = token,
                event = event,
            )
        } else {
            heroImageRecommendation!!.sync(session, event)
        }
    }
}
