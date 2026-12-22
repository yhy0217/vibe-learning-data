package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal object BrandPosProductOptionImportMetadataQueries {
    fun getImportMetadataForPosProductOptionIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductOptionIds: List<Id<DbPosProductOption>>,
    ): Map<Id<DbPosProductOption>, DbBrandPosProductOptionImportMetadata> {
        return session
            .createYawnCriteria(DbBrandPosProductOptionImportMetadataTable) { importMetadata ->
                val brandLinks = join(importMetadata.brandLink)
                val posProductOptions = join(importMetadata.posProductOption)

                addEq(brandLinks.id, brandLinkId)
                addIn(posProductOptions.id, posProductOptionIds)
            }
            .list()
            .associateBy { it.posProductOption.id }
    }
}
