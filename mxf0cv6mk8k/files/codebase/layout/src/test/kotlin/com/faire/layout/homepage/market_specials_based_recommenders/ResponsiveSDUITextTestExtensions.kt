package com.faire.layout.homepage.market_specials_based_recommenders

import com.faire.proto.data.ResponsiveSDUIText

internal fun ResponsiveSDUIText.mobileAndAboveContent(): String {
    return mobileAndAbove!!.slateTextSegments.joinToString("") { it.content!! }
}
