package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.proto.data.LayoutProduct

/**
 * Resolves a product's taxonomy type token from [LayoutProduct], which carries it twice.
 *
 * The two fields are not two views of one value — `DbProduct.toWire` populates them from different sources:
 * `taxonomyTypeToken` is a plain column copied off `ProductEvent`, while `taxonomyType` is projected from the
 * joined `DbTaxonomyType` replica. So either can be null while the other is set: the join is null until that
 * taxonomy type has itself replicated, and the flat token is null on any `LayoutProduct` serialized before it
 * was added to the proto.
 *
 * Reading only one of them therefore has a silent-null path, and callers tend to turn a null token into a
 * definite negative rather than "unknown" — `LayoutShowroomProductChecker` reports a product as not-apparel.
 * Consult both here so that never depends on which accessor a producer happened to pick.
 *
 * The column is preferred over the join because it does not depend on a second replica being populated.
 */
internal object TaxonomyTypeTokenResolver {
    fun LayoutProduct.resolveTaxonomyTypeToken(): Token<TAXONOMY_TYPE>? {
        return (taxonomyTypeToken ?: taxonomyType?.token)?.toToken<TAXONOMY_TYPE>()
    }
}
