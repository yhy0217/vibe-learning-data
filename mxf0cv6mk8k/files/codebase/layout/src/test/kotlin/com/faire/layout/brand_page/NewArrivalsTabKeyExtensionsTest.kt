package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.filters.SearchFilterKeys
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.BRAND_PAGE)
internal class NewArrivalsTabKeyExtensionsTest {
    @ParameterizedTest
    @ValueSource(
        strings = [
            SearchFilterKeys.NEW_ARRIVALS_KEY,
            "category:New Arrivals|this_week",
            "category:New Arrivals|one_to_two_weeks_ago",
            "category:New Arrivals|two_to_four_weeks_ago",
        ],
    )
    fun `new arrivals tab and window keys match`(key: String) {
        assertThat(key.isNewArrivalsTabKey()).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "category:New Arrivals Foo",
            "category:New Arrivals Foo|this_week",
            "category:Bestsellers",
            "category:women|apparel",
            "color:red",
            "New Arrivals|this_week",
        ],
    )
    fun `other keys do not match`(key: String) {
        assertThat(key.isNewArrivalsTabKey()).isFalse()
    }
}
