const PRESENTATION_NAMESPACE = 'urn:x-cast:com.example.sillontsv.presentation';
const context = cast.framework.CastReceiverContext.getInstance();
const playerManager = context.getPlayerManager();

const playerEl = document.getElementById('player');
const slideStageEl = document.getElementById('slide-stage');
const slideImageEl = document.getElementById('slide-image');

function showSlideStage(imageUrl) {
  if (!imageUrl) return;
  if (playerEl) {
    playerEl.classList.add('hidden');
  }
  if (slideStageEl) {
    slideStageEl.classList.remove('hidden');
    slideStageEl.setAttribute('aria-hidden', 'false');
  }
  if (slideImageEl) {
    slideImageEl.src = imageUrl;
  }
}

function hideSlideStage() {
  if (slideImageEl) {
    slideImageEl.removeAttribute('src');
  }
  if (slideStageEl) {
    slideStageEl.classList.add('hidden');
    slideStageEl.setAttribute('aria-hidden', 'true');
  }
  if (playerEl) {
    playerEl.classList.remove('hidden');
  }
}

// Listen for SillonTSVPlayer presentation slide updates on the dedicated custom channel
context.addCustomMessageListener(PRESENTATION_NAMESPACE, (event) => {
  try {
    const data = typeof event.data === 'string' ? JSON.parse(event.data) : event.data;
    if (!data || !data.type) return;

    if (data.type === 'SLIDE_UPDATE' && data.imageUrl) {
      showSlideStage(data.imageUrl);
    } else if (data.type === 'SLIDE_CLEAR') {
      hideSlideStage();
    }
  } catch (err) {
    // Ignore malformed messages without disrupting active session
  }
});

// Handle media load requests (video streams OR standard Default Media Receiver image fallback)
playerManager.setMessageInterceptor(
  cast.framework.messages.MessageType.LOAD,
  (loadRequestData) => {
    if (!loadRequestData || !loadRequestData.media) {
      return loadRequestData;
    }

    const contentType = (loadRequestData.media.contentType || '').toLowerCase();
    if (contentType.startsWith('image/')) {
      showSlideStage(loadRequestData.media.contentId);
      return loadRequestData;
    }

    hideSlideStage();

    // Ensure subtitles and alternate audio tracks are enabled when present for videos
    if (loadRequestData.media.tracks && loadRequestData.media.tracks.length > 0) {
      if (!loadRequestData.activeTrackIds || loadRequestData.activeTrackIds.length === 0) {
        const defaultTextTrack = loadRequestData.media.tracks.find(
          (t) => t.type === cast.framework.messages.TrackType.TEXT
        );
        if (defaultTextTrack) {
          loadRequestData.activeTrackIds = [defaultTextTrack.trackId];
        }
      }
    }

    return loadRequestData;
  }
);

playerManager.setMessageInterceptor(
  cast.framework.messages.MessageType.SEEK,
  (seekRequestData) => seekRequestData
);

playerManager.setMessageInterceptor(
  cast.framework.messages.MessageType.EDIT_TRACKS_INFO,
  (editTracksRequest) => editTracksRequest
);

const options = new cast.framework.CastReceiverOptions();
options.disableIdleTimeout = false;
options.maxInactivity = 300;
options.customNamespaces = {};
options.customNamespaces[PRESENTATION_NAMESPACE] = cast.framework.system.MessageType.JSON;
options.supportedCommands =
  cast.framework.messages.Command.ALL_BASIC_MEDIA |
  cast.framework.messages.Command.EDIT_TRACKS |
  cast.framework.messages.Command.PLAYBACK_RATE;

context.start(options);
