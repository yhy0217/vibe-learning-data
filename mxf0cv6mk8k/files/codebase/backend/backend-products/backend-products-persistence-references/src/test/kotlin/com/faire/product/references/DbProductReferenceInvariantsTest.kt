package com.faire.product.references

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.isHibernateProperty
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.reflect.full.memberProperties

@TagProductArea(ProductArea.PRODUCTS)
internal class DbProductReferenceInvariantsTest {
    @Test
    fun `validate no new properties are added`() {
        assertThat(DbProductReference::class.memberProperties.filter { it.isHibernateProperty() })
            .`as` {
                "DbProductReference is intended to be a *very* thin projection. " +
                    "Please use ProductQueries.dereference() to access other properties."
            }
            .containsExactlyInAnyOrder(
                DbProductReference::id,
                DbProductReference::token,
                DbProductReference::brand,
                DbProductReference::brandToken,
                DbProductReference::untranslatedName,
            )
    }

    @Test
    fun `validate no new properties are added to Id version`() {
        assertThat(DbProductReferenceById::class.memberProperties.filter { it.isHibernateProperty() })
            .`as` {
                "DbProductReferenceById is intended to be a *very* thin projection. " +
                    "Please use ProductQueries.dereference() to access other properties."
            }
            .containsExactlyInAnyOrder(
                DbProductReferenceById::id,
                DbProductReferenceById::token,
                DbProductReferenceById::brand,
                DbProductReferenceById::brandToken,
                DbProductReferenceById::untranslatedName,
            )
    }
}
