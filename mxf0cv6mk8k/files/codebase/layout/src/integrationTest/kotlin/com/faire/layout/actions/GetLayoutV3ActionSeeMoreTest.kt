package com.faire.layout.actions

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.ViewLayout
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEE_MORE_PAGE)
@MiskTest(startService = true)
internal class GetLayoutV3ActionSeeMoreTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `viewLayout is returned for retailer when setting is true`() {
        val layout = retailerUser.getSeeMoreViewLayout(SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString())
        assertThat(layout).isEqualTo(ViewLayout())
    }

    @Test
    fun `viewLayout is not returned and error is thrown if enum does not correspond to a recommender`() {
        assertThatThrownBy {
            retailerUser.getSeeMoreViewLayout(seeMoreType = (SeeMoreRecommenderType.entries.size + 1).toString())
        }.isBadRequest("Unable to resolve enum value")
    }

    @Test
    fun `viewLayout is not returned and error is thrown if entered value is not a valid integer`() {
        assertThatThrownBy {
            retailerUser.getSeeMoreViewLayout(seeMoreType = "cheese")
        }.isBadRequest("Unable to resolve enum value")
    }
}
