package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.codeInsight.completion.PlainPrefixMatcher
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.jetbrains.php.PhpIndex
import com.jetbrains.php.lang.psi.elements.PhpClass

data class SymbolSearchResult(
    val symbol: String,
    val fqcn: String,
    val type: String,
    val relativePath: String,
    val line: Int,
    val column: Int,
    val lineText: String,
)

@Service(Service.Level.PROJECT)
class PhpSymbolSearchService(private val project: Project) {

    fun searchSymbol(
        query: String,
        types: List<String>? = null,
        namespaceFilter: String? = null,
    ): List<SymbolSearchResult> {
        return ReadAction.compute<List<SymbolSearchResult>, RuntimeException> {
            val phpIndex = PhpIndex.getInstance(project)
            val results = mutableListOf<SymbolSearchResult>()
            val seen = mutableSetOf<String>()
            val matcher = PlainPrefixMatcher(query)
            val cleanNamespace = namespaceFilter?.trimStart('\\')

            val searchClasses = types == null || "class" in types
            val searchInterfaces = types == null || "interface" in types
            val searchTraits = types == null || "trait" in types

            fun matchesNamespace(fqcn: String): Boolean {
                return cleanNamespace == null || fqcn.trimStart('\\').startsWith(cleanNamespace)
            }

            if (searchClasses || searchInterfaces) {
                val classNames = phpIndex.getAllClassNames(matcher)
                for (name in classNames) {
                    if (!name.contains(query, ignoreCase = true)) continue
                    val classes = phpIndex.getClassesByName(name)
                    for (cls in classes) {
                        val info = toSearchResult(cls, "class", phpIndex)
                        if (info != null && matchesNamespace(info.fqcn)) {
                            if (seen.add(info.fqcn)) results.add(info)
                        }
                    }
                }
            }

            if (searchInterfaces) {
                val interfaceNames = phpIndex.getAllInterfaceNames()
                for (name in interfaceNames) {
                    if (!name.contains(query, ignoreCase = true)) continue
                    val interfaces = phpIndex.getInterfacesByName(name)
                    for (iface in interfaces) {
                        val info = toSearchResult(iface, "interface", phpIndex)
                        if (info != null && matchesNamespace(info.fqcn)) {
                            if (seen.add(info.fqcn)) results.add(info)
                        }
                    }
                }
            }

            if (searchTraits) {
                val traitNames = phpIndex.getAllTraitNames()
                for (name in traitNames) {
                    if (!name.contains(query, ignoreCase = true)) continue
                    val traits = phpIndex.getTraitsByName(name)
                    for (trait in traits) {
                        val info = toSearchResult(trait, "trait", phpIndex)
                        if (info != null && matchesNamespace(info.fqcn)) {
                            if (seen.add(info.fqcn)) results.add(info)
                        }
                    }
                }
            }

            results
        }
    }

    private fun toSearchResult(
        phpClass: PhpClass,
        type: String,
        phpIndex: PhpIndex,
    ): SymbolSearchResult? {
        val fqcn = phpClass.fqn
        val file = phpClass.containingFile ?: return null
        val doc = file.viewProvider.document ?: return null
        val range = phpClass.textRange ?: return null
        val offset = range.startOffset
        val line = doc.getLineNumber(offset)
        val lineStart = doc.getLineStartOffset(line)
        val lineEnd = doc.getLineEndOffset(line)
        val lineText = doc.charsSequence.substring(lineStart, lineEnd).trim()

        val base = project.basePath ?: return null
        val relativePath = file.virtualFile.path.removePrefix(base).trimStart('/')

        return SymbolSearchResult(
            symbol = phpClass.name,
            fqcn = fqcn,
            type = type,
            relativePath = relativePath,
            line = line + 1,
            column = offset - lineStart + 1,
            lineText = lineText,
        )
    }
}
