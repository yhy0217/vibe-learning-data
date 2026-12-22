package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.images.createImage
import com.faire.proto.data.Image

internal fun AbstractUserTester.uploadImage(
    url: String = "https://example.com/image.jpg",
): Image {
    val imageEvent = serviceEventFixture.createImage(
        Image(url = url),
    )
    return Image(
        token = imageEvent.token.id,
        url = imageEvent.url,
    )
}
