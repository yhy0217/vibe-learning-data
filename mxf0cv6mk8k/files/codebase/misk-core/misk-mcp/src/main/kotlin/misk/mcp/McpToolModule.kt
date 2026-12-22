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
class McpToolModule<T : McpTool<*>>
private constructor(private val toolClass: KClass<T>, private val qualifier: BindingQualifier?) : KAbstractModule() {

    override fun configure() {
        multibind<McpTool<*>>(qualifier).to(toolClass.java)
    }

    companion object {
        fun <T : McpTool<*>> create(toolClass: KClass<T>, groupAnnotationClass: KClass<out Annotation>?) =
            McpToolModule(toolClass = toolClass, qualifier = groupAnnotationClass?.qualifier)

        inline fun <reified GA : Annotation, reified T : McpTool<*>> create() =
            create(toolClass = T::class, groupAnnotationClass = GA::class)

        @JvmName("createWithNoGroup")
        inline fun <reified T : McpTool<*>> create() = create(toolClass = T::class, groupAnnotationClass = null)

        fun <T : McpTool<*>> create(toolClass: KClass<T>, groupAnnotation: Annotation?) =
            McpToolModule(toolClass = toolClass, qualifier = groupAnnotation?.qualifier)

        inline fun <reified T : McpTool<*>> create(groupAnnotation: Annotation?) =
            create(toolClass = T::class, groupAnnotation = groupAnnotation)
    }
}
