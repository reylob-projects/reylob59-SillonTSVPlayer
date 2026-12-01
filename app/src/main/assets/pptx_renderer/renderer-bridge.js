import {
  parseZipLazyMedia,
  buildPresentation,
  renderSlide,
  RECOMMENDED_ZIP_LIMITS
} from './aiden0z-pptx-renderer.browser.es.js';

const stageHost = document.getElementById('stage-host');

let activeDeckToken = null;
let activePresentation = null;
let activeSlideHandle = null;
let activeMediaUrlCache = new Map();
let activeChartInstances = new Set();

function notifyBridge(method, ...args) {
  try {
    if (window.SillonBridge && typeof window.SillonBridge[method] === 'function') {
      window.SillonBridge[method](...args);
    }
  } catch (err) {
    console.error('SillonBridge callback failed:', method, err);
  }
}

function disposeActiveSlide() {
  if (activeSlideHandle) {
    try {
      activeSlideHandle.dispose();
    } catch (_) {
      // ignore cleanup error
    }
    activeSlideHandle = null;
  }
  for (const chart of activeChartInstances) {
    try {
      chart.dispose();
    } catch (_) {
      // ignore cleanup error
    }
  }
  activeChartInstances.clear();
  if (stageHost) {
    stageHost.innerHTML = '';
  }
}

function disposeSession() {
  disposeActiveSlide();
  for (const url of activeMediaUrlCache.values()) {
    try {
      URL.revokeObjectURL(url);
    } catch (_) {
      // ignore
    }
  }
  activeMediaUrlCache.clear();
  activePresentation = null;
  activeDeckToken = null;
}

function withTimeout(promise, ms) {
  return Promise.race([
    promise,
    new Promise((resolve) => setTimeout(resolve, ms))
  ]);
}

async function waitForImagesAndFonts(rootEl) {
  if (document.fonts && document.fonts.ready) {
    await withTimeout(document.fonts.ready, 700);
  }
  const imgs = Array.from(rootEl.querySelectorAll('img'));
  if (imgs.length > 0) {
    await withTimeout(
      Promise.all(
        imgs.map((img) => {
          if (img.complete && img.naturalWidth > 0) {
            return typeof img.decode === 'function'
              ? img.decode().catch(() => {})
              : Promise.resolve();
          }
          return new Promise((resolve) => {
            const done = () => resolve();
            img.addEventListener('load', done, { once: true });
            img.addEventListener('error', done, { once: true });
          });
        })
      ),
      1500
    );
  }
  // Wait two animation frames so SVG layout and ECharts <canvas> flush before WebView draw(Canvas)
  await new Promise((resolve) => {
    requestAnimationFrame(() => {
      requestAnimationFrame(resolve);
    });
  });
}

function collectMissingFonts(rootEl, pres) {
  const missing = new Set();
  const embedded = pres?.embeddedFontFamilies;
  const generic = new Set([
    'sans-serif', 'serif', 'monospace', 'cursive', 'fantasy',
    'system-ui', 'ui-sans-serif', 'ui-serif', 'ui-monospace', 'inherit', 'initial'
  ]);
  const nodes = rootEl.querySelectorAll('[style]');
  for (let i = 0; i < Math.min(nodes.length, 400); i++) {
    const ff = nodes[i].style?.fontFamily;
    if (!ff) continue;
    for (const raw of ff.split(',')) {
      const clean = raw.trim().replace(/^["']|["']$/g, '');
      if (!clean || generic.has(clean.toLowerCase())) continue;
      if (embedded && embedded.has(clean)) continue;
      if (clean.startsWith('pptx-emb-')) continue;
      try {
        if (document.fonts && !document.fonts.check(`16px "${clean}"`)) {
          missing.add(clean);
        }
      } catch (_) {
        // ignore check failure
      }
      if (missing.size >= 12) return Array.from(missing);
    }
  }
  return Array.from(missing);
}

window.__sillonPptx = {
  async loadDeck(deckUrl, deckToken) {
    try {
      disposeSession();
      const response = await fetch(deckUrl, { cache: 'no-store' });
      if (!response.ok) {
        throw new Error(`Failed to read local presentation (${response.status})`);
      }
      const buffer = await response.arrayBuffer();
      const files = await parseZipLazyMedia(buffer, RECOMMENDED_ZIP_LIMITS);
      if (!files.presentation) {
        throw new Error('Missing ppt/presentation.xml inside presentation archive.');
      }

      const pres = buildPresentation(files, { lazySlides: true });
      activeDeckToken = deckToken;
      activePresentation = pres;

      const unsupportedNotes = [];
      let hasTimingOrTransition = false;
      let hasOleObjects = false;
      for (const slideXml of files.slides.values()) {
        if (slideXml.includes('p:transition') || slideXml.includes('p:timing')) {
          hasTimingOrTransition = true;
        }
        if (slideXml.includes('p:oleObj') || slideXml.includes('mc:AlternateContent')) {
          if (slideXml.includes('p:oleObj')) hasOleObjects = true;
        }
      }
      if (hasTimingOrTransition) {
        unsupportedNotes.push('Slide transitions and step animations are rendered statically.');
      }
      if (hasOleObjects) {
        unsupportedNotes.push('Embedded OLE objects show static preview fallbacks where available.');
      }
      if ((pres.diagramDrawings?.size ?? 0) > 0) {
        unsupportedNotes.push('SmartArt diagrams render from embedded DrawingML fallback data.');
      }

      const payload = {
        slideCount: pres.slides.length,
        widthPx: pres.width,
        heightPx: pres.height,
        chartCount: pres.charts?.size ?? 0,
        embeddedFontCount: pres.embeddedFonts?.length ?? 0,
        hasUnsupportedEffects: hasTimingOrTransition || hasOleObjects,
        unsupportedNotes
      };
      notifyBridge('onDocumentLoaded', deckToken, JSON.stringify(payload));
    } catch (err) {
      disposeSession();
      notifyBridge(
        'onDocumentError',
        deckToken,
        err && err.message ? String(err.message) : 'Failed to parse presentation archive.'
      );
    }
  },

  async renderSlide(deckToken, slideIndex, requestId) {
    try {
      if (activeDeckToken !== deckToken || !activePresentation) {
        throw new Error('Presentation session is not loaded in renderer.');
      }
      const slide = activePresentation.slides[slideIndex];
      if (!slide) {
        throw new Error(`Slide ${slideIndex + 1} is out of range.`);
      }

      disposeActiveSlide();

      const nodeErrors = [];
      const vw = Math.max(1, document.documentElement.clientWidth || window.innerWidth || activePresentation.width);
      const vh = Math.max(1, document.documentElement.clientHeight || window.innerHeight || activePresentation.height);
      const scale = Math.min(vw / activePresentation.width, vh / activePresentation.height);
      const scaledW = Math.max(1, Math.round(activePresentation.width * scale));
      const scaledH = Math.max(1, Math.round(activePresentation.height * scale));

      const wrapper = document.createElement('div');
      wrapper.style.width = `${scaledW}px`;
      wrapper.style.height = `${scaledH}px`;
      wrapper.style.position = 'relative';
      wrapper.style.overflow = 'hidden';
      wrapper.style.background = '#ffffff';
      wrapper.style.flexShrink = '0';
      stageHost.appendChild(wrapper);

      const handle = renderSlide(activePresentation, slide, {
        externalMedia: 'block',
        pdfjs: false,
        mediaUrlCache: activeMediaUrlCache,
        chartInstances: activeChartInstances,
        onNodeError: (nodeId, error) => {
          nodeErrors.push(`${nodeId}: ${error?.message ?? error}`);
        }
      });
      activeSlideHandle = handle;

      handle.element.style.transform = `scale(${scale})`;
      handle.element.style.transformOrigin = 'top left';
      wrapper.appendChild(handle.element);

      await withTimeout(handle.ready, 2500);
      await waitForImagesAndFonts(wrapper);

      const missingFonts = collectMissingFonts(wrapper, activePresentation);
      notifyBridge(
        'onSlideReady',
        requestId,
        JSON.stringify({
          missingFonts,
          nodeErrors: nodeErrors.slice(0, 6)
        })
      );
    } catch (err) {
      notifyBridge(
        'onSlideError',
        requestId,
        err && err.message ? String(err.message) : 'Failed to render slide.'
      );
    }
  },

  disposeSession() {
    disposeSession();
  }
};

window.__sillonBridgeReady = true;
notifyBridge('onEngineReady');
