package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.mcpserver.McpExpectedError
import com.intellij.mcpserver.McpToolset
import com.intellij.mcpserver.annotations.McpDescription
import com.intellij.mcpserver.annotations.McpTool
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File

class PhpToolset : McpToolset {
    private val globalMutex = Mutex()

    @McpTool
    @McpDescription(
        "Find all usages of a PHP symbol (function, method, class, constant, property, or parameter). " +
        "If the symbol name is not fully qualified and multiple matches are found, returns a list of possible FQCNs."
    )
    suspend fun find_usages(
        @McpDescription("The symbol to search for. Can be a FQCN like '\\App\\Service\\EmailService::sendEmail' or a short name like 'sendEmail'")
        symbol: String,
        @McpDescription("Number of context lines to include before and after each match (default: 0)")
        contextLines: Int = 0,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): FindUsagesResult = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val service = project.getService(PhpFindUsagesService::class.java)

        val fqcnResult = service.resolveSymbol(symbol)
        if (fqcnResult is SymbolResolutionResult.Ambiguous) {
            return FindUsagesResult(
                error = "Symbol '$symbol' is ambiguous. Multiple symbols match. " +
                    "Please provide the fully qualified name. Possible matches:\n" +
                    fqcnResult.fqcns.joinToString("\n"),
                usages = emptyList(),
            )
        }

        val fqcn = when (fqcnResult) {
            is SymbolResolutionResult.Resolved -> fqcnResult.fqcn
            is SymbolResolutionResult.NotFound -> return FindUsagesResult(
                error = "Symbol '$symbol' not found in the project.",
                usages = emptyList(),
            )
        }

        val usages = service.findUsages(fqcn, contextLines)
        return FindUsagesResult(
            error = null,
            usages = usages.map { usage ->
                UsageLocation(
                    file = usage.relativePath,
                    line = usage.line,
                    column = usage.column,
                    lineText = usage.lineText,
                    fqcn = fqcn,
                    contextBefore = usage.contextBefore.ifEmpty { null },
                    contextAfter = usage.contextAfter.ifEmpty { null },
                )
            },
        )
    }

    @McpTool
    @McpDescription(
        "Returns the public API contract of a PHP file: keeps public methods (with bodies stripped to signatures), " +
        "public fields, public constants, and all use/namespace declarations. " +
        "Removes non-public methods, fields, and method bodies. " +
        "Use this to see what a class exposes to the outside world."
    )
    suspend fun inspect_php_file(
        @McpDescription("Path to the PHP file relative to the project root")
        filePath: String,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): InspectFileResult = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val service = project.getService(PhpContractInspectorService::class.java)
        return service.inspectFile(filePath)
    }

    @McpTool
    @McpDescription(
        "Finds the declaration (definition) location of a PHP symbol: class, method, or field. " +
        "Returns the file path, line number, column, and source line where the symbol is defined. " +
        "Supports FQCN like '\\App\\Service\\EmailService', member syntax 'ClassName::methodName' or 'ClassName::\$fieldName', " +
        "and short names (with ambiguity resolution)."
    )
    suspend fun find_definition(
        @McpDescription("The symbol to find. FQCN like '\\App\\Service\\EmailService', or 'ClassName::methodName', or short name like 'EmailService'")
        symbol: String,
        @McpDescription("Number of context lines to include before and after the definition (default: 0)")
        contextLines: Int = 0,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): FindDefinitionResult = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val service = project.getService(PhpFindUsagesService::class.java)

        val fqcnResult = service.resolveSymbol(symbol)
        if (fqcnResult is SymbolResolutionResult.Ambiguous) {
            return FindDefinitionResult(
                error = "Symbol '$symbol' is ambiguous. Multiple symbols match. " +
                    "Please provide the fully qualified name. Possible matches:\n" +
                    fqcnResult.fqcns.joinToString("\n"),
            )
        }

        val fqcn = when (fqcnResult) {
            is SymbolResolutionResult.Resolved -> fqcnResult.fqcn
            is SymbolResolutionResult.NotFound -> return FindDefinitionResult(
                error = "Symbol '$symbol' not found in the project.",
            )
        }

        val definition = service.findDefinition(fqcn, contextLines)
        if (definition == null) {
            return FindDefinitionResult(error = "Definition not found for '$symbol'.")
        }

        return FindDefinitionResult(
            file = definition.relativePath,
            line = definition.line,
            column = definition.column,
            lineText = definition.lineText,
            contextBefore = definition.contextBefore.ifEmpty { null },
            contextAfter = definition.contextAfter.ifEmpty { null },
        )
    }

    @McpTool
    @McpDescription(
        "Finds all implementations (classes that implement an interface, or subclasses of a class) " +
        "for a given PHP interface or class. Returns the file path, line number, column, source line, " +
        "and FQCN for each implementing class. " +
        "Supports FQCN like '\\App\\Contract\\ServiceInterface' or short names (with ambiguity resolution)."
    )
    suspend fun find_implementations(
        @McpDescription("The interface or class FQCN to find implementations for, like '\\App\\Contract\\ServiceInterface'")
        symbol: String,
        @McpDescription("Number of context lines to include before and after each implementation (default: 0)")
        contextLines: Int = 0,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): FindImplementationsResult = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val service = project.getService(PhpFindUsagesService::class.java)

        val fqcnResult = service.resolveSymbol(symbol)
        if (fqcnResult is SymbolResolutionResult.Ambiguous) {
            return FindImplementationsResult(
                error = "Symbol '$symbol' is ambiguous. Multiple symbols match. " +
                    "Please provide the fully qualified name. Possible matches:\n" +
                    fqcnResult.fqcns.joinToString("\n"),
                implementations = emptyList(),
            )
        }

        val fqcn = when (fqcnResult) {
            is SymbolResolutionResult.Resolved -> fqcnResult.fqcn
            is SymbolResolutionResult.NotFound -> return FindImplementationsResult(
                error = "Symbol '$symbol' not found in the project.",
                implementations = emptyList(),
            )
        }

        val implementations = service.findImplementations(fqcn, contextLines)
        return FindImplementationsResult(
            error = null,
            implementations = implementations.map { impl ->
                ImplementationLocation(
                    file = impl.relativePath,
                    line = impl.line,
                    column = impl.column,
                    lineText = impl.lineText,
                    fqcn = impl.fqcn,
                    contextBefore = impl.contextBefore.ifEmpty { null },
                    contextAfter = impl.contextAfter.ifEmpty { null },
                )
            },
        )
    }

    @McpTool
    @McpDescription(
        "Fuzzy search for PHP symbols (classes, interfaces, traits) by partial name. " +
        "Uses prefix and contains matching. " +
        "Returns matching symbols with their FQCN, file location, and type. " +
        "Use this when you need to find a symbol but don't know the exact FQCN."
    )
    suspend fun search_symbol(
        @McpDescription("Partial symbol name to search for (e.g. 'Controller', 'MetricsTrait', 'Service')")
        query: String,
        @McpDescription("Filter by symbol type, comma-separated values from: 'class', 'interface', 'trait'. Defaults to all types if not specified.")
        types: String? = null,
        @McpDescription("Filter by namespace prefix (e.g. 'App\\\\Service')")
        namespace: String? = null,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): SearchSymbolResult = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val service = project.getService(PhpSymbolSearchService::class.java)

        val typeList = types
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }

        val results = service.searchSymbol(query, typeList, namespace)
        return SearchSymbolResult(
            error = null,
            symbols = results.map { s ->
                SymbolMatch(
                    symbol = s.symbol,
                    fqcn = s.fqcn,
                    type = s.type,
                    file = s.relativePath,
                    line = s.line,
                    column = s.column,
                    lineText = s.lineText,
                )
            },
        )
    }

    @McpTool
    @McpDescription(
        "Renames a PHP class, interface, or trait and updates all references across the project. " +
        "Handles PHP-specific renaming: updates use statements, method calls, string references, etc. " +
        "Use this instead of the generic rename_refactoring when working with PHP symbols."
    )
    suspend fun rename_class(
        @McpDescription("The FQCN of the symbol to rename, e.g. '\\App\\Service\\EmailService'")
        symbol: String,
        @McpDescription("The new short name for the symbol (e.g. 'NewEmailService')")
        newName: String,
        @McpDescription("If true (default), only preview changes without applying them. Set to false to execute the rename.")
        dryRun: Boolean = true,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): RenameClassResultData = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val findService = project.getService(PhpFindUsagesService::class.java)
        val refactorService = project.getService(PhpRefactoringService::class.java)

        val fqcnResult = findService.resolveSymbol(symbol)
        if (fqcnResult is SymbolResolutionResult.Ambiguous) {
            return RenameClassResultData(
                success = false,
                error = "Symbol '$symbol' is ambiguous. Multiple symbols match. " +
                    "Please provide the fully qualified name. Possible matches:\n" +
                    fqcnResult.fqcns.joinToString("\n"),
            )
        }

        val fqcn = when (fqcnResult) {
            is SymbolResolutionResult.Resolved -> fqcnResult.fqcn
            is SymbolResolutionResult.NotFound -> return RenameClassResultData(
                success = false,
                error = "Symbol '$symbol' not found in the project.",
            )
        }

        val result = refactorService.renameClass(fqcn, newName, dryRun)
        return RenameClassResultData(
            success = result.success,
            oldFqcn = result.oldFqcn,
            newFqcn = result.newFqcn,
            affectedFiles = result.affectedFiles,
            error = result.error,
        )
    }

    @McpTool
    @McpDescription(
        "Moves a PHP class, interface, or trait to a new namespace. " +
        "Updates the namespace declaration, moves the file to the corresponding directory, " +
        "and updates all use statements and references across the project."
    )
    suspend fun move_class(
        @McpDescription("The FQCN of the symbol to move, e.g. '\\App\\Service\\EmailService'")
        symbol: String,
        @McpDescription("The target namespace, e.g. 'App\\Mail'")
        newNamespace: String,
        @McpDescription("If true (default), only preview changes without applying them. Set to false to execute the move.")
        dryRun: Boolean = true,
        @McpDescription("Absolute path to the project root directory")
        projectPath: String? = null,
    ): MoveClassResultData = globalMutex.withLock {
        val project = resolveProject(projectPath)
        val findService = project.getService(PhpFindUsagesService::class.java)
        val refactorService = project.getService(PhpRefactoringService::class.java)

        val fqcnResult = findService.resolveSymbol(symbol)
        if (fqcnResult is SymbolResolutionResult.Ambiguous) {
            return MoveClassResultData(
                success = false,
                error = "Symbol '$symbol' is ambiguous. Multiple symbols match. " +
                    "Please provide the fully qualified name. Possible matches:\n" +
                    fqcnResult.fqcns.joinToString("\n"),
            )
        }

        val fqcn = when (fqcnResult) {
            is SymbolResolutionResult.Resolved -> fqcnResult.fqcn
            is SymbolResolutionResult.NotFound -> return MoveClassResultData(
                success = false,
                error = "Symbol '$symbol' not found in the project.",
            )
        }

        val result = refactorService.moveClass(fqcn, newNamespace, dryRun)
        return MoveClassResultData(
            success = result.success,
            oldFqcn = result.oldFqcn,
            newNamespace = result.newNamespace,
            newFile = result.newFile,
            affectedFiles = result.affectedFiles,
            error = result.error,
        )
    }

    // TODO: Use McpProjectLocationInputs.resolveProject() from the MCP framework
    // for proper multi-project resolution (session headers, roots capability)
    private fun resolveProject(projectPath: String?): Project {
        val openProjects = ProjectManager.getInstance().openProjects

        if (projectPath != null) {
            val canonicalPath = File(projectPath).canonicalPath
            val matched = openProjects.firstOrNull {
                it.basePath != null && File(it.basePath).canonicalPath == canonicalPath
            }
            if (matched != null) return matched
        }

        if (openProjects.size == 1) return openProjects[0]

        val projectList = openProjects.mapNotNull { it.basePath }.joinToString("\n")
        val hint = if (projectPath != null) {
            "Project path '$projectPath' does not match any open project. "
        } else {
            "No project path provided. "
        }
        throw McpExpectedError(
            "Cannot determine the target project. $hint Open projects:\n$projectList",
        )
    }
}

@Serializable
data class FindUsagesResult(
    val error: String? = null,
    val usages: List<UsageLocation>,
)

@Serializable
data class UsageLocation(
    val file: String,
    val line: Int,
    val column: Int,
    val lineText: String,
    val fqcn: String,
    val contextBefore: List<String>? = null,
    val contextAfter: List<String>? = null,
)

@Serializable
data class FindDefinitionResult(
    val file: String? = null,
    val line: Int? = null,
    val column: Int? = null,
    val lineText: String? = null,
    val contextBefore: List<String>? = null,
    val contextAfter: List<String>? = null,
    val error: String? = null,
)

@Serializable
data class FindImplementationsResult(
    val error: String? = null,
    val implementations: List<ImplementationLocation>,
)

@Serializable
data class ImplementationLocation(
    val file: String,
    val line: Int,
    val column: Int,
    val lineText: String,
    val fqcn: String,
    val contextBefore: List<String>? = null,
    val contextAfter: List<String>? = null,
)

@Serializable
data class SearchSymbolResult(
    val error: String? = null,
    val symbols: List<SymbolMatch>,
)

@Serializable
data class SymbolMatch(
    val symbol: String,
    val fqcn: String,
    val type: String,
    val file: String,
    val line: Int,
    val column: Int,
    val lineText: String,
)

@Serializable
data class RenameClassResultData(
    val success: Boolean,
    val oldFqcn: String? = null,
    val newFqcn: String? = null,
    val affectedFiles: List<String>? = null,
    val error: String? = null,
)

@Serializable
data class MoveClassResultData(
    val success: Boolean,
    val oldFqcn: String? = null,
    val newNamespace: String? = null,
    val newFile: String? = null,
    val affectedFiles: List<String>? = null,
    val error: String? = null,
)
