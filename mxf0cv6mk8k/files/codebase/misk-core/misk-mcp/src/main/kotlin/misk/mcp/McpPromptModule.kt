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
class McpPromptModule<P : McpPrompt>
private constructor(private val promptClass: KClass<P>, private val qualifier: BindingQualifier?) : KAbstractModule() {

    override fun configure() {
        multibind<McpPrompt>(qualifier).to(promptClass.java)
    }

    companion object {
        fun <P : McpPrompt> create(promptClass: KClass<P>, groupAnnotationClass: KClass<out Annotation>?) =
            McpPromptModule(promptClass = promptClass, qualifier = groupAnnotationClass?.qualifier)

        inline fun <reified GA : Annotation, reified P : McpPrompt> create() =
            create(promptClass = P::class, groupAnnotationClass = GA::class)

        @JvmName("createWithNoGroup")
        inline fun <reified T : McpPrompt> create() = create(promptClass = T::class, groupAnnotationClass = null)

        fun <R : McpPrompt> create(promptClass: KClass<R>, groupAnnotation: Annotation?) =
            McpPromptModule(promptClass = promptClass, qualifier = groupAnnotation?.qualifier)

        inline fun <reified P : McpPrompt> create(groupAnnotation: Annotation?) =
            create(promptClass = P::class, groupAnnotation = groupAnnotation)
    }
}
