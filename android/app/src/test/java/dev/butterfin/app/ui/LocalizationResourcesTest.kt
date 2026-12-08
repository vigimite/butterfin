package dev.butterfin.app.ui

import dev.butterfin.app.ui.shared.SUPPORTED_APP_LOCALES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

private val POSITIONAL_FORMAT_REGEX = Regex("""%(\d+)\$([-#+ 0,(]*)?(\d+)?(?:\.(\d+))?([a-zA-Z])""")

private data class StringEntry(
    val name: String,
    val value: String,
    val translatable: Boolean,
)

private data class PluralEntry(
    val name: String,
    val items: Map<String, String>,
    val translatable: Boolean,
)

private data class StringCatalog(
    val strings: Map<String, StringEntry>,
    val plurals: Map<String, PluralEntry>,
)

private data class FormatSignature(
    val positionalSpecifiers: List<String>,
    val escapedPercentCount: Int,
)

class LocalizationResourcesTest {
    @Test
    fun baseStringsCatalogFollowsHygieneInvariants() {
        val resDir = resolveResDir()
        val baseFile = File(resDir, "values/strings.xml")
        assertTrue("Missing base catalog: ${baseFile.path}", baseFile.isFile)

        val base = parseCatalog(baseFile)
        assertTrue(base.strings.isNotEmpty())
        assertTrue(base.plurals.isNotEmpty())

        val violations = mutableListOf<String>()
        validateCatalogValues(catalog = base, label = "values/strings.xml", violations = violations)

        for ((name, plural) in base.plurals) {
            if (plural.items.keys != setOf("one", "other")) {
                violations.add("values/strings.xml plurals '$name' expected [one, other], got ${plural.items.keys}")
            }
            val otherValue = plural.items["other"] ?: continue
            val expectedSig = extractFormatSignature(otherValue, "values/strings.xml:$name[other]", violations)
            for ((quantity, value) in plural.items) {
                val actualSig = extractFormatSignature(value, "values/strings.xml:$name[$quantity]", violations)
                if (actualSig != expectedSig) {
                    violations.add(
                        "values/strings.xml plurals '$name'[$quantity] placeholders $actualSig != $expectedSig",
                    )
                }
            }
        }

        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun shippedLocaleCatalogsMatchBaseKeysPlaceholdersHygieneAndPluralQuantities() {
        val resDir = resolveResDir()
        val base = parseCatalog(File(resDir, "values/strings.xml"))
        val translatableStrings = base.strings.filterValues { it.translatable }
        val nonTranslatableStringKeys = base.strings.filterValues { !it.translatable }.keys
        val translatablePlurals = base.plurals.filterValues { it.translatable }
        val nonTranslatablePluralKeys = base.plurals.filterValues { !it.translatable }.keys

        val translatedLocales = SUPPORTED_APP_LOCALES.filter { it.resourceQualifier.isNotEmpty() }
        assertEquals(11, translatedLocales.size)

        val violations = mutableListOf<String>()

        for (locale in translatedLocales) {
            val dirName = "values-${locale.resourceQualifier}"
            val catalogFile = File(resDir, "$dirName/strings.xml")
            if (!catalogFile.isFile) {
                violations.add("Missing locale catalog: ${catalogFile.path}")
                continue
            }

            val label = "$dirName/strings.xml"
            val catalog = parseCatalog(catalogFile)
            validateCatalogValues(catalog = catalog, label = label, violations = violations)

            val missingStrings = translatableStrings.keys - catalog.strings.keys
            if (missingStrings.isNotEmpty()) {
                violations.add("$label missing translatable strings: ${missingStrings.sorted()}")
            }

            val duplicatedNonTranslatable = catalog.strings.keys.intersect(nonTranslatableStringKeys)
            if (duplicatedNonTranslatable.isNotEmpty()) {
                violations.add(
                    "$label duplicates translatable=\"false\" strings: ${duplicatedNonTranslatable.sorted()}",
                )
            }

            val extraStrings = catalog.strings.keys - translatableStrings.keys - nonTranslatableStringKeys
            if (extraStrings.isNotEmpty()) {
                violations.add("$label has extra strings not in base: ${extraStrings.sorted()}")
            }

            for ((key, baseEntry) in translatableStrings) {
                val translatedEntry = catalog.strings[key] ?: continue
                val baseSig = extractFormatSignature(baseEntry.value, "values/strings.xml:$key", violations)
                val translatedSig = extractFormatSignature(translatedEntry.value, "$label:$key", violations)
                if (translatedSig != baseSig) {
                    violations.add(
                        "$label string '$key' format mismatch: expected $baseSig, got $translatedSig",
                    )
                }
            }

            val missingPlurals = translatablePlurals.keys - catalog.plurals.keys
            if (missingPlurals.isNotEmpty()) {
                violations.add("$label missing plurals: ${missingPlurals.sorted()}")
            }

            val duplicatedNonTranslatablePlurals = catalog.plurals.keys.intersect(nonTranslatablePluralKeys)
            if (duplicatedNonTranslatablePlurals.isNotEmpty()) {
                violations.add(
                    "$label duplicates translatable=\"false\" plurals: ${duplicatedNonTranslatablePlurals.sorted()}",
                )
            }

            val extraPlurals = catalog.plurals.keys - translatablePlurals.keys - nonTranslatablePluralKeys
            if (extraPlurals.isNotEmpty()) {
                violations.add("$label has extra plurals not in base: ${extraPlurals.sorted()}")
            }

            val expectedQuantities = expectedPluralQuantities(locale.resourceQualifier)
            for ((key, basePlural) in translatablePlurals) {
                val translatedPlural = catalog.plurals[key] ?: continue
                if (translatedPlural.items.keys != expectedQuantities) {
                    violations.add(
                        "$label plurals '$key' quantities mismatch: " +
                            "expected ${expectedQuantities.sorted()}, got ${translatedPlural.items.keys.sorted()}",
                    )
                }
                val baseTemplate = basePlural.items["other"] ?: basePlural.items.values.first()
                val baseSig = extractFormatSignature(baseTemplate, "values/strings.xml:$key[other]", violations)
                for ((quantity, value) in translatedPlural.items) {
                    val actualSig = extractFormatSignature(value, "$label:$key[$quantity]", violations)
                    if (actualSig != baseSig) {
                        violations.add(
                            "$label plurals '$key'[$quantity] format mismatch: " +
                                "expected $baseSig, got $actualSig",
                        )
                    }
                }
            }
        }

        assertTrue(violations.joinToString("\n"), violations.isEmpty())
    }

    @Test
    fun apostropheAndFormatValidatorsDetectCommonLocalizationBugs() {
        assertFalse(hasUnescapedApostrophe("Who\\'s watching?"))
        assertFalse(hasUnescapedApostrophe("\"Who's watching?\""))
        assertFalse(hasUnescapedApostrophe("L’épisode"))
        assertTrue(hasUnescapedApostrophe("Who's watching?"))
        assertTrue(hasUnescapedApostrophe("Who\\\\'s watching?"))

        val cleanViolations = mutableListOf<String>()
        val englishOrder = extractFormatSignature("No results for “%1\$s” in %2\$s.", "en", cleanViolations)
        val japaneseOrder = extractFormatSignature("%2\$s に「%1\$s」の結果はありません。", "ja", cleanViolations)
        assertEquals(englishOrder, japaneseOrder)
        assertTrue(cleanViolations.isEmpty())

        val badViolations = mutableListOf<String>()
        extractFormatSignature("Scanning %1\$d%", "bad", badViolations)
        extractFormatSignature("Resume %s", "bad2", badViolations)
        assertEquals(2, badViolations.size)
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

    private fun parseCatalog(file: File): StringCatalog {
        val factory = DocumentBuilderFactory.newInstance()
        val document = factory.newDocumentBuilder().parse(file)
        val root = document.documentElement
        val strings = LinkedHashMap<String, StringEntry>()
        val plurals = LinkedHashMap<String, PluralEntry>()

        val children = root.childNodes
        for (index in 0 until children.length) {
            val node = children.item(index)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val element = node as Element
            when (element.tagName) {
                "string" -> {
                    val name = element.getAttribute("name").trim()
                    assertTrue("${file.path} has <string> without name", name.isNotEmpty())
                    assertFalse("${file.path} has duplicate <string name=\"$name\">", strings.containsKey(name))
                    val translatable = !element.getAttribute("translatable").equals("false", ignoreCase = true)
                    strings[name] =
                        StringEntry(
                            name = name,
                            value = element.textContent,
                            translatable = translatable,
                        )
                }

                "plurals" -> {
                    val name = element.getAttribute("name").trim()
                    assertTrue("${file.path} has <plurals> without name", name.isNotEmpty())
                    assertFalse("${file.path} has duplicate <plurals name=\"$name\">", plurals.containsKey(name))
                    val translatable = !element.getAttribute("translatable").equals("false", ignoreCase = true)
                    val items = LinkedHashMap<String, String>()
                    val pluralChildren = element.childNodes
                    for (childIndex in 0 until pluralChildren.length) {
                        val child = pluralChildren.item(childIndex)
                        if (child.nodeType != Node.ELEMENT_NODE) continue
                        val itemElement = child as Element
                        if (itemElement.tagName != "item") continue
                        val quantity = itemElement.getAttribute("quantity").trim()
                        assertTrue("${file.path} plurals '$name' has <item> without quantity", quantity.isNotEmpty())
                        assertFalse(
                            "${file.path} plurals '$name' has duplicate quantity '$quantity'",
                            items.containsKey(quantity),
                        )
                        items[quantity] = itemElement.textContent
                    }
                    plurals[name] =
                        PluralEntry(
                            name = name,
                            items = items,
                            translatable = translatable,
                        )
                }
            }
        }
        return StringCatalog(strings = strings, plurals = plurals)
    }

    private fun validateCatalogValues(
        catalog: StringCatalog,
        label: String,
        violations: MutableList<String>,
    ) {
        for ((key, entry) in catalog.strings) {
            validateSingleValue(value = entry.value, location = "$label:$key", violations = violations)
        }
        for ((key, plural) in catalog.plurals) {
            if (plural.items.isEmpty()) {
                violations.add("$label:$key has no plural items")
            }
            for ((quantity, value) in plural.items) {
                validateSingleValue(value = value, location = "$label:$key[$quantity]", violations = violations)
            }
        }
    }

    private fun validateSingleValue(
        value: String,
        location: String,
        violations: MutableList<String>,
    ) {
        val unquoted = value.trim().removeSurrounding("\"")
        if (unquoted.isBlank()) {
            violations.add("$location must not be blank")
        }
        if (hasUnescapedApostrophe(value)) {
            violations.add("$location contains an unescaped apostrophe: $value")
        }
        if (value.contains("...")) {
            violations.add("$location contains ASCII '...' instead of '…': $value")
        }
    }

    private fun hasUnescapedApostrophe(raw: String): Boolean {
        var inDoubleQuotes = false
        var escaped = false
        for (ch in raw) {
            if (escaped) {
                escaped = false
                continue
            }
            when (ch) {
                '\\' -> escaped = true
                '"' -> inDoubleQuotes = !inDoubleQuotes
                '\'' -> if (!inDoubleQuotes) return true
            }
        }
        return false
    }

    private fun extractFormatSignature(
        raw: String,
        location: String,
        violations: MutableList<String>,
    ): FormatSignature {
        val positional = mutableListOf<String>()
        var escapedPercentCount = 0
        var index = 0
        while (index < raw.length) {
            val percentIndex = raw.indexOf('%', startIndex = index)
            if (percentIndex < 0) break
            if (raw.startsWith("%%", startIndex = percentIndex)) {
                escapedPercentCount += 1
                index = percentIndex + 2
            } else {
                val match = POSITIONAL_FORMAT_REGEX.matchAt(raw, percentIndex)
                if (match == null) {
                    violations.add("$location has invalid or non-positional format specifier at $percentIndex: $raw")
                    index = percentIndex + 1
                } else {
                    positional.add(match.value)
                    index = match.range.last + 1
                }
            }
        }
        positional.sort()
        return FormatSignature(
            positionalSpecifiers = positional,
            escapedPercentCount = escapedPercentCount,
        )
    }

    private fun expectedPluralQuantities(resourceQualifier: String): Set<String> =
        when (resourceQualifier) {
            "cs",
            "pl",
            -> setOf("one", "few", "many", "other")

            "es",
            "fr",
            "it",
            "pt",
            -> setOf("one", "many", "other")

            "de",
            "nl",
            -> setOf("one", "other")

            "ja",
            "zh-rCN",
            "ko",
            -> setOf("other")

            else -> error("Unexpected resource qualifier: $resourceQualifier")
        }
}
