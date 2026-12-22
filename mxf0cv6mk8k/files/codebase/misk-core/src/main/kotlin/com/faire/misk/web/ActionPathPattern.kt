package com.faire.misk.web

import misk.Action
import misk.web.Delete
import misk.web.Get
import misk.web.Patch
import misk.web.Post
import misk.web.Put
import kotlin.reflect.full.findAnnotation

internal fun Action.pathPattern(): String? {
    return function.findAnnotation<Get>()?.pathPattern
        ?: function.findAnnotation<Post>()?.pathPattern
        ?: function.findAnnotation<Put>()?.pathPattern
        ?: function.findAnnotation<Patch>()?.pathPattern
        ?: function.findAnnotation<Delete>()?.pathPattern
}
