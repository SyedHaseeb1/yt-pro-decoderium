// Notification Next / Previous fallbacks in ytpro.js. Run: node --test tests/js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const SRC = fs.readFileSync(
  path.join(__dirname, '../../app/src/main/assets/scripts/ytpro.js'), 'utf8');

function extractFunction(name) {
  const start = SRC.indexOf(`function ${name}(`);
  assert.notEqual(start, -1, `function ${name} not found`);
  let i = SRC.indexOf('{', start), depth = 0;
  for (; i < SRC.length; i++) {
    if (SRC[i] === '{') depth++;
    else if (SRC[i] === '}' && --depth === 0) return SRC.slice(start, i + 1);
  }
  throw new Error('unbalanced');
}

const el = (attrs = {}) => ({
  clicks: 0, disabled: false,
  click() { this.clicks++; },
  getAttribute(n) { return attrs[n] ?? null; },
});

function makeEnv({ handlers, nextBtn = null, prevBtn = null, links = [], search = '?v=cur', currentTime = 0, historyLen = 1 } = {}) {
  const log = [];
  const video = { currentTime };
  const ctx = {
    log, video,
    handlers,
    document: {
      querySelector(sel) {
        if (sel.includes('ytp-next-button')) return nextBtn;
        if (sel.includes('ytp-prev-button')) return prevBtn;
        return null;
      },
      querySelectorAll: () => links,
      getElementsByClassName: () => [video],
    },
    location: { search },
    history: { length: historyLen, back() { log.push('history.back'); } },
    URLSearchParams,
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(['ytproVisible', 'ytproNext', 'ytproPrev'].map(extractFunction).join('\n'), ctx);
  return ctx;
}

// ---- Next ----

test('Next uses YouTube\'s own handler when it exists', () => {
  const calls = [];
  const env = makeEnv({ handlers: { nexttrack: () => calls.push('next') } });
  assert.equal(env.ytproNext(), 'handler');
  assert.deepEqual(calls, ['next']);
});

test('Next works when YouTube registered no handler (the failing case)', () => {
  const related = el({ href: '/watch?v=other' });
  const env = makeEnv({ handlers: {}, links: [related] });
  assert.equal(env.ytproNext(), 'related');
  assert.equal(related.clicks, 1);
});

test('Next works when there is no handlers object at all (native media session)', () => {
  const related = el({ href: '/watch?v=other' });
  const env = makeEnv({ handlers: undefined, links: [related] });
  assert.equal(env.ytproNext(), 'related');
});

test('Next falls back if the handler throws', () => {
  const btn = el();
  const env = makeEnv({ handlers: { nexttrack() { throw new Error('boom'); } }, nextBtn: btn });
  assert.equal(env.ytproNext(), 'button');
  assert.equal(btn.clicks, 1);
});

test('Next prefers the player\'s next button, but not when it is disabled', () => {
  const btn = el();
  assert.equal(makeEnv({ nextBtn: btn, links: [el({ href: '/watch?v=o' })] }).ytproNext(), 'button');

  const off = el({ 'aria-disabled': 'true' });
  const related = el({ href: '/watch?v=o' });
  assert.equal(makeEnv({ nextBtn: off, links: [related] }).ytproNext(), 'related');
  assert.equal(off.clicks, 0);
});

test('Next skips the video that is already playing', () => {
  const same = el({ href: '/watch?v=cur&pp=x' });
  const other = el({ href: '/watch?v=other' });
  const env = makeEnv({ links: [same, other], search: '?v=cur' });
  assert.equal(env.ytproNext(), 'related');
  assert.equal(same.clicks, 0);
  assert.equal(other.clicks, 1);
});

test('Next reports "none" and does not throw when nothing is available', () => {
  assert.equal(makeEnv({ handlers: {} }).ytproNext(), 'none');
});

// ---- Previous ----

test('Previous uses YouTube\'s handler when it exists', () => {
  const calls = [];
  const env = makeEnv({ handlers: { previoustrack: () => calls.push('prev') } });
  assert.equal(env.ytproPrev(), 'handler');
  assert.deepEqual(calls, ['prev']);
});

test('Previous restarts a video that is already underway', () => {
  const env = makeEnv({ handlers: {}, currentTime: 42 });
  assert.equal(env.ytproPrev(), 'restart');
  assert.equal(env.video.currentTime, 0);
});

test('Previous near the start goes back a page', () => {
  const env = makeEnv({ handlers: {}, currentTime: 1, historyLen: 3 });
  assert.equal(env.ytproPrev(), 'back');
  assert.deepEqual(env.log, ['history.back']);
});

test('Previous with nothing to go back to does nothing', () => {
  assert.equal(makeEnv({ handlers: {}, currentTime: 1, historyLen: 1 }).ytproPrev(), 'none');
});
