/*
 * Copyright (C) Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Modified copy of misk-mcp 2026.05.30.235949-9f75c59; see misk-core/misk-mcp/README.md.
 */

package misk.mcp

import com.faire.core.misk.inject.KAbstractModule
import misk.annotation.ExperimentalMiskApi
import misk.inject.BindingQualifier
import misk.inject.qualifier
import kotlin.reflect.KClass

@ExperimentalMiskApi
class McpResourceModule<R : McpResource>
private constructor(private val resourceClass: KClass<R>, private val qualifier: BindingQualifier?) :
    KAbstractModule() {

    override fun configure() {
        multibind<McpResource>(qualifier).to(resourceClass.java)
    }

    companion object {
        fun <R : McpResource> create(resourceClass: KClass<R>, groupAnnotationClass: KClass<out Annotation>?) =
            McpResourceModule(resourceClass = resourceClass, qualifier = groupAnnotationClass?.qualifier)

        inline fun <reified GA : Annotation, reified R : McpResource> create() =
            create(resourceClass = R::class, groupAnnotationClass = GA::class)

        @JvmName("createWithNoGroup")
        inline fun <reified R : McpResource> create() = create(resourceClass = R::class, groupAnnotationClass = null)

        fun <R : McpResource> create(resourceClass: KClass<R>, groupAnnotation: Annotation?) =
            McpResourceModule(resourceClass = resourceClass, qualifier = groupAnnotation?.qualifier)

        inline fun <reified R : McpResource> create(groupAnnotation: Annotation?) =
            create(resourceClass = R::class, groupAnnotation = groupAnnotation)
    }
}
