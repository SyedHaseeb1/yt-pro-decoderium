/* Runs at document start (before YouTube's own scripts), right before bgplay.js.
   bgplay.js installs a navigator.mediaSession shim; YouTube only uses the media session if it exists
   when its player starts, so the shim has to be there first. These flags are read by the shim's
   playbackState setter and are normally created later by ytpro.js. */
window.pauseAllowed = (typeof window.pauseAllowed === 'undefined') ? true : window.pauseAllowed;
window.PIPause = (typeof window.PIPause === 'undefined') ? false : window.PIPause;
