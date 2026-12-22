package com.faire.catalogs.images

import com.faire.images.ImageEvent
import com.faire.proto.data.Image

internal fun ImageEvent.toImage(): Image {
    return Image(
        token = token.id,
        width = width,
        height = height,
        sequence = sequence,
        url = url,
        type = type,
        tags = tags.toList(),
    )
}
