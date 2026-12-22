package com.faire.brand.promos

import com.faire.brand.promos.ProductBrandPromoCollectionLookupTable.BrandPromoCollectionContent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.layout.persistence.DbBrandPromoCollectionTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnRestrictions.ge
import com.faire.yawn.query.YawnRestrictions.isNull
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutProductBrandPromoCollectionLookupTableDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ProductBrandPromoCollectionLookupTable.DataLoader {
    override fun batchGetActiveProductPromoCollectionsForBrands(
        brandTokens: Set<Token<BRAND>>,
        now: DateTime,
    ): Map<Token<BRAND>, List<BrandPromoCollectionContent>> {
        return transactor.callPrimaryReadOnly { session ->
            val flatCollections = session.createYawnProjectedCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addEq(brandPromoCollections.type, BrandPromoCollection.Type.PRODUCT)
                addEq(brandPromoCollections.state, ACTIVE)
                addLe(brandPromoCollections.startAt, now)
                addOr(
                    isNull(brandPromoCollections.endAt),
                    ge(brandPromoCollections.endAt, now),
                )
                addIn(brandPromoCollections.brandToken, brandTokens)
                val brandPromos = join(brandPromoCollections.brandPromos)
                project(
                    LayoutProductBrandPromoCollectionLookupTableDataLoader_FlatBrandPromoCollectionContentProjection.create(
                        token = brandPromoCollections.token,
                        startAt = brandPromoCollections.startAt,
                        endAt = brandPromoCollections.endAt,
                        brandToken = brandPromoCollections.brandToken,
                        brandPromoToken = brandPromos.token,
                        productToken = brandPromos.productToken,
                    ),
                )
            }
                .list()
                .asSequence()

            val brandPromoCollections = flatCollections.groupBy { it.token }
                .mapValues { (_, flatValues) ->
                    val firstEntry = flatValues.first()

                    BrandPromoCollectionContent(
                        token = firstEntry.token,
                        startAt = firstEntry.startAt,
                        endAt = firstEntry.endAt,
                        brandToken = firstEntry.brandToken,
                        brandPromos = flatValues.mapToSet { value ->
                            BrandPromoCollectionContent.BrandPromoContent(value.brandPromoToken, value.productToken!!)
                        },
                    )
                }
                .values
                .groupBy { it.brandToken }

            brandTokens.associateWith { brandPromoCollections[it] ?: listOf() }
        }
    }

    @YawnProjection
    data class FlatBrandPromoCollectionContent(
        val token: Token<BRAND_PROMO_COLLECTION>,
        val startAt: DateTime,
        val endAt: DateTime? = null,
        val brandToken: Token<BRAND>,
        val brandPromoToken: Token<BRAND_PROMO>,
        val productToken: Token<PRODUCT>? = null,
    )
}
