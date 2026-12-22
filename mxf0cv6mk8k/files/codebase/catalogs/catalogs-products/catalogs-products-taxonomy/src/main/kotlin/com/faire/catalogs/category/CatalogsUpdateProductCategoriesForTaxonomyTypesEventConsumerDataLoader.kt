package com.faire.catalogs.category

import com.faire.catalogs.category.events.UpdateProductCategoriesForTaxonomyTypesEventConsumer
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.TAXONOMY)
@Singleton
internal class CatalogsUpdateProductCategoriesForTaxonomyTypesEventConsumerDataLoader @Inject constructor() :
    UpdateProductCategoriesForTaxonomyTypesEventConsumer.DataLoader {
    override fun actOnProductTokensByTaxonomyTypePaginated(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        pageSize: Int,
        action: (List<Pair<Token<PRODUCT>, Token<BRAND>>>) -> Unit,
    ) {
        ProductQueries.actOnProductTokensByTaxonomyTypePaginated(
            session = session,
            taxonomyTypeToken = taxonomyTypeToken,
            pageSize = pageSize,
            action = action,
        )
    }
}
