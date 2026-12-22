package com.faire.brand.promos

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandPromoCollection
import com.faire.yawn.project.YawnProjection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@YawnProjection
internal data class FlatBrandPromoCollectionContent(
    val token: Token<BRAND_PROMO_COLLECTION>,
    val startAt: DateTime,
    val endAt: DateTime?,
    val brandToken: Token<BRAND>,
    val brandPromoToken: Token<BRAND_PROMO>,
    val productToken: Token<PRODUCT>?,
)

@Singleton
internal class CartsProductBrandPromoCollectionLookupTableDataLoader @Inject constructor(
    private val transactor: Transactor,
) : ProductBrandPromoCollectionLookupTable.DataLoader {
    override fun batchGetActiveProductPromoCollectionsForBrands(
        brandTokens: Set<Token<BRAND>>,
        now: DateTime,
    ): Map<Token<BRAND>, List<ProductBrandPromoCollectionLookupTable.BrandPromoCollectionContent>> {
        return transactor.callReplicaReadOnly { session ->
            // Get all active PRODUCT promos for brands, eager fetching instances that we need to access
            val flatBrandPromoCollections =
                brandTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { brandTokensChunk ->
                    session.createYawnProjectedCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                        addEq(brandPromoCollections.type, BrandPromoCollection.Type.PRODUCT)
                        addEq(brandPromoCollections.state, BrandPromoCollection.State.ACTIVE)
                        val brandPromos = join(brandPromoCollections.brandPromos)
                        addLe(brandPromoCollections.startAt, now)
                        addIn(brandPromoCollections.brandToken, brandTokensChunk)
                        project(
                            FlatBrandPromoCollectionContentProjection.create(
                                token = brandPromoCollections.token,
                                startAt = brandPromoCollections.startAt,
                                endAt = brandPromoCollections.endAt,
                                brandToken = brandPromoCollections.brand.foreignKey,
                                brandPromoToken = brandPromos.token,
                                productToken = brandPromos.productToken,
                            ),
                        )
                    }
                        .list()
                        .asSequence()
                        .filter { it.endAt == null || it.endAt >= now }
                }

            val brandPromoCollections = flatBrandPromoCollections.groupBy { it.token }
                .mapValues { (_, flatValues) ->
                    val firstEntry = flatValues.first()

                    ProductBrandPromoCollectionLookupTable.BrandPromoCollectionContent(
                        token = firstEntry.token,
                        startAt = firstEntry.startAt,
                        endAt = firstEntry.endAt,
                        brandToken = firstEntry.brandToken,
                        brandPromos = flatValues.mapNotNullToSet { value ->
                            value.productToken?.let { productToken ->
                                ProductBrandPromoCollectionLookupTable.BrandPromoCollectionContent.BrandPromoContent(
                                    value.brandPromoToken,
                                    productToken,
                                )
                            }
                        },
                    )
                }
                .values

            brandPromoCollections.groupBy { it.brandToken }
        }
    }
}
