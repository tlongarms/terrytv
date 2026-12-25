@file:Suppress("PackageDirectoryMismatch")

package androidx.annotation

import kotlin.reflect.KClass

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS)
annotation class OptIn(vararg val markerClass: KClass<out Annotation>)
