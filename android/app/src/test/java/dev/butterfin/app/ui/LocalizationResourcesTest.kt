package dev.butterfin.app.ui

import dev.butterfin.app.ui.shared.SUPPORTED_APP_LOCALES
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private data class ResourceKeys(
    val translatable: Set<String>,
    val nonTranslatable: Set<String>,
) {
    val all: Set<String>
        get() = translatable + nonTranslatable
}

private data class StringCatalogKeys(
    val strings: ResourceKeys,
    val plurals: ResourceKeys,
)

class LocalizationResourcesTest {
    @Test
    fun shippedLocaleCatalogsMatchBaseTranslatableAndNonTranslatableKeys() {
        val resDir = resolveResDir()
        val base = parseCatalogKeys(File(resDir, "values/strings.xml"))
        val translatedLocales = SUPPORTED_APP_LOCALES.filter { it.resourceQualifier.isNotEmpty() }
        assertTrue(translatedLocales.isNotEmpty())

        val violations = mutableListOf<String>()

        for (locale in translatedLocales) {
            val dirName = "values-${locale.resourceQualifier}"
            val catalogFile = File(resDir, "$dirName/strings.xml")
            if (!catalogFile.isFile) {
                violations.add("Missing locale catalog: ${catalogFile.path}")
                continue
            }

            val label = "$dirName/strings.xml"
            val catalog = parseCatalogKeys(catalogFile)

            val missingStrings = base.strings.translatable - catalog.strings.all
            if (missingStrings.isNotEmpty()) {
                violations.add("$label missing translatable strings: ${missingStrings.sorted()}")
            }
            val duplicatedNonTranslatable = catalog.strings.all.intersect(base.strings.nonTranslatable)
            if (duplicatedNonTranslatable.isNotEmpty()) {
                violations.add("$label duplicates translatable=\"false\" strings: ${duplicatedNonTranslatable.sorted()}")
            }
            val extraStrings = catalog.strings.all - base.strings.all
            if (extraStrings.isNotEmpty()) {
                violations.add("$label has extra strings not in base: ${extraStrings.sorted()}")
            }

            val missingPlurals = base.plurals.translatable - catalog.plurals.all
            if (missingPlurals.isNotEmpty()) {
                violations.add("$label missing plurals: ${missingPlurals.sorted()}")
            }
            val duplicatedNonTranslatablePlurals = catalog.plurals.all.intersect(base.plurals.nonTranslatable)
            if (duplicatedNonTranslatablePlurals.isNotEmpty()) {
                violations.add("$label duplicates translatable=\"false\" plurals: ${duplicatedNonTranslatablePlurals.sorted()}")
            }
            val extraPlurals = catalog.plurals.all - base.plurals.all
            if (extraPlurals.isNotEmpty()) {
                violations.add("$label has extra plurals not in base: ${extraPlurals.sorted()}")
            }
        }

        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    private fun resolveResDir(): File {
        val candidates =
            listOf(
                File("src/main/res"),
                File("app/src/main/res"),
                File("android/app/src/main/res"),
            )
        return candidates.firstOrNull { File(it, "values/strings.xml").isFile }
            ?: error("Unable to locate android/app/src/main/res from ${File("").absolutePath}")
    }

    private fun parseCatalogKeys(file: File): StringCatalogKeys {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val translatableStrings = LinkedHashSet<String>()
        val nonTranslatableStrings = LinkedHashSet<String>()
        val translatablePlurals = LinkedHashSet<String>()
        val nonTranslatablePlurals = LinkedHashSet<String>()

        val children = document.documentElement.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val element = node as Element
            val name = element.getAttribute("name").trim()
            val translatable = !element.getAttribute("translatable").equals("false", ignoreCase = true)
            when (element.tagName) {
                "string" -> {
                    assertTrue("${file.path} has <string> without name", name.isNotEmpty())
                    val added = if (translatable) translatableStrings.add(name) else nonTranslatableStrings.add(name)
                    assertTrue("${file.path} has duplicate <string name=\"$name\">", added)
                    assertFalse(
                        "${file.path} has duplicate <string name=\"$name\">",
                        name in (if (translatable) nonTranslatableStrings else translatableStrings),
                    )
                }

                "plurals" -> {
                    assertTrue("${file.path} has <plurals> without name", name.isNotEmpty())
                    val added = if (translatable) translatablePlurals.add(name) else nonTranslatablePlurals.add(name)
                    assertTrue("${file.path} has duplicate <plurals name=\"$name\">", added)
                    assertFalse(
                        "${file.path} has duplicate <plurals name=\"$name\">",
                        name in (if (translatable) nonTranslatablePlurals else translatablePlurals),
                    )
                }
            }
        }
        return StringCatalogKeys(
            strings = ResourceKeys(translatable = translatableStrings, nonTranslatable = nonTranslatableStrings),
            plurals = ResourceKeys(translatable = translatablePlurals, nonTranslatable = nonTranslatablePlurals),
        )
    }
}
