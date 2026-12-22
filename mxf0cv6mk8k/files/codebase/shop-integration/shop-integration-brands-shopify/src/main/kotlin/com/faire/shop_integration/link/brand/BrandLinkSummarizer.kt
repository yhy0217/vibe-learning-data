package com.faire.shop_integration.link.brand

import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.shop_integration.BrandLinkState
import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.ContentSyncFieldEnabledTimestamps
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.PriceSyncPreferenceSelection
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_PRESERVE_MARGIN_SYNCING
import com.faire.shop_integration.PriceSyncPreferenceSelection.PRICE_SYNC_SOT_ONLY_SYNCING
import com.faire.shop_integration.RetailerPosLinkRef
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchSearchQueries
import com.faire.shop_integration.faire.util.ShopifyUtil
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandLinkSummarizer @Inject internal constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
    private val brandLinkSettingsResponseBuilder: BrandLinkSettingsResponseBuilder,
) {

    fun getBrandSummary(): BrandLinkSummary {
        val brandLinkId = linkScoping.brandLinkIdOrNull()

        return if (brandLinkId == null) {
            getUnlinkedSummary()
        } else {
            transactor.callPrimaryReadOnly { session ->
                toSummary(session, session.load(brandLinkId))
            }
        }
    }

    // Admin-only: also builds per-field content sync timestamps. Brand-facing callers use getBrandSummary().
    internal fun getBrandLinkSummaryForAdmin(): BrandLinkSummaryResult {
        val brandLinkId = linkScoping.brandLinkIdOrNull()

        return if (brandLinkId == null) {
            BrandLinkSummaryResult(
                summary = getUnlinkedSummary(),
                contentSyncFieldEnabledTimestamps = null,
            )
        } else {
            transactor.callPrimaryReadOnly { session ->
                val dbBrandLink = session.load(brandLinkId)
                BrandLinkSummaryResult(
                    summary = toSummary(session, dbBrandLink),
                    contentSyncFieldEnabledTimestamps = contentSyncFieldEnabledTimestampsFrom(session, dbBrandLink),
                )
            }
        }
    }

    private fun toSummary(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
    ): BrandLinkSummary {
        val dbPosLink = dbBrandLink.pos_link
        val dbFaireBrand = dbBrandLink.faire_brand

        val totalOptions = BrandProductOptionMatchSearchQueries.getCountInAnyStateCategory(
            session,
            dbBrandLink.id,
        )
        val totalOptionsByState = BrandProductOptionMatchSearchQueries.getCountsByRequestState(
            session = session,
            brandLinkId = dbBrandLink.id,
            query = null,
            brandOrderToken = null,
            unlinkedIncludesIgnored = false,
        )
            .mapKeys { it.key.name }

        val brandLinkState = when (dbBrandLink.linkState) {
            DbBrandLink.BrandLinkState.LINKED -> BrandLinkState.BRAND_LINK_LINKED
            DbBrandLink.BrandLinkState.LINKING -> BrandLinkState.BRAND_LINK_LINKING
            DbBrandLink.BrandLinkState.UNLINKED,
            -> throw IllegalStateException("Unexpected brand link state: ${dbBrandLink.linkState}")
        }

        val exposedSettings = brandLinkSettingsResponseBuilder.build(session, dbBrandLink)
            .copy(priceSyncPreferenceSelection = dbBrandLink.ongoingPriceSyncBehavior.toPriceSyncPreferenceSelection())

        return BrandLinkSummary(
            state = dbPosLink.linkState,
            brandLinkState = brandLinkState,
            link_ref = RetailerPosLinkRef(
                type = dbPosLink.posType,
                pos_token = dbPosLink.token.id,
                source = dbPosLink.posSource,
                linkedAt = dbPosLink.linkedAt?.toEpochMilli(),
            ),
            setupStage = dbBrandLink.setupStage,
            onboardingStage = dbBrandLink.integrationOnboardingStage,
            settings = exposedSettings,
            last_updated_at = null, // TODO (mark.karantayer, 2021-12-12): come up with a replacement for this field
            totalOptionsByState = totalOptionsByState,
            totalOptions = totalOptions,
            relink_required = dbPosLink.relinkRequired,
            shopifyStoreUrl = getShopifyStoreUrl(session, dbPosLink),
            created_at = dbBrandLink.createdAt.millis,
            updated_at = dbBrandLink.updatedAt.millis,
            lastSkuMatchingJobStartedAt = dbBrandLink.lastProductMatchingJobStartedAt?.toEpochMilli(),
            lastSkuMatchingJobCompletedAt = dbBrandLink.lastProductMatchingJobCompletedAt?.toEpochMilli(),
            brandFirstActiveAt = dbFaireBrand.firstActiveAt?.millis,
        )
    }

    private fun getUnlinkedSummary(): BrandLinkSummary {
        val brandToken = linkScoping.faireBrandToken

        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
                val posLinks = join(brandLinks.pos_link)
                val faireBrands = join(brandLinks.faire_brand)
                addEq(faireBrands.token, brandToken)
                orderDesc(posLinks.unlinkedAt)
            }.first()

            val dbPosLink = dbBrandLink?.pos_link

            BrandLinkSummary(
                state = PosLinkState.UNLINKED,
                brandLinkState = BrandLinkState.BRAND_LINK_UNLINKED,
                relink_required = dbPosLink?.relinkRequired,
                shopifyStoreUrl = dbPosLink?.let { getShopifyStoreUrl(session, it) },
            )
        }
    }

    private fun contentSyncFieldEnabledTimestampsFrom(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
    ): ContentSyncFieldEnabledTimestamps {
        return ContentSyncFieldEnabledTimestamps(
            nameEnabledAt = dbBrandLink.pushNamesEnabledAt?.toEpochMilli(),
            descriptionEnabledAt = dbBrandLink.pushDescriptionsEnabledAt?.toEpochMilli(),
            imagesEnabledAt = dbBrandLink.pushImagesEnabledAt?.toEpochMilli(),
            skuEnabledAt = dbBrandLink.pushSkuEnabledAt?.toEpochMilli(),
            upcEnabledAt = dbBrandLink.pushUpcEnabledAt?.toEpochMilli(),
            harmonizedSystemCodeEnabledAt = dbBrandLink.pushHarmonizedSystemCodeEnabledAt?.toEpochMilli(),
            weightEnabledAt = dbBrandLink.pushWeightEnabledAt?.toEpochMilli(),
            countryOfOriginEnabledAt = dbBrandLink.pushCountryOfOriginEnabledAt?.toEpochMilli(),
        )
    }

    private fun getShopifyStoreUrl(session: ReadSession, dbPosLink: DbPosLink): String? {
        return if (dbPosLink.posType == RetailerPosType.SHOPIFY) {
            ShopifyUtil.makeStoreUrl(dbPosLink.merchantId!!)
        } else {
            null
        }
    }

    private fun DbBrandLink.OngoingPriceSyncBehavior.toPriceSyncPreferenceSelection(): PriceSyncPreferenceSelection =
        when (this) {
            DbBrandLink.OngoingPriceSyncBehavior.PRESERVE_MARGIN_SYNCING -> PRICE_SYNC_PRESERVE_MARGIN_SYNCING
            DbBrandLink.OngoingPriceSyncBehavior.SOT_ONLY_SYNCING -> PRICE_SYNC_SOT_ONLY_SYNCING
        }
}
