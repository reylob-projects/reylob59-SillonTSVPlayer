package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.model.PresentationEnginePreference
import com.example.model.PresentationFormat

import com.example.presentation.CompositePresentationRenderer
import com.example.presentation.OoxmlSlideCanvasRenderer
import com.example.presentation.PresentationCacheManager
import com.example.presentation.PresentationOpenResult
import com.example.presentation.PresentationWebViewEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PresentationRendererAndCacheTest {

    private lateinit var context: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = File(context.cacheDir, "test_decks_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun ooxmlFallbackRendersRealPptxSlidesAspectNotesAndThumbnails() = runBlocking {
        val pptxFile = createSamplePptxFile(File(tempDir, "Quarterly_Review.pptx"))
        val renderer = CompositePresentationRenderer(
            webViewEngine = PresentationWebViewEngine(context),
            ooxmlFallbackRenderer = OoxmlSlideCanvasRenderer()
        )

        val result = renderer.open(
            context = context,
            uri = Uri.fromFile(pptxFile),
            fileNameHint = pptxFile.name,
            preference = PresentationEnginePreference.CANVAS_FALLBACK
        )
        assertTrue("Expected Success opening valid PPTX, got $result", result is PresentationOpenResult.Success)
        val session = (result as PresentationOpenResult.Success).session
        session.use { s ->
            val info = s.documentInfo
            assertEquals(2, info.slideCount)
            assertEquals(16f / 9f, info.aspectRatio, 0.05f)
            assertEquals("Quarterly Overview", info.slides[0].title)
            assertEquals("Welcome speakers to Q4 review.", info.slides[0].notes)
            assertEquals("Revenue Metrics", info.slides[1].title)

            val slide0 = s.renderSlide(0, 1280, 720)
            assertTrue(slide0.width >= 600)
            assertTrue(slide0.height >= 300)
            assertTrue("Rendered slide should contain non-uniform pixels", hasVisualContent(slide0))

            val thumb1 = s.renderThumbnail(1, 320, 180)
            assertTrue(thumb1.width in 120..320)
            assertTrue(hasVisualContent(thumb1))
        }
    }

    @Test
    fun ooxmlFallbackRendersRealOdpPresentation() = runBlocking {
        val odpFile = createSampleOdpFile(File(tempDir, "Architecture.odp"))
        val renderer = OoxmlSlideCanvasRenderer()
        assertTrue(renderer.supportsFormat(PresentationFormat.ODP))

        val result = renderer.open(
            context = context,
            uri = Uri.fromFile(odpFile),
            fileNameHint = odpFile.name
        )
        assertTrue("Expected Success opening ODP, got $result", result is PresentationOpenResult.Success)
        (result as PresentationOpenResult.Success).session.use { session ->
            assertEquals(2, session.documentInfo.slideCount)
            assertEquals("System Architecture", session.documentInfo.slides[0].title)
            assertEquals("Explain data sync layer here.", session.documentInfo.slides[0].notes)
            val bmp = session.renderSlide(0, 960, 540)
            assertTrue(hasVisualContent(bmp))
        }
    }



    @Test
    fun corruptFileReturnsCleanErrorInsteadOfCrashing() = runBlocking {
        val corrupt = File(tempDir, "broken.pptx").apply {
            writeText("NOT_A_VALID_ZIP_OR_PPTX_FILE")
        }
        val renderer = CompositePresentationRenderer(
            webViewEngine = PresentationWebViewEngine(context)
        )
        val result = renderer.open(
            context = context,
            uri = Uri.fromFile(corrupt),
            fileNameHint = corrupt.name,
            preference = PresentationEnginePreference.CANVAS_FALLBACK
        )
        assertTrue(result is PresentationOpenResult.Error)
    }

    @Test
    fun cacheManagerInvalidatesThumbnailsWhenFileSignatureChanges() = runBlocking {
        val cache = PresentationCacheManager(context)
        cache.clearAll()

        val uri = "content://media/external/file/77"
        val sig1 = PresentationCacheManager.buildSignature(10_000L, 1_700_000_000L)
        val bmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.CYAN)
        }
        val saved = cache.saveThumbnail(uri, sig1, 0, bmp)
        assertNotNull(saved)
        assertTrue(saved!!.exists())

        val reloaded = cache.loadCachedThumbnailBitmap(uri, sig1, 0)
        assertNotNull(reloaded)

        // Modified file size/timestamp -> new signature invalidates previous disk cache
        val sig2 = PresentationCacheManager.buildSignature(12_500L, 1_700_005_000L)
        assertNull(cache.getCachedThumbnailFile(uri, sig2, 0))
        assertFalse(saved.exists())

        cache.clearAll()
    }

    private fun hasVisualContent(bitmap: Bitmap): Boolean {
        val first = bitmap.getPixel(0, 0)
        val w = bitmap.width
        val h = bitmap.height
        for (y in 0 until h step (h / 16).coerceAtLeast(1)) {
            for (x in 0 until w step (w / 16).coerceAtLeast(1)) {
                if (bitmap.getPixel(x, y) != first) return true
            }
        }
        return false
    }

    private fun createSamplePptxFile(dest: File): File {
        ZipOutputStream(FileOutputStream(dest)).use { zos ->
            fun addEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            addEntry(
                "[Content_Types].xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
                  <Override PartName="/ppt/slides/slide1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>
                  <Override PartName="/ppt/slides/slide2.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>
                </Types>
                """.trimIndent()
            )
            addEntry(
                "_rels/.rels",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
                </Relationships>
                """.trimIndent()
            )
            addEntry(
                "ppt/presentation.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <p:sldIdLst>
                    <p:sldId id="256" r:id="rId1"/>
                    <p:sldId id="257" r:id="rId2"/>
                  </p:sldIdLst>
                  <p:sldSz cx="12192000" cy="6858000"/>
                </p:presentation>
                """.trimIndent()
            )
            addEntry(
                "ppt/_rels/presentation.xml.rels",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide2.xml"/>
                </Relationships>
                """.trimIndent()
            )
            addEntry(
                "ppt/slides/slide1.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld>
                    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="101828"/></a:solidFill></p:bgPr></p:bg>
                    <p:spTree>
                      <p:sp>
                        <p:spPr>
                          <a:xfrm><a:off x="914400" y="685800"/><a:ext cx="10363200" cy="1371600"/></a:xfrm>
                          <a:solidFill><a:srgbClr val="00E5FF"/></a:solidFill>
                        </p:spPr>
                        <p:txBody>
                          <a:p><a:r><a:rPr sz="3600" b="1"><a:solidFill><a:srgbClr val="000000"/></a:solidFill></a:rPr><a:t>Quarterly Overview</a:t></a:r></a:p>
                        </p:txBody>
                      </p:sp>
                    </p:spTree>
                  </p:cSld>
                </p:sld>
                """.trimIndent()
            )
            addEntry(
                "ppt/slides/_rels/slide1.xml.rels",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdN1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide1.xml"/>
                </Relationships>
                """.trimIndent()
            )
            addEntry(
                "ppt/notesSlides/notesSlide1.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:notes xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                         xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld><p:spTree><p:sp><p:txBody>
                    <a:p><a:r><a:t>Welcome speakers to Q4 review.</a:t></a:r></a:p>
                  </p:txBody></p:sp></p:spTree></p:cSld>
                </p:notes>
                """.trimIndent()
            )
            addEntry(
                "ppt/slides/slide2.xml",
                """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                       xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                  <p:cSld>
                    <p:spTree>
                      <p:sp>
                        <p:spPr>
                          <a:xfrm><a:off x="914400" y="914400"/><a:ext cx="10363200" cy="1371600"/></a:xfrm>
                          <a:solidFill><a:srgbClr val="FFAA00"/></a:solidFill>
                        </p:spPr>
                        <p:txBody>
                          <a:p><a:r><a:rPr sz="3200"/><a:t>Revenue Metrics</a:t></a:r></a:p>
                        </p:txBody>
                      </p:sp>
                    </p:spTree>
                  </p:cSld>
                </p:sld>
                """.trimIndent()
            )
        }
        return dest
    }

    private fun createSampleOdpFile(dest: File): File {
        ZipOutputStream(FileOutputStream(dest)).use { zos ->
            fun addEntry(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addEntry(
                "content.xml",
                """
                <?xml version="1.0" encoding="UTF-8"?>
                <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                                         xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
                                         xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
                                         xmlns:presentation="urn:oasis:names:tc:opendocument:xmlns:presentation:1.0"
                                         xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0">
                  <office:body><office:presentation>
                    <draw:page draw:name="Slide 1">
                      <draw:frame svg:x="2cm" svg:y="2cm" svg:width="20cm" svg:height="4cm">
                        <draw:text-box><text:p>System Architecture</text:p></draw:text-box>
                      </draw:frame>
                      <presentation:notes>
                        <draw:frame><draw:text-box><text:p>Explain data sync layer here.</text:p></draw:text-box></draw:frame>
                      </presentation:notes>
                    </draw:page>
                    <draw:page draw:name="Slide 2">
                      <draw:frame svg:x="2cm" svg:y="2cm" svg:width="20cm" svg:height="4cm">
                        <draw:text-box><text:p>Offline Cache Design</text:p></draw:text-box>
                      </draw:frame>
                    </draw:page>
                  </office:presentation></office:body>
                </office:document-content>
                """.trimIndent()
            )
        }
        return dest
    }
}
