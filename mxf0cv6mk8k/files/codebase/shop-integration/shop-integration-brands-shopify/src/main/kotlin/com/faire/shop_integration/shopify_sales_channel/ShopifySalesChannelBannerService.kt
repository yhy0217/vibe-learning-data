package com.faire.shop_integration.shopify_sales_channel

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.DbShopifyBannerDismissal
import com.faire.shop_integration.faire.brand.ShopifyBannerDismissalQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class ShopifySalesChannelBannerService @Inject internal constructor(
    private val transactor: Transactor,
    private val linkScoping: BrandLinkScoping,
) {
    fun dismissBanner(dismissedAt: Long, bannerType: ShopifySalesChannelBannerType) {
        transactor.callPrimary { session ->
            dismissBannerInSession(session, Instant.ofEpochMilli(dismissedAt), bannerType)
        }
    }

    fun dismissBannerInSession(
        session: WriteSession,
        dismissedAt: Instant,
        bannerType: ShopifySalesChannelBannerType,
        dbBrandLink: DbBrandLink? = null,
    ) {
        val actualDbBrandLink = dbBrandLink ?: session.load(linkScoping.brandLinkId)
        val dbShopifyBanner = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
            session = session,
            brandLinkId = actualDbBrandLink.id,
            bannerType = bannerType,
        ) ?: DbShopifyBannerDismissal(
            brandLink = actualDbBrandLink,
            bannerType = bannerType,
            dismissedAt = dismissedAt,
        )

        dbShopifyBanner.dismissedAt = dismissedAt
        session.save(dbShopifyBanner)
    }

    fun shouldShowBanner(
        bannerType: ShopifySalesChannelBannerType,
        brandLinkId: Id<DbBrandLink>? = null,
    ): Boolean {
        val actualBrandLinkId = brandLinkId ?: linkScoping.brandLinkId
        return transactor.callPrimaryReadOnly { session ->
            val dbShopifyBanner = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = actualBrandLinkId,
                bannerType = bannerType,
            )
            dbShopifyBanner != null && dbShopifyBanner.dismissedAt == null
        }
    }

    /**
     * Checks if a banner has been dismissed for the current scoped brand.
     *
     * @param bannerType The type of banner to check
     * @return true if the banner has been dismissed (dismissed_at is not null), false otherwise
     */
    fun checkBannerDismissed(
        bannerType: ShopifySalesChannelBannerType,
    ): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbShopifyBanner = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
                session = session,
                brandLinkId = linkScoping.brandLinkId,
                bannerType = bannerType,
            )
            dbShopifyBanner?.dismissedAt != null
        }
    }

    fun getBannersToShow(): List<ShopifySalesChannelBannerType> {
        return transactor.callPrimaryReadOnly { session ->
            ShopifyBannerDismissalQueries.findByBrandLinkToken(
                session = session,
                brandLinkId = linkScoping.brandLinkId,
            ).map { dbShopifyBanner ->
                dbShopifyBanner.bannerType
            }
        }
    }

    fun createOrResetBanner(session: WriteSession, dbBrandLink: DbBrandLink, bannerType: ShopifySalesChannelBannerType) {
        val dbShopifyBanner = createBannerIfAbsent(session, dbBrandLink, bannerType)

        if (dbShopifyBanner.dismissedAt != null) {
            dbShopifyBanner.dismissedAt = null
            session.update(dbShopifyBanner)
        }
    }

    fun createBannerIfAbsent(
        session: WriteSession,
        dbBrandLink: DbBrandLink,
        bannerType: ShopifySalesChannelBannerType,
    ): DbShopifyBannerDismissal {
        val dbExistingBanner = ShopifyBannerDismissalQueries.findByBrandLinkIdAndBannerType(
            session = session,
            brandLinkId = dbBrandLink.id,
            bannerType = bannerType,
        )

        if (dbExistingBanner != null) {
            return dbExistingBanner
        }

        val dbNewBanner = DbShopifyBannerDismissal(brandLink = dbBrandLink, bannerType = bannerType, dismissedAt = null)
        return session.save(dbNewBanner)
    }
}
