package com.github.yakov255.intellijphpmcp.mcp

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.refactoring.rename.RenameProcessor
import com.jetbrains.php.PhpIndex
import com.jetbrains.php.lang.psi.elements.PhpClass
import com.jetbrains.php.refactoring.move.clazz.PhpMoveClassProcessor
import com.jetbrains.php.refactoring.move.clazz.PhpMoveClassSettings

data class RenameClassResult(
    val success: Boolean,
    val oldFqcn: String? = null,
    val newFqcn: String? = null,
    val error: String? = null,
)

data class MoveClassResult(
    val success: Boolean,
    val oldFqcn: String? = null,
    val newNamespace: String? = null,
    val newFile: String? = null,
    val error: String? = null,
)

@Service(Service.Level.PROJECT)
class PhpRefactoringService(private val project: Project) {

    fun renameClass(fqcn: String, newName: String): RenameClassResult {
        val phpClass = resolveClass(fqcn) ?: return RenameClassResult(
            success = false,
            error = "Class '$fqcn' not found in the project.",
        )

        val oldFqcn = phpClass.fqn
        val newFqcn = computeNewFqcn(fqcn, newName)

        ApplicationManager.getApplication().invokeAndWait {
            ApplicationManager.getApplication().runWriteAction {
                val processor = RenameProcessor(project, phpClass, newName, false, false)
                processor.run()
            }
        }

        return RenameClassResult(
            success = true,
            oldFqcn = oldFqcn,
            newFqcn = newFqcn,
        )
    }

    fun moveClass(fqcn: String, newNamespace: String): MoveClassResult {
        val phpClass = resolveClass(fqcn) ?: return MoveClassResult(
            success = false,
            error = "Class '$fqcn' not found in the project.",
        )

        val oldFile = phpClass.containingFile?.virtualFile?.path

        val settings = PhpMoveClassSettings(phpClass, newNamespace, false, false)
        val processor = PhpMoveClassProcessor(project, settings, true, false)

        ApplicationManager.getApplication().invokeAndWait {
            ApplicationManager.getApplication().runWriteAction {
                processor.run()
            }
        }

        return MoveClassResult(
            success = true,
            oldFqcn = fqcn,
            newNamespace = newNamespace,
            newFile = null,
        )
    }

    private fun resolveClass(fqcn: String): PhpClass? {
        return ReadAction.compute<PhpClass?, RuntimeException> {
            val phpIndex = PhpIndex.getInstance(project)
            phpIndex.getClassesByFQN(fqcn.trimStart('\\')).firstOrNull()
                ?: phpIndex.getInterfacesByFQN(fqcn.trimStart('\\')).firstOrNull()
                ?: phpIndex.getTraitsByFQN(fqcn.trimStart('\\')).firstOrNull()
        }
    }

    private fun computeNewFqcn(oldFqcn: String, newName: String): String {
        val parts = oldFqcn.split("\\")
        if (parts.size <= 1) return newName
        return parts.dropLast(1).joinToString("\\") + "\\" + newName
    }
}
