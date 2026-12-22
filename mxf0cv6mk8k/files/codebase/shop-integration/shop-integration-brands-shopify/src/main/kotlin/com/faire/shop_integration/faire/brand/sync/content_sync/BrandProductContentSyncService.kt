package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.changetracking.ChangeSet
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.BrandPosProductQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.filter
import kotlin.collections.map

@Singleton
internal class BrandProductContentSyncService @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) {
    fun getBrandLinkDataForPosLink(posLinkToken: Token<RETAILER_POS_LINK>): BrandLinkData? {
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
                ?: return@callReplicaReadOnly null

            BrandLinkData(
                brandToken = dbBrandLink.faire_brand.token,
                brandLinkId = dbBrandLink.id,
                brandLinkToken = dbBrandLink.token,
            )
        }
    }

    fun shouldTriggerContentSyncForProductUpdate(
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        posProductChangeSet: ChangeSet,
        contentSyncType: ContentSyncType,
    ): Boolean {
        return getEligiblePosProductsForContentSync(
            brandLinkId = brandLinkId,
            posProductChangeSets = mapOf(posProductId to posProductChangeSet),
            contentSyncType = contentSyncType,
        ).contains(posProductId)
    }

    fun triggerProductContentSync(
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        posProductId: Id<DbPosProduct>,
        changeSet: ChangeSet,
    ) {
        jobPublisher.publish(
            FaireProductContentChangedJob(
                brandLinkToken = brandLinkToken,
                posProductId = posProductId,
                changeSet = changeSet,
                pushAllContent = false,
            ),
        )
    }

    fun getEligiblePosProductsForContentSync(
        brandLinkId: Id<DbBrandLink>,
        posProductChangeSets: Map<Id<DbPosProduct>, ChangeSet>,
        contentSyncType: ContentSyncType,
    ): Set<Id<DbPosProduct>> {
        val contentSyncSettings = getContentSyncSettings(brandLinkId)

        if (!hasAnyRelevantFieldEnabled(contentSyncSettings, contentSyncType)) {
            return setOf()
        }

        // Filter change sets for relevant property changes based on syncType
        val eligibleProductIds = posProductChangeSets.filter { (_, changeSet) ->
            relevantProductAttributesChanged(
                changeSet = changeSet,
                contentSyncSettings = contentSyncSettings,
                contentSyncType = contentSyncType,
            )
        }.keys

        return transactor.callPrimaryReadOnly { session ->
            BrandPosProductQueries.findActiveProductIds(
                session,
                eligibleProductIds,
            )
        }
    }

    private fun getContentSyncSettings(
        brandLinkId: Id<DbBrandLink>,
    ): ContentSyncSettings {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkId)

            if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
                return@callPrimaryReadOnly ContentSyncSettings.FULLY_DISABLED
            }

            dbBrandLink.toContentSyncSettings()
        }
    }

    private fun hasAnyRelevantFieldEnabled(
        contentSyncSettings: ContentSyncSettings,
        contentSyncType: ContentSyncType,
    ): Boolean {
        return contentSyncType.relevantFields.any { contentSyncSettings.isEnabled(it) }
    }

    private fun relevantProductAttributesChanged(
        changeSet: ChangeSet?,
        contentSyncSettings: ContentSyncSettings,
        contentSyncType: ContentSyncType,
    ): Boolean {
        if (changeSet == null) return false

        return contentSyncType.relevantFields.any { field ->
            contentSyncSettings.isEnabled(field) && field.hasChangedIn(changeSet)
        }
    }

    fun getMatchedPosProductOptionsData(
        session: ReadSession,
        posProductId: Id<DbPosProduct>,
        brandLinkId: Id<DbBrandLink>,
    ): List<MatchedPosProductOptionToProductOptionToken> {
        val dbPosProduct = session.load(posProductId)
        val dbNonDeletedPosProductOptions = dbPosProduct.options.filter { !it.deleted }

        val posOptionIdToFaireProductOptionTokenMatches =
            BrandProductOptionMatchQueries.getMatchedFaireBrandProductTokensByPosOptionId(
                session = session,
                brandLinkId = brandLinkId,
                posOptionIds = dbNonDeletedPosProductOptions.map { it.id },
            )

        return dbNonDeletedPosProductOptions
            .filter { posOptionIdToFaireProductOptionTokenMatches.containsKey(it.id) }
            .map { dbPosProductOption ->
                MatchedPosProductOptionToProductOptionToken(
                    dbPosProductOption = dbPosProductOption,
                    faireProductOptionToken = posOptionIdToFaireProductOptionTokenMatches.getValue(dbPosProductOption.id),
                )
            }
    }

    enum class ContentSyncType(val relevantFields: Set<ContentSyncField>) {
        TEXT(ContentSyncField.TEXT_FIELDS),
        IMAGES(setOf(ContentSyncField.IMAGES)),
    }

    data class BrandLinkData(
        val brandToken: Token<BRAND>,
        val brandLinkId: Id<DbBrandLink>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )

    data class MatchedPosProductOptionToProductOptionToken(
        val dbPosProductOption: DbPosProductOption,
        val faireProductOptionToken: Token<PRODUCT_OPTION>,
    )

    data class ContentSyncSettings(
        val pushNames: Boolean,
        val pushDescriptions: Boolean,
        val pushImages: Boolean,
        val pushSku: Boolean,
        val pushUpc: Boolean,
        val pushHarmonizedSystemCode: Boolean,
        val pushWeight: Boolean,
        val pushCountryOfOrigin: Boolean,
    ) {
        fun isEnabled(field: ContentSyncField): Boolean {
            return when (field) {
                ContentSyncField.NAME -> pushNames
                ContentSyncField.DESCRIPTION -> pushDescriptions
                ContentSyncField.IMAGES -> pushImages
                ContentSyncField.SKU -> pushSku
                ContentSyncField.UPC -> pushUpc
                ContentSyncField.HARMONIZED_SYSTEM_CODE -> pushHarmonizedSystemCode
                ContentSyncField.WEIGHT -> pushWeight
                ContentSyncField.COUNTRY_OF_ORIGIN -> pushCountryOfOrigin
            }
        }

        fun hasAnyTextFieldEnabled(): Boolean =
            ContentSyncField.TEXT_FIELDS.any { isEnabled(it) }

        companion object {
            val FULLY_DISABLED = ContentSyncSettings(
                pushNames = false,
                pushDescriptions = false,
                pushImages = false,
                pushSku = false,
                pushUpc = false,
                pushHarmonizedSystemCode = false,
                pushWeight = false,
                pushCountryOfOrigin = false,
            )
        }
    }
}
