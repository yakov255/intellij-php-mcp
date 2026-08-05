package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.refactoring.rename.RenameProcessor
import com.jetbrains.php.PhpIndex
import com.jetbrains.php.lang.PhpFileType
import com.jetbrains.php.lang.psi.elements.PhpClass
import com.jetbrains.php.refactoring.PhpFileCreationInfo
import com.jetbrains.php.refactoring.move.clazz.PhpMoveClassProcessor
import com.jetbrains.php.refactoring.move.clazz.PhpMoveClassSettings
import java.io.File

private val REFACTOR_LOG = Logger.getInstance("intellij-php-mcp.PhpRefactoringService")

data class RenameClassResult(
    val success: Boolean,
    val oldFqcn: String? = null,
    val newFqcn: String? = null,
    val affectedFiles: List<String>? = null,
    val error: String? = null,
)

data class MoveClassResult(
    val success: Boolean,
    val oldFqcn: String? = null,
    val newNamespace: String? = null,
    val newFile: String? = null,
    val affectedFiles: List<String>? = null,
    val error: String? = null,
)

@Service(Service.Level.PROJECT)
class PhpRefactoringService(private val project: Project) {

    private data class RenameMeta(
        val phpClass: PhpClass,
        val oldFqcn: String,
        val newFqcn: String,
        val affectedFiles: List<String>,
    )

    private data class MoveMeta(
        val phpClass: PhpClass,
        val oldFqcn: String,
        val newFilePath: String,
        val affectedFiles: List<String>,
    )

    fun renameClass(fqcn: String, newName: String, dryRun: Boolean = false): RenameClassResult {
        val meta = ReadAction.compute<RenameMeta?, RuntimeException> {
            val cleanFqcn = fqcn.trimStart('\\')
            val phpClass = resolveClass(cleanFqcn) ?: return@compute null
            val oldFqcn = phpClass.fqn.trimStart('\\')
            val newFqcn = computeNewFqcn(oldFqcn, newName)
            val selfPath = phpClass.containingFile?.virtualFile?.let { toRelativePath(it.path) }
            RenameMeta(phpClass, oldFqcn, newFqcn, listOfNotNull(selfPath))
        } ?: return RenameClassResult(
            success = false,
            error = "Class '$fqcn' not found in the project.",
        )

        if (dryRun) {
            return RenameClassResult(
                success = true,
                oldFqcn = meta.oldFqcn,
                newFqcn = meta.newFqcn,
                affectedFiles = meta.affectedFiles,
            )
        }

        ApplicationManager.getApplication().invokeAndWait {
            val processor = RenameProcessor(project, meta.phpClass, newName, true, true)
            processor.run()

            // PSR-4: переименовать файл вслед за классом, если в файле только один класс
            ApplicationManager.getApplication().runWriteAction {
                val psiFile = meta.phpClass.containingFile ?: return@runWriteAction
                val classes = PsiTreeUtil.findChildrenOfType(psiFile, PhpClass::class.java)
                if (classes.size == 1) {
                    val vf = psiFile.virtualFile
                    val newFileName = newName + "." + PhpFileType.INSTANCE.defaultExtension
                    if (vf != null && vf.name != newFileName) {
                        vf.rename(PhpRefactoringService::class.java, newFileName)
                    }
                }
            }
        }

        return RenameClassResult(
            success = true,
            oldFqcn = meta.oldFqcn,
            newFqcn = meta.newFqcn,
            affectedFiles = meta.affectedFiles,
        )
    }

    fun moveClass(fqcn: String, newNamespace: String, dryRun: Boolean = false): MoveClassResult {
        val cleanNs = newNamespace.trimStart('\\')
        val meta = ReadAction.compute<MoveMeta?, RuntimeException> {
            val cleanFqcn = fqcn.trimStart('\\')
            val phpClass = resolveClass(cleanFqcn) ?: return@compute null
            val oldFqcn = phpClass.fqn.trimStart('\\')
            val oldRelativePath = phpClass.containingFile?.virtualFile?.let { toRelativePath(it.path) } ?: ""
            val newFilePath = computeNewFilePath(oldRelativePath, oldFqcn, cleanNs)
            val selfPath = phpClass.containingFile?.virtualFile?.let { toRelativePath(it.path) }
            MoveMeta(phpClass, oldFqcn, newFilePath, listOfNotNull(selfPath))
        } ?: return MoveClassResult(
            success = false,
            error = "Class '$fqcn' not found in the project.",
        )

        // ── DEBUG: детальная диагностика путей ─────────────────────────────────
        REFACTOR_LOG.info(
            "MOVE_DEBUG | fqcn=$fqcn | cleanNs=$cleanNs | dryRun=$dryRun | " +
                "project.basePath=${project.basePath} | " +
                "oldFqcn=${meta.oldFqcn} | " +
                "absoluteFile=${meta.phpClass.containingFile?.virtualFile?.path} | " +
                "oldRelativePath=${meta.affectedFiles.firstOrNull()} | " +
                "computedNewFilePath=${meta.newFilePath}",
        )
        // ── конец DEBUG ───────────────────────────────────────────────────────

        if (dryRun) {
            return MoveClassResult(
                success = true,
                oldFqcn = meta.oldFqcn,
                newNamespace = cleanNs,
                newFile = meta.newFilePath,
                affectedFiles = meta.affectedFiles,
            )
        }

        ApplicationManager.getApplication().invokeAndWait {
            val fileName = (meta.phpClass.name ?: "Class") + "." + PhpFileType.INSTANCE.defaultExtension
            val newDir = meta.newFilePath.substringBeforeLast('/', missingDelimiterValue = "")
            val oldDirPath = meta.phpClass.containingFile?.virtualFile?.parent?.path
            val newDirPath = File(project.basePath ?: "", newDir).path

            val fileCreationInfo = if (newDirPath == oldDirPath) {
                null
            } else {
                PhpFileCreationInfo.generateConfiguration(project, newDirPath, fileName)
            }

            val settings = PhpMoveClassSettings(meta.phpClass, cleanNs, fileCreationInfo, false, false)
            val processor = PhpMoveClassProcessor(project, settings, false, false)
            processor.run()
        }

        return MoveClassResult(
            success = true,
            oldFqcn = meta.oldFqcn,
            newNamespace = cleanNs,
            newFile = meta.newFilePath,
            affectedFiles = meta.affectedFiles,
        )
    }

    private fun computeNewFilePath(oldRelativePath: String, oldFqcn: String, newNamespace: String): String {
        val oldNsParts = oldFqcn.split("\\").dropLast(1)
        val newNsParts = newNamespace.split("\\")
        val pathParts = oldRelativePath.split("/")

        val commonPrefix = oldNsParts.zip(newNsParts).takeWhile { it.first == it.second }.size
        val rootCount = pathParts.size - 1 - (oldNsParts.size - commonPrefix)
        if (rootCount < 0) return oldRelativePath

        val root = pathParts.take(rootCount)
        val newNsTail = newNsParts.drop(commonPrefix)
        val filename = pathParts.last()
        return (root + newNsTail + filename).joinToString("/")
    }

    private fun toRelativePath(absolutePath: String): String {
        val base = project.basePath ?: return absolutePath
        return if (absolutePath.startsWith(base)) {
            absolutePath.removePrefix(base).trimStart('/')
        } else absolutePath
    }

    private fun resolveClass(fqcn: String): PhpClass? {
        return ReadAction.compute<PhpClass?, RuntimeException> {
            val phpIndex = PhpIndex.getInstance(project)
            val clean = fqcn.trimStart('\\')
            phpIndex.getClassesByFQN(clean).firstOrNull()
                ?: phpIndex.getInterfacesByFQN(clean).firstOrNull()
                ?: phpIndex.getTraitsByFQN(clean).firstOrNull()
        }
    }

    private fun computeNewFqcn(oldFqcn: String, newName: String): String {
        val parts = oldFqcn.split("\\")
        if (parts.size <= 1) return newName
        return parts.dropLast(1).joinToString("\\") + "\\" + newName
    }
}
