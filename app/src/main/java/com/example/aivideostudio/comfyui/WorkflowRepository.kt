package com.example.aivideostudio.comfyui

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

class WorkflowRepository {

    private val fieldDelimiter = "\u001F"
    private val lineDelimiter = "\u001E"

    companion object {
        private fun builtIn(id: String, name: String, fileName: String) = StoredWorkflow(
            id = id,
            name = name,
            mediaType = WorkflowMediaType.VIDEO,
            workflowFileName = fileName,
            supportsNegativePrompt = true,
            supportsSeed = true,
            supportsWidthHeight = true,
            supportsSteps = false,
            supportsCfg = false,
            supportsFrames = true,
            supportsFps = true,
            supportsReferenceImage = true
        )

        val BUILT_IN = listOf(
            builtIn(Ltx.ID_FULL_HD, "Beste Qualität: LTX-2.5 Full HD (80 GB Grafikspeicher empfohlen)", ""),
            builtIn(Ltx.ID_FAST, "LTX-2.5 schnell (geringere Auflösung, zum Testen)", ""),
            builtIn("builtin_wan_vace_14b_quality", "Qualität: Wan VACE 14B (sehr starke Grafikkarte, langsam)", "wan_vace_14b_quality.json"),
            builtIn("builtin_wan_vace_1_3b_quality", "Qualität: Wan VACE 1.3B (kleinere Grafikkarte, langsam)", "wan_vace_1_3b_quality.json"),
            builtIn("builtin_wan_vace_14b", "Schnellvorschau: Wan VACE 14B", "wan_vace_14b.json"),
            builtIn("builtin_wan_vace_1_3b", "Schnellvorschau: Wan VACE 1.3B", "wan_vace_1_3b.json")
        )
    }

    fun importWorkflow(
        context: Context,
        sourceUri: Uri,
        name: String,
        mediaType: WorkflowMediaType
    ): StoredWorkflow? {
        return try {
            val inputStream = context.contentResolver.openInputStream(sourceUri) ?: return null
            val rawJson = inputStream.bufferedReader().use { it.readText() }
            inputStream.close()

            val id = UUID.randomUUID().toString()
            val workflowsDirectory = getWorkflowsDirectory(context)
            val fileName = "$id.json"
            val targetFile = File(workflowsDirectory, fileName)
            targetFile.writeText(rawJson)

            val storedWorkflow = StoredWorkflow(
                id = id,
                name = name,
                mediaType = mediaType,
                workflowFileName = fileName,
                supportsNegativePrompt = rawJson.contains(WorkflowPlaceholders.NEGATIVE_PROMPT),
                supportsSeed = rawJson.contains(WorkflowPlaceholders.SEED),
                supportsWidthHeight = rawJson.contains(WorkflowPlaceholders.WIDTH) && rawJson.contains(WorkflowPlaceholders.HEIGHT),
                supportsSteps = rawJson.contains(WorkflowPlaceholders.STEPS),
                supportsCfg = rawJson.contains(WorkflowPlaceholders.CFG),
                supportsFrames = rawJson.contains(WorkflowPlaceholders.FRAMES),
                supportsFps = rawJson.contains(WorkflowPlaceholders.FPS),
                supportsReferenceImage = rawJson.contains(WorkflowPlaceholders.REFERENCE_IMAGE) ||
                    rawJson.contains(WorkflowPlaceholders.REFERENCE_IMAGE_NAME)
            )

            appendToManifest(context, storedWorkflow)
            storedWorkflow
        } catch (exception: Exception) {
            null
        }
    }

    fun listWorkflows(context: Context): List<StoredWorkflow> {
        val manifestFile = getManifestFile(context)
        val content = if (manifestFile.exists()) manifestFile.readText() else ""
        return BUILT_IN + content.split(lineDelimiter).filter { it.isNotBlank() }.mapNotNull { line ->
            parseManifestLine(line)
        }
    }

    fun loadWorkflowRawJson(context: Context, workflow: StoredWorkflow): String {
        if (BUILT_IN.any { it.id == workflow.id }) {
            return context.assets.open("workflows/${workflow.workflowFileName}")
                .bufferedReader().use { it.readText() }
        }
        val file = File(getWorkflowsDirectory(context), workflow.workflowFileName)
        return if (file.exists()) file.readText() else ""
    }

    fun deleteWorkflow(context: Context, workflow: StoredWorkflow) {
        val file = File(getWorkflowsDirectory(context), workflow.workflowFileName)
        if (file.exists()) {
            file.delete()
        }
        val remaining = listWorkflows(context).filter { it.id != workflow.id && it !in BUILT_IN }
        rewriteManifest(context, remaining)
    }

    private fun getWorkflowsDirectory(context: Context): File {
        val directory = File(context.filesDir, "workflows")
        if (!directory.exists()) {
            directory.mkdirs()
        }
        return directory
    }

    private fun getManifestFile(context: Context): File {
        return File(getWorkflowsDirectory(context), "manifest.txt")
    }

    private fun appendToManifest(context: Context, workflow: StoredWorkflow) {
        val manifestFile = getManifestFile(context)
        val line = encodeManifestLine(workflow)
        manifestFile.appendText(line + lineDelimiter)
    }

    private fun rewriteManifest(context: Context, workflows: List<StoredWorkflow>) {
        val manifestFile = getManifestFile(context)
        val content = workflows.joinToString(separator = "") { encodeManifestLine(it) + lineDelimiter }
        manifestFile.writeText(content)
    }

    private fun encodeManifestLine(workflow: StoredWorkflow): String {
        return listOf(
            workflow.id,
            workflow.name,
            workflow.mediaType.name,
            workflow.workflowFileName,
            workflow.supportsNegativePrompt.toString(),
            workflow.supportsSeed.toString(),
            workflow.supportsWidthHeight.toString(),
            workflow.supportsSteps.toString(),
            workflow.supportsCfg.toString(),
            workflow.supportsFrames.toString(),
            workflow.supportsFps.toString(),
            workflow.supportsReferenceImage.toString()
        ).joinToString(separator = fieldDelimiter)
    }

    private fun parseManifestLine(line: String): StoredWorkflow? {
        val parts = line.split(fieldDelimiter)
        if (parts.size < 12) return null
        return try {
            StoredWorkflow(
                id = parts[0],
                name = parts[1],
                mediaType = WorkflowMediaType.valueOf(parts[2]),
                workflowFileName = parts[3],
                supportsNegativePrompt = parts[4].toBoolean(),
                supportsSeed = parts[5].toBoolean(),
                supportsWidthHeight = parts[6].toBoolean(),
                supportsSteps = parts[7].toBoolean(),
                supportsCfg = parts[8].toBoolean(),
                supportsFrames = parts[9].toBoolean(),
                supportsFps = parts[10].toBoolean(),
                supportsReferenceImage = parts[11].toBoolean()
            )
        } catch (exception: Exception) {
            null
        }
    }
}
