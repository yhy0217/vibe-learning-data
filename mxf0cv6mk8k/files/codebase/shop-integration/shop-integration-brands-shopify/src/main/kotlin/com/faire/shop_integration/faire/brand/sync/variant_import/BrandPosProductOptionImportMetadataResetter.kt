package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal object BrandPosProductOptionImportMetadataResetter {
    fun resetToUnlinked(
        session: WriteSession,
        brandLinkId: Id<DbBrandLink>,
        posProductOptionId: Id<DbPosProductOption>,
        createIfMissing: Boolean,
    ): ResetResult {
        val existingMetadata = BrandPosProductOptionImportMetadataQueries.getImportMetadataForPosProductOptionIds(
            session = session,
            brandLinkId = brandLinkId,
            posProductOptionIds = listOf(posProductOptionId),
        )[posProductOptionId]

        if (existingMetadata != null) {
            if (!existingMetadata.wasMatchedAfterLastMadeAvailable) {
                return ResetResult.ALREADY_UNLINKED
            }
            existingMetadata.wasMatchedAfterLastMadeAvailable = false
            session.update(existingMetadata)
            return ResetResult.UPDATED
        }

        if (!createIfMissing) {
            return ResetResult.NO_ROW
        }

        session.save(
            DbBrandPosProductOptionImportMetadata().apply {
                brandLink = session.load(brandLinkId)
                posProductOption = session.load(posProductOptionId)
                wasMatchedAfterLastMadeAvailable = false
            },
        )
        return ResetResult.CREATED
    }

    enum class ResetResult {
        UPDATED,
        CREATED,
        ALREADY_UNLINKED,
        NO_ROW,
    }
}
