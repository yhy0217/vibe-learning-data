package com.faire.layout.see_more

import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.ViewLayout

interface SeeMoreLayoutFetcher {

    fun getSDUIPage(
        identifier: String,
        seeMoreRecommenderType: SeeMoreRecommenderType,
    ): ViewLayout
}
