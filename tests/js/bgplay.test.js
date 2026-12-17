// bgplay.js bridges the page's media session to the Android notification (ForegroundService).
// Run: node --test tests/js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const SRC = fs.readFileSync(
  path.join(__dirname, '../../app/src/main/assets/scripts/bgplay.js'), 'utf8');

const wait = (ms) => new Promise((r) => setTimeout(r, ms));

/** A WebView-like page: no native navigator.mediaSession, so bgplay.js installs its own. */
function makePage(href = 'https://m.youtube.com/watch?v=abc') {
  const calls = [];
  const video = { currentTime: 12, duration: 200 };
  const record = (name) => (...a) => calls.push([name, ...a]);
  const ctx = {
    calls, video,
    Android: {
      bgStart: record('bgStart'), bgUpdate: record('bgUpdate'), bgPlay: record('bgPlay'),
      bgPause: record('bgPause'), bgStop: record('bgStop'),
    },
    navigator: {},
    location: { href },
    pauseAllowed: true,
    document: {
      getElementsByClassName: () => [video],
      createElement: () => ({ style: {}, getContext: () => ({ drawImage() {} }), toDataURL: () => 'data:image/png;base64,AAAA' }),
    },
    Image: class { set src(_) { setTimeout(() => this.onload && this.onload(), 0); } },
    setTimeout, console,
    pauseCalls: [],
  };
  ctx.PIPause = false;
  ctx.window = ctx; // in a page, window IS the global object
  vm.createContext(ctx);
  vm.runInContext(SRC, ctx);
  return ctx;
}

function meta(ctx) {
  return new ctx.MediaMetadata({ title: 'Song', artist: 'Band', artwork: [{ src: 'x.png' }] });
}

test('first metadata on a watch page starts the notification, then reports playing', async () => {
  const p = makePage();
  p.navigator.mediaSession.metadata = meta(p);
  await wait(250);
  const names = p.calls.map((c) => c[0]);
  assert.deepEqual(names, ['bgStart', 'bgPlay']);
  const [, , title, artist, durationMs] = p.calls[0];
  assert.equal(title, 'Song');
  assert.equal(artist, 'Band');
  assert.equal(durationMs, 200000);
});

test('metadata for the next video updates the notification instead of restarting it', async () => {
  const p = makePage();
  p.navigator.mediaSession.metadata = meta(p);
  await wait(250);
  p.calls.length = 0;
  p.navigator.mediaSession.metadata = meta(p);
  await wait(250);
  assert.deepEqual(p.calls.map((c) => c[0]), ['bgUpdate', 'bgPlay']);
});

test('no notification on non-video pages', async () => {
  const p = makePage('https://m.youtube.com/');
  p.navigator.mediaSession.metadata = meta(p);
  await wait(250);
  assert.equal(p.calls.length, 0);
});

test('playbackState playing/paused is forwarded to the notification', async () => {
  const p = makePage();
  p.navigator.mediaSession.playbackState = 'playing';
  p.navigator.mediaSession.playbackState = 'paused';
  await wait(250);
  assert.deepEqual(p.calls.map((c) => c[0]), ['bgPlay', 'bgPause']);
});

test('notification buttons call the page handlers (playVideo / pauseVideo / playNext)', () => {
  const p = makePage();
  const hit = [];
  for (const a of ['play', 'pause', 'nexttrack', 'previoustrack']) {
    p.navigator.mediaSession.setActionHandler(a, () => hit.push(a));
  }
  vm.runInContext('playVideo(); pauseVideo(); playNext(); playPrev();', p);
  assert.deepEqual(hit, ['play', 'pause', 'nexttrack', 'previoustrack']);
});

test('leaving the video page stops the notification', async () => {
  const p = makePage('https://m.youtube.com/');
  p.navigator.mediaSession.playbackState = 'none';
  assert.deepEqual(p.calls.map((c) => c[0]), ['bgStop']);
});

// ---- document-start installation (why the notification was missing on a fresh start) ----

const EARLY = fs.readFileSync(
  path.join(__dirname, '../../app/src/main/assets/scripts/early.js'), 'utf8');

/** Like makePage, but runs early.js + bgplay.js first, as the app now does at document start. */
function makeEarlyPage() {
  const calls = [];
  const video = { currentTime: 3, duration: 100 };
  const ctx = {
    calls, video,
    Android: { bgStart: (...a) => calls.push(['bgStart', ...a]), bgUpdate() {}, bgPlay: (...a) => calls.push(['bgPlay', ...a]),
               bgPause: (...a) => calls.push(['bgPause', ...a]), bgStop() {} },
    navigator: {}, location: { href: 'https://m.youtube.com/watch?v=abc' },
    document: { getElementsByClassName: () => [video],
      createElement: () => ({ style: {}, getContext: () => ({ drawImage() {} }), toDataURL: () => 'data:image/png;base64,AAAA' }) },
    Image: class { set src(_) { setTimeout(() => this.onload && this.onload(), 0); } },
    setTimeout, console,
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(EARLY + '\n' + SRC, ctx);
  return ctx;
}

test('shim is in place before the page runs: YouTube finds a media session and metadata starts the service', async () => {
  const p = makeEarlyPage();
  assert.equal(typeof p.navigator.mediaSession, 'object');
  p.navigator.mediaSession.metadata = meta(p);
  await wait(250);
  assert.equal(p.calls[0][0], 'bgStart');
});

test('early flags make an early "paused" state safe (ytpro.js has not run yet)', () => {
  const p = makeEarlyPage();
  assert.doesNotThrow(() => { p.navigator.mediaSession.playbackState = 'paused'; });
});

test('without early.js an early "paused" state would throw (why early.js exists)', () => {
  const p = makePage(); // bgplay.js only, no pauseAllowed defined
  delete p.pauseAllowed;
  // the error comes from the vm realm, so compare by name rather than class
  assert.throws(() => { p.navigator.mediaSession.playbackState = 'paused'; }, (e) => e.name === 'ReferenceError');
});
