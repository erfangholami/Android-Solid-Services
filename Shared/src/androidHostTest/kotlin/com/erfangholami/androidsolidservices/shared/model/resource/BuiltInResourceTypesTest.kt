package com.erfangholami.androidsolidservices.shared.model.resource

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.util.zip.ZipFile

/**
 * iOS makes only the resource types that are in the table of [SolidResourceTypes]. Android also makes the
 * other ones, thus the tests of a new type can pass while each read of this type fails on iOS.
 */
class BuiltInResourceTypesTest {

    private fun namesOfClasses(library: File): List<String> {
        val files = if (library.isDirectory) {
            library.walk().map { it.relativeTo(library).invariantSeparatorsPath }.toList()
        } else {
            ZipFile(library).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
        }
        return files.filter { it.endsWith(".class") }.map { it.removeSuffix(".class").replace('/', '.') }
    }

    @Test
    fun `each resource type of the library is in the table`() {
        val library = File(SolidResourceTypes::class.java.protectionDomain.codeSource.location.toURI())

        val types = namesOfClasses(library)
            .map { Class.forName(it, false, javaClass.classLoader) }
            .filter { Resource::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) }

        assertEquals(types.map { it.name }.toSortedSet(), SolidResourceTypes.BUILT_IN.keys.map { it.java.name }.toSortedSet())
    }
}
