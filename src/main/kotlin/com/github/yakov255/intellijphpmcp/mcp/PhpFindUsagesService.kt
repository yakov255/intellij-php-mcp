package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiReference
import com.intellij.psi.search.searches.ReferencesSearch
import com.jetbrains.php.PhpIndex
import com.jetbrains.php.lang.psi.elements.Method
import com.jetbrains.php.lang.psi.elements.PhpClass

sealed class SymbolResolutionResult {
    data class Resolved(val fqcn: String) : SymbolResolutionResult()
    data class Ambiguous(val fqcns: List<String>) : SymbolResolutionResult()
    data object NotFound : SymbolResolutionResult()
}

data class UsageInfo(
    val relativePath: String,
    val line: Int,
    val column: Int,
    val lineText: String,
    val contextBefore: List<String> = emptyList(),
    val contextAfter: List<String> = emptyList(),
)

data class DefinitionInfo(
    val relativePath: String,
    val line: Int,
    val column: Int,
    val lineText: String,
    val contextBefore: List<String> = emptyList(),
    val contextAfter: List<String> = emptyList(),
)

data class ImplementationInfo(
    val relativePath: String,
    val line: Int,
    val column: Int,
    val lineText: String,
    val fqcn: String,
    val contextBefore: List<String> = emptyList(),
    val contextAfter: List<String> = emptyList(),
)

@Service(Service.Level.PROJECT)
open class PhpFindUsagesService(private val project: Project) {

    private val heavyOperationLock = Any()

    protected open fun getPhpIndex(): PhpIndex = PhpIndex.getInstance(project)

    fun resolveSymbol(symbol: String): SymbolResolutionResult {
        val clean = symbol.trimStart('\\')
        if (clean.contains("::")) return resolveMemberSymbol(clean)
        if (clean.contains('\\')) return resolveFqcn(clean)
        return resolveShortName(clean)
    }

    private fun resolveMemberSymbol(fullSymbol: String): SymbolResolutionResult {
        val className = fullSymbol.substringBefore("::").trimStart('\\')
        val memberName = fullSymbol.substringAfter("::")
        return ReadAction.compute<SymbolResolutionResult, RuntimeException> {
            val phpIndex = getPhpIndex()
            if (className.contains('\\')) {
                if (classExists(className, phpIndex)) SymbolResolutionResult.Resolved(fullSymbol)
                else SymbolResolutionResult.NotFound
            } else {
                val matches = resolveByAllNames(className, phpIndex)
                when {
                    matches.size == 1 ->
                        SymbolResolutionResult.Resolved("${matches[0]}::$memberName")
                    matches.isEmpty() ->
                        SymbolResolutionResult.NotFound
                    else ->
                        SymbolResolutionResult.Ambiguous(
                            matches.map { "$it::$memberName" }
                        )
                }
            }
        }
    }

    private fun resolveFqcn(fqcn: String): SymbolResolutionResult {
        return ReadAction.compute<SymbolResolutionResult, RuntimeException> {
            val phpIndex = getPhpIndex()
            if (classExists(fqcn, phpIndex)) SymbolResolutionResult.Resolved(fqcn)
            else SymbolResolutionResult.NotFound
        }
    }

    private fun resolveShortName(name: String): SymbolResolutionResult {
        return ReadAction.compute<SymbolResolutionResult, RuntimeException> {
            val phpIndex = getPhpIndex()
            val matches = resolveByAllNames(name, phpIndex)
            when {
                matches.size == 1 -> SymbolResolutionResult.Resolved(matches[0])
                matches.isEmpty() -> SymbolResolutionResult.NotFound
                else -> SymbolResolutionResult.Ambiguous(matches)
            }
        }
    }

    private fun resolveByAllNames(name: String, phpIndex: PhpIndex): List<String> {
        val classMatches = phpIndex.getClassesByName(name).mapNotNull { it.fqn }
        if (classMatches.isNotEmpty()) return classMatches
        val interfaceMatches = phpIndex.getInterfacesByName(name).mapNotNull { it.fqn }
        if (interfaceMatches.isNotEmpty()) return interfaceMatches
        return phpIndex.getTraitsByName(name).mapNotNull { it.fqn }
    }

    private fun classExists(fqcn: String, phpIndex: PhpIndex): Boolean {
        return phpIndex.getClassesByFQN(fqcn).isNotEmpty()
            || phpIndex.getInterfacesByFQN(fqcn).isNotEmpty()
            || phpIndex.getTraitsByFQN(fqcn).isNotEmpty()
    }

    fun findUsages(fqcn: String, contextLines: Int = 0): List<UsageInfo> {
        synchronized(heavyOperationLock) {
            return ReadAction.compute<List<UsageInfo>, RuntimeException> {
                val usages = if (fqcn.contains("::")) findMemberUsages(fqcn)
                else findClassUsages(fqcn)
                if (contextLines > 0) usages.map { it.withContext(contextLines) } else usages
            }
        }
    }

    fun findDefinition(fqcn: String, contextLines: Int = 0): DefinitionInfo? {
        synchronized(heavyOperationLock) {
            return ReadAction.compute<DefinitionInfo?, RuntimeException> {
                val def = if (fqcn.contains("::")) findMemberDefinition(fqcn)
                else findClassDefinition(fqcn)
                if (def != null && contextLines > 0) def.withContext(contextLines) else def
            }
        }
    }

    fun findImplementations(fqcn: String, contextLines: Int = 0): List<ImplementationInfo> {
        synchronized(heavyOperationLock) {
            return ReadAction.compute<List<ImplementationInfo>, RuntimeException> {
                val clean = fqcn.trimStart('\\')
                val phpIndex = getPhpIndex()
                val phpClass = phpIndex.getClassesByFQN(clean).firstOrNull()
                    ?: phpIndex.getInterfacesByFQN(clean).firstOrNull()
                    ?: phpIndex.getTraitsByFQN(clean).firstOrNull()
                    ?: return@compute emptyList()

                val impls = phpIndex.getDirectSubclasses(clean).mapNotNull { child ->
                    val def = definitionFromElement(child) ?: return@mapNotNull null
                    ImplementationInfo(
                        relativePath = def.relativePath,
                        line = def.line,
                        column = def.column,
                        lineText = def.lineText,
                        fqcn = child.fqn,
                    )
                }
                if (contextLines > 0) impls.map { it.withContext(contextLines) } else impls
            }
        }
    }

    private fun findClassUsages(fqcn: String): List<UsageInfo> {
        val clean = fqcn.trimStart('\\')
        val phpIndex = getPhpIndex()
        val phpClass = phpIndex.getClassesByFQN(clean).firstOrNull()
            ?: phpIndex.getInterfacesByFQN(clean).firstOrNull()
            ?: phpIndex.getTraitsByFQN(clean).firstOrNull()
            ?: return emptyList()
        return ReferencesSearch.search(phpClass).findAll()
            .mapNotNull { it.toUsageInfo() }
    }

    private fun findMemberUsages(fullSymbol: String): List<UsageInfo> {
        val parts = fullSymbol.split("::", limit = 2)
        val className = parts[0].trimStart('\\')
        val memberName = parts[1].trimStart('$')
        val phpIndex = getPhpIndex()
        val phpClass = phpIndex.getClassesByFQN(className).firstOrNull()
            ?: phpIndex.getInterfacesByFQN(className).firstOrNull()
            ?: phpIndex.getTraitsByFQN(className).firstOrNull()
            ?: return emptyList()

        val directUsages = mutableListOf<UsageInfo>()

        phpClass.methods.firstOrNull { it.name == memberName }?.let { method ->
            directUsages.addAll(searchMethodUsages(method))
        }
        phpClass.fields.firstOrNull { it.name == memberName }?.let { field ->
            directUsages.addAll(
                ReferencesSearch.search(field).findAll().mapNotNull { it.toUsageInfo() }
            )
        }
        if (directUsages.isEmpty() && phpClass.isTrait) {
            return findTraitMemberUsages(phpClass, memberName)
        }
        return directUsages
    }

    private fun searchMethodUsages(method: Method): List<UsageInfo> {
        return ReferencesSearch.search(method).findAll()
            .mapNotNull { it.toUsageInfo() }
    }

    private fun findTraitMemberUsages(traitClass: PhpClass, memberName: String): List<UsageInfo> {
        val phpIndex = getPhpIndex()
        val seen = mutableSetOf<String>()
        val results = mutableListOf<UsageInfo>()

        val traitFqcn = traitClass.fqn
        val traitUsers = phpIndex.getTraitUsagesByFQN(traitFqcn)

        for (userFqcn in traitUsers) {
            val clean = userFqcn.trimStart('\\')
            val userClass = phpIndex.getClassesByFQN(clean).firstOrNull()
                ?: phpIndex.getInterfacesByFQN(clean).firstOrNull()
                ?: phpIndex.getTraitsByFQN(clean).firstOrNull()
                ?: continue

            collectMemberUsagesFromClass(userClass, memberName, seen, results, phpIndex)
        }

        return results
    }

    private fun collectMemberUsagesFromClass(
        phpClass: PhpClass,
        memberName: String,
        seen: MutableSet<String>,
        results: MutableList<UsageInfo>,
        phpIndex: PhpIndex,
    ) {
        val fqcn = phpClass.fqn
        val key = phpClass.findMethodsByName(memberName).firstOrNull()?.fqn ?: "$fqcn::$memberName"
        if (!seen.add(key)) return

        phpClass.findMethodsByName(memberName).firstOrNull()?.let { method ->
            results.addAll(searchMethodUsages(method))
        }
        phpClass.fields.firstOrNull { it.name == memberName }?.let { field ->
            results.addAll(
                ReferencesSearch.search(field).findAll().mapNotNull { it.toUsageInfo() }
            )
        }

        for (child in phpIndex.getDirectSubclasses(fqcn)) {
            collectMemberUsagesFromClass(child, memberName, seen, results, phpIndex)
        }
    }

    private fun findClassDefinition(fqcn: String): DefinitionInfo? {
        val clean = fqcn.trimStart('\\')
        val phpIndex = getPhpIndex()
        val phpClass = phpIndex.getClassesByFQN(clean).firstOrNull()
            ?: phpIndex.getInterfacesByFQN(clean).firstOrNull()
            ?: phpIndex.getTraitsByFQN(clean).firstOrNull()
            ?: return null
        return definitionFromElement(phpClass)
    }

    private fun findMemberDefinition(fullSymbol: String): DefinitionInfo? {
        val parts = fullSymbol.split("::", limit = 2)
        val className = parts[0].trimStart('\\')
        val memberName = parts[1].trimStart('$')
        val phpIndex = getPhpIndex()
        val phpClass = phpIndex.getClassesByFQN(className).firstOrNull()
            ?: phpIndex.getInterfacesByFQN(className).firstOrNull()
            ?: phpIndex.getTraitsByFQN(className).firstOrNull()
            ?: return null

        phpClass.methods.firstOrNull { it.name == memberName }?.let { return definitionFromElement(it) }
        phpClass.fields.firstOrNull { it.name == memberName }?.let { return definitionFromElement(it) }
        return null
    }

    private fun definitionFromElement(element: PsiElement): DefinitionInfo? {
        val file = element.containingFile ?: return null
        val doc = file.viewProvider.document ?: return null
        val range = element.textRange ?: return null
        val offset = range.startOffset
        val line = doc.getLineNumber(offset)
        val lineStart = doc.getLineStartOffset(line)
        val lineEnd = doc.getLineEndOffset(line)
        val lineText = doc.charsSequence.substring(lineStart, lineEnd).trim()
        return DefinitionInfo(
            relativePath = relativePath(file.virtualFile.path),
            line = line + 1,
            column = offset - lineStart + 1,
            lineText = lineText,
        )
    }

    private fun PsiReference.toUsageInfo(): UsageInfo? {
        val element = element
        val file = element.containingFile ?: return null
        val doc = file.viewProvider.document ?: return null
        val range = element.textRange ?: return null
        val offset = range.startOffset
        val line = doc.getLineNumber(offset)
        val lineStart = doc.getLineStartOffset(line)
        val lineEnd = doc.getLineEndOffset(line)
        val lineText = doc.charsSequence.substring(lineStart, lineEnd).trim()
        return UsageInfo(
            relativePath = relativePath(file.virtualFile.path),
            line = line + 1,
            column = offset - lineStart + 1,
            lineText = lineText,
        )
    }

    private fun relativePath(absolutePath: String): String {
        val base = project.basePath ?: return absolutePath
        if (absolutePath.startsWith(base)) {
            return absolutePath.removePrefix(base).trimStart('/')
        }
        return absolutePath
    }

    private fun UsageInfo.withContext(lines: Int): UsageInfo {
        val ctx = getContext(this.relativePath, this.line, lines) ?: return this
        return copy(contextBefore = ctx.first, contextAfter = ctx.second)
    }

    private fun DefinitionInfo.withContext(lines: Int): DefinitionInfo {
        val ctx = getContext(this.relativePath, this.line, lines) ?: return this
        return copy(contextBefore = ctx.first, contextAfter = ctx.second)
    }

    private fun ImplementationInfo.withContext(lines: Int): ImplementationInfo {
        val ctx = getContext(this.relativePath, this.line, lines) ?: return this
        return copy(contextBefore = ctx.first, contextAfter = ctx.second)
    }

    private fun getContext(relativePath: String, targetLine: Int, lines: Int): Pair<List<String>, List<String>>? {
        val base = project.basePath ?: return null
        val file = java.io.File(base, relativePath)
        if (!file.exists()) return null
        val text = file.readText()
        val doc = com.intellij.openapi.editor.impl.DocumentImpl(text)
        val zeroBased = targetLine - 1
        val before = (maxOf(0, zeroBased - lines) until zeroBased).map { l ->
            if (l < doc.lineCount) getLineText(doc, l) else ""
        }
        val after = (zeroBased + 1..minOf(zeroBased + lines, doc.lineCount - 1)).map { l ->
            if (l < doc.lineCount) getLineText(doc, l) else ""
        }
        return Pair(before, after)
    }

    private fun getLineText(doc: com.intellij.openapi.editor.Document, line: Int): String {
        val start = doc.getLineStartOffset(line)
        val end = doc.getLineEndOffset(line)
        return doc.charsSequence.substring(start, end).trim()
    }
}
