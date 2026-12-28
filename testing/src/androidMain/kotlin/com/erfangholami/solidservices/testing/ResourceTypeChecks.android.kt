package com.erfangholami.solidservices.testing

import com.erfangholami.solidservices.core.resource.Resource
import com.erfangholami.solidservices.core.resource.SolidResourceTypes
import java.io.File
import java.lang.reflect.Modifier
import java.net.URI
import java.util.zip.ZipFile
import kotlin.reflect.KClass
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Checks that the table has each resource type of the module that [example] is in.
 *
 * iOS makes only the resource types that are in the table of [SolidResourceTypes]. Android also makes the
 * other ones, thus the tests of a new type can pass while each read of this type fails on iOS.
 */
fun assertEachResourceTypeIsInTable(example: KClass<out Resource>) {
    val types = classesOfModule(example)
        .filter { Resource::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) }

    assertEquals(emptyList(), types.filterNot { SolidResourceTypes.isInTable(it.kotlin) }.map { it.name })
}

/** All classes of the module that [example] is in. */
fun classesOfModule(example: KClass<*>): List<Class<*>> {
    val path = example.java.name.replace('.', '/') + ".class"
    val address = requireNotNull(example.java.classLoader?.getResource(path)) { "no file for $path" }.toString()
    val module = File(URI(address.removePrefix("jar:").removeSuffix(path).removeSuffix("/").removeSuffix("!")))
    val classes = namesOfClasses(module).map { Class.forName(it, false, example.java.classLoader) }
    assertTrue(example.java in classes, "This is not the module of ${example.simpleName}: $module")
    return classes
}

private fun namesOfClasses(module: File): List<String> {
    val files = if (module.isDirectory) {
        module.walk().map { it.relativeTo(module).invariantSeparatorsPath }.toList()
    } else {
        ZipFile(module).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
    }
    return files.filter { it.endsWith(".class") }.map { it.removeSuffix(".class").replace('/', '.') }
}
