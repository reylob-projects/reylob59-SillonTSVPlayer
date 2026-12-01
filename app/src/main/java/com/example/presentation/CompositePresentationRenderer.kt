package com.example.presentation

import android.content.Context
import android.net.Uri
import com.example.model.PresentationEnginePreference
import com.example.model.PresentationFormat

/**
 * Coordinator for presentation rendering engines:
 * - [PresentationEnginePreference.AUTO]: tries @aiden0z/pptx-renderer primary for high-fidelity offline slides
 *   and falls back seamlessly to Android-safe OOXML/ODP Canvas or Apache POI HSLF renderers.
 * - [PresentationEnginePreference.CANVAS_FALLBACK]: uses open-source Canvas fallbacks directly without WebView.
 */
class CompositePresentationRenderer(
    private val webViewEngine: PresentationWebViewEngine,
    private val aiden0zRenderer: PresentationRenderer = Aiden0zPptxWebViewRenderer(webViewEngine),
    private val ooxmlFallbackRenderer: PresentationRenderer = OoxmlSlideCanvasRenderer(),
    private val hslfFallbackRenderer: PresentationRenderer = PoiHslfCanvasRenderer(),
    private val preferenceProvider: () -> PresentationEnginePreference = { PresentationEnginePreference.AUTO }
) : PresentationRenderer {

    override val engineName: String = "Sillon Presentation Engine (@aiden0z + Canvas)"

    override fun isAvailable(): Boolean =
        aiden0zRenderer.isAvailable() || ooxmlFallbackRenderer.isAvailable() || hslfFallbackRenderer.isAvailable()

    override fun supportsFormat(format: PresentationFormat): Boolean =
        aiden0zRenderer.supportsFormat(format) ||
            ooxmlFallbackRenderer.supportsFormat(format) ||
            hslfFallbackRenderer.supportsFormat(format)

    override suspend fun open(
        context: Context,
        uri: Uri,
        fileNameHint: String?,
        password: String?
    ): PresentationOpenResult = open(
        context = context,
        uri = uri,
        fileNameHint = fileNameHint,
        password = password,
        preference = preferenceProvider()
    )

    suspend fun open(
        context: Context,
        uri: Uri,
        fileNameHint: String? = null,
        password: String? = null,
        preference: PresentationEnginePreference
    ): PresentationOpenResult {
        val format = resolvePresentationFormat(context, uri, fileNameHint)
        val orderedEngines: List<PresentationRenderer> = when (preference) {
            PresentationEnginePreference.AUTO -> listOf(
                aiden0zRenderer,
                ooxmlFallbackRenderer,
                hslfFallbackRenderer
            )
            PresentationEnginePreference.CANVAS_FALLBACK -> listOf(
                ooxmlFallbackRenderer,
                hslfFallbackRenderer
            )
        }.filter { it.isAvailable() && (format == PresentationFormat.UNKNOWN || it.supportsFormat(format)) }

        if (orderedEngines.isEmpty()) {
            return PresentationOpenResult.Error(
                message = "No compatible rendering engine available for ${format.label} files.",
                engineName = "None"
            )
        }

        val errors = mutableListOf<String>()
        for (engine in orderedEngines) {
            when (val result = engine.open(context, uri, fileNameHint, password)) {
                is PresentationOpenResult.Success -> return result
                is PresentationOpenResult.PasswordRequired -> return result
                is PresentationOpenResult.Error -> {
                    errors += "${result.engineName}: ${result.message}"
                }
            }
        }

        return PresentationOpenResult.Error(
            message = errors.joinToString("\n").ifBlank { "Unable to open presentation." },
            engineName = orderedEngines.first().engineName
        )
    }
}
