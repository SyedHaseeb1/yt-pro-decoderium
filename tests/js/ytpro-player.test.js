// Tests for the player-control functions in app/src/main/assets/scripts/ytpro.js.
// Run: node --test tests/js
// The functions are pulled out of the (huge, browser-only) script by name and run in a vm sandbox
// with a fake <video>, so no browser or jsdom is needed.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const SRC = fs.readFileSync(
  path.join(__dirname, '../../app/src/main/assets/scripts/ytpro.js'), 'utf8');

function extractFunction(name) {
  const start = SRC.indexOf(`function ${name}(`);
  assert.notEqual(start, -1, `function ${name} not found in ytpro.js`);
  let i = SRC.indexOf('{', start), depth = 0;
  for (; i < SRC.length; i++) {
    if (SRC[i] === '{') depth++;
    else if (SRC[i] === '}' && --depth === 0) return SRC.slice(start, i + 1);
  }
  throw new Error(`unbalanced braces in ${name}`);
}

/** Fake <video> that honours the same pause() gate ytpro.js installs on HTMLMediaElement. */
function makeEnv({ playing = true, pauseAllowed = true } = {}) {
  const log = [];
  const listeners = {};
  const video = {
    paused: !playing,
    ended: false,
    pause() {
      if (ctx.pauseAllowed || ctx.window.PIPause) { video.paused = true; log.push('pause'); }
    },
    play() { video.paused = false; log.push('play'); return Promise.resolve(); },
    addEventListener(ev, fn) { listeners[ev] = fn; },
    fire(ev) { listeners[ev] && listeners[ev](); },
  };
  const ctx = {
    log, video, isPIP: true, pauseAllowed,
    window: { PIPause: false },
    document: {
      getElementsByClassName: (c) => (c === 'video-stream' ? [video] : []),
      exitFullscreen() { log.push('exitFullscreen(patched)'); },
    },
    originalExitFullscreen() { log.push('exitFullscreen'); },
    originalPause() {},
    console,
  };
  ctx.window.window = ctx.window;
  vm.createContext(ctx);
  vm.runInContext(
    ['removePIP', 'dismissPIP', 'ytproBtPause', 'ytproBtResume'].map(extractFunction).join('\n'), ctx);
  return ctx;
}

// ---- PiP dismiss (task 3) ----

test('dismissPIP pauses the video and never calls play()', () => {
  const env = makeEnv({ playing: true, pauseAllowed: false }); // PiP: pause normally blocked
  env.dismissPIP();
  assert.equal(env.video.paused, true);
  assert.ok(!env.log.includes('play'), 'must not resume playback');
});

test('dismissPIP leaves PiP state clean and exits fullscreen', () => {
  const env = makeEnv({ pauseAllowed: false });
  env.window.PIPause = true;
  env.dismissPIP();
  assert.equal(env.isPIP, false);
  assert.equal(env.pauseAllowed, true);
  assert.equal(env.window.PIPause, false);
  assert.ok(env.log.includes('exitFullscreen'));
});

test('dismissPIP does not throw when there is no video element', () => {
  const env = makeEnv();
  env.document.getElementsByClassName = () => [];
  assert.doesNotThrow(() => env.dismissPIP());
});

test('removePIP (expand) still restarts playback — unchanged behaviour', () => {
  const env = makeEnv({ playing: true });
  env.document.exitFullscreen = () => {};
  env.setTimeout = (fn) => fn(); // run the delayed play() immediately
  env.removePIP();
  assert.ok(env.log.includes('play'));
});

// ---- Bluetooth pause/resume (tasks 1 & 4) ----

test('ytproBtPause pauses a playing video and reports true', () => {
  const env = makeEnv({ playing: true });
  assert.equal(env.ytproBtPause(), true);
  assert.equal(env.video.paused, true);
});

test('ytproBtPause pauses even in PiP, where pause() is normally blocked', () => {
  const env = makeEnv({ playing: true, pauseAllowed: false });
  assert.equal(env.ytproBtPause(), true);
  assert.equal(env.video.paused, true);
  assert.equal(env.window.PIPause, false, 'PIPause flag must be reset');
});

test('ytproBtPause does nothing and reports false when already paused', () => {
  const env = makeEnv({ playing: false });
  assert.equal(env.ytproBtPause(), false);
  assert.equal(env.window.ytproBtResumePending, undefined);
});

test('ytproBtPause reports false when there is no video or it has ended', () => {
  const env = makeEnv({ playing: true });
  env.video.ended = true;
  assert.equal(env.ytproBtPause(), false);
  env.document.getElementsByClassName = () => [];
  assert.equal(env.ytproBtPause(), false);
});

test('ytproBtResume resumes after our own pause, exactly once', () => {
  const env = makeEnv({ playing: true });
  env.ytproBtPause();
  assert.equal(env.ytproBtResume(), true);
  assert.equal(env.video.paused, false);
  assert.equal(env.ytproBtResume(), false);
});

test('ytproBtResume does nothing if we never paused', () => {
  const env = makeEnv({ playing: false });
  assert.equal(env.ytproBtResume(), false);
  assert.equal(env.video.paused, true);
});

test('manual play after the disconnect cancels the auto-resume', () => {
  const env = makeEnv({ playing: true });
  env.ytproBtPause();
  env.video.paused = false; env.video.fire('play'); // user taps play
  env.video.paused = true;                           // ...then pauses again
  assert.equal(env.ytproBtResume(), false);
  assert.equal(env.video.paused, true);
});

// ---- Resume-on-Bluetooth state saving (task 4) ----

function makeResumeEnv({ path = '/watch', playing = true, currentTime = 61.5, title = 'Song - YouTube' } = {}) {
  const calls = [];
  const listeners = {};
  const video = {
    paused: !playing, ended: false, currentTime,
    addEventListener(ev, fn) { listeners[ev] = fn; },
  };
  const ctx = {
    calls, video, listeners,
    Android: { saveProgress: (...a) => calls.push(a) },
    window: { location: { pathname: path, href: `https://m.youtube.com${path}?v=abc` } },
    document: { title, getElementsByClassName: () => [video] },
    isFinite,
  };
  vm.createContext(ctx);
  vm.runInContext(extractFunction('ytproResumeTick'), ctx);
  return ctx;
}

test('ytproResumeTick reports url, position, playing state and a clean title', () => {
  const env = makeResumeEnv();
  env.ytproResumeTick();
  assert.deepEqual(env.calls, [['https://m.youtube.com/watch?v=abc', 61.5, true, 'Song']]);
});

test('ytproResumeTick reports playing=false when paused or ended', () => {
  const paused = makeResumeEnv({ playing: false });
  paused.ytproResumeTick();
  assert.equal(paused.calls[0][2], false);

  const ended = makeResumeEnv();
  ended.video.ended = true;
  ended.ytproResumeTick();
  assert.equal(ended.calls[0][2], false);
});

test('ytproResumeTick saves nothing outside /watch pages', () => {
  for (const p of ['/', '/shorts/abc', '/feed/subscriptions']) {
    const env = makeResumeEnv({ path: p });
    env.ytproResumeTick();
    assert.equal(env.calls.length, 0, p);
  }
});

test('ytproResumeTick is safe without the Android bridge, a video, or a valid time', () => {
  const noBridge = makeResumeEnv();
  delete noBridge.Android;
  assert.doesNotThrow(() => noBridge.ytproResumeTick());

  const oldBridge = makeResumeEnv();
  oldBridge.Android = {};
  assert.doesNotThrow(() => oldBridge.ytproResumeTick());

  const noVideo = makeResumeEnv();
  noVideo.document.getElementsByClassName = () => [];
  noVideo.ytproResumeTick();
  assert.equal(noVideo.calls.length, 0);

  const nan = makeResumeEnv({ currentTime: NaN });
  nan.ytproResumeTick();
  assert.equal(nan.calls.length, 0);
});

test('ytproResumeTick saves immediately on pause/ended, hooking the video only once', () => {
  const env = makeResumeEnv();
  env.ytproResumeTick();
  env.ytproResumeTick();
  assert.equal(env.calls.length, 2);
  assert.equal(typeof env.listeners.pause, 'function');
  assert.equal(typeof env.listeners.ended, 'function');

  env.video.paused = true;
  env.listeners.pause();
  assert.equal(env.calls.length, 3);
  assert.equal(env.calls[2][2], false);
});
