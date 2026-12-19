const test = require('node:test');
const assert = require('node:assert');
const C = require('../app/src/main/assets/ui/core.js');

const props = s => Object.fromEntries(C.toProps(s));
const preset = id => C.PRESETS.find(p => p.id === id).settings;

test('every preset writes only safe property names and values', () => {
  for (const p of C.PRESETS) {
    for (const [name, value] of C.toProps(p.settings)) {
      assert.match(name, /^debug\.oculus\.[A-Za-z0-9_.]+$/);
      assert.match(value, /^[A-Za-z0-9_.,\-]*$/);
      assert.ok(!/NaN|undefined|null|false/.test(value), `${p.id} ${name}=${value}`);
    }
    assert.deepStrictEqual(C.sanitize(p.settings), Object.assign({}, p.settings), `${p.id} is changed by sanitize`);
  }
});

test('the required presets exist', () => {
  for (const id of ['performance', 'balanced', 'quality', 'beatsaber']) assert.ok(preset(id));
});

test('Beat Saber: low stabilisation, view pulled back a little, full-rate 60 fps', () => {
  const s = preset('beatsaber');
  assert.strictEqual(s.stab, 'low');
  assert.ok(s.pullback > 0 && s.pullback <= 55);
  const p = props(s);
  assert.strictEqual(p['debug.oculus.fullRateCapture'], '1');
  assert.ok(+p['debug.oculus.eyeFovOutward'] > 50);
  assert.strictEqual(p['debug.oculus.capture.bitrate'], '30000000');
});

test('headset default clears every override', () => {
  assert.ok(Object.values(props(preset('stock'))).every(v => v === ''));
});

test('switching presets clears values the new one does not set', () => {
  assert.strictEqual(props(preset('balanced'))['debug.oculus.eyeFovUp'], '');
  assert.strictEqual(props(preset('balanced'))['debug.oculus.refreshRate'], '');
});

test('field of view follows the frame shape', () => {
  const wide = C.fovFor(C.sanitize({ width: 1920, height: 1080, pullback: 40 }));
  const tall = C.fovFor(C.sanitize({ width: 1080, height: 1920, pullback: 40 }));
  assert.ok(wide.outward > wide.up);
  assert.ok(tall.up > tall.outward);
  assert.strictEqual(C.fovFor(C.sanitize({ pullback: 0 })), null);
});

test('stored data is clamped', () => {
  const s = C.sanitize({ bitrate: 9999, cpu: 'x', width: 1921, height: 1080, eye: 'both', refresh: 61, pullback: -5 });
  assert.strictEqual(s.bitrate, 100);
  assert.strictEqual(s.cpu, -1);
  assert.strictEqual(s.width, 1922);
  assert.strictEqual(s.eye, 'default');
  assert.strictEqual(s.refresh, 0);
  assert.strictEqual(s.pullback, 0);
  assert.strictEqual(C.sanitize({ width: 1920 }).width, 0);
});

test('custom properties are restricted', () => {
  assert.ok(C.validCustom('debug.oculus.swapInterval', '1'));
  assert.ok(!C.validCustom('debug.oculus.guardian_pause', '1'));
  assert.ok(!C.validCustom('persist.sys.locale', '1'));
  assert.ok(!C.validCustom('debug.oculus.x', "1';reboot;'"));
});

test('3D video is never stabilised', () => {
  assert.strictEqual(C.effectiveStab({ eye: 'stereo', stab: 'high' }), 'off');
});

test('clips are matched to the session that started them', () => {
  const history = [{ startMs: 100000, preset: 'A' }, { startMs: 200000, preset: 'B' }];
  assert.strictEqual(C.sessionFor({ startedMs: 201000 }, history).preset, 'B');
  assert.strictEqual(C.sessionFor({ startedMs: 160000 }, history), null);
});

const clip = { width: 1920, height: 1080, fps: 60, bitrate: 30e6, durationMs: 60000 };
const SAFE_SUFFIX = /^_(stab|edit)-[A-Za-z0-9_\-]{1,48}$/; // the same rule the app enforces

test('export: stabilising alone keeps the source and the _stab name', () => {
  const p = C.exportPlan(clip, { stab: 'low' });
  assert.deepStrictEqual([p.format, p.width, p.height, p.fps, p.startMs, p.endMs], ['h264', 0, 0, 0, 0, 0]);
  assert.strictEqual(p.suffix, '_stab-low');
  assert.strictEqual(p.bitrate, 30e6);
});

test('export: resolution never upscales and shapes crop from the middle', () => {
  assert.strictEqual(C.exportPlan(clip, { res: 2160 }).width, 0);
  const small = C.exportPlan(clip, { res: 720 });
  assert.deepStrictEqual([small.width, small.height], [1280, 720]);
  const tall = C.exportPlan(clip, { shape: '9:16' });
  assert.deepStrictEqual([tall.width, tall.height], [608, 1080]);
  const square = C.exportPlan(clip, { shape: '1:1', res: 720 });
  assert.deepStrictEqual([square.width, square.height], [720, 720]);
});

test('export: GIF is small, silent, slow and capped in length', () => {
  const p = C.exportPlan(clip, { format: 'gif', fps: 60, stab: 'off' }, { start: 5, end: 60 });
  assert.deepStrictEqual([p.width, p.height, p.fps, p.audio, p.bitrate], [640, 360, 15, false, 0]);
  assert.deepStrictEqual([p.startMs, p.endMs], [5000, 25000]);
});

test('export: trim, frame rate and H.265 change the request', () => {
  const p = C.exportPlan(clip, { format: 'hevc', fps: 30, audio: false }, { start: 10, end: 20 });
  assert.deepStrictEqual([p.fps, p.audio, p.startMs, p.endMs, p.seconds], [30, false, 10000, 20000, 10]);
  assert.ok(p.bitrate < 30e6 * 0.65 && p.bitrate > 1.5e6);
  assert.strictEqual(C.exportPlan(clip, { fps: 60 }).fps, 0);
});

test('export: every preset gives a safe file name, and bad stored options are dropped', () => {
  for (const preset of C.EXPORT_PRESETS) {
    assert.deepStrictEqual(C.sanitizeExport(preset.options), Object.assign({}, preset.options), preset.id);
    for (const stab of C.STAB_LEVELS) {
      assert.match(C.exportPlan(clip, Object.assign({}, preset.options, { stab }), { start: 1, end: 9 }).suffix, SAFE_SUFFIX);
    }
  }
  assert.deepStrictEqual(C.sanitizeExport({ format: 'exe', res: 17, mbps: 'x', stab: 'max' }), Object.assign({}, C.EXPORT_DEFAULTS));
});

test('force upright writes the always-up switch and nothing else for roll', () => {
  const p = props(C.sanitize({ horizon: 'upright' }));
  assert.strictEqual(p['debug.oculus.capture.always_up'], '1');
  assert.strictEqual(p['debug.oculus.capture.roll_angle_stabil_params'], '');
  const light = props(C.sanitize({ horizon: 'light' }));
  assert.strictEqual(light['debug.oculus.capture.always_up'], '');
  assert.strictEqual(light['debug.oculus.capture.roll_angle_stabil_params'], '10,0');
});

test('live stabilisation levels are the camera app values, four numbers each', () => {
  assert.strictEqual(props(C.sanitize({ liveStab: 'low' }))['debug.oculus.capture.rotation_3_dof_stabil_params'], '50,3,3,6');
  for (const v of Object.values(C.LIVE_STAB)) if (v) assert.strictEqual(v.split(',').map(Number).filter(Number.isFinite).length, 4);
  assert.strictEqual(props(C.sanitize({}))['debug.oculus.capture.rotation_3_dof_stabil_params'], '');
});

test('camera distance goes well past the old limit and stays within the field of view range', () => {
  assert.strictEqual(C.sanitize({ pullback: 999 }).pullback, C.MAX_PULLBACK);
  const far = C.fovFor(C.sanitize({ width: 1920, height: 1080, pullback: C.MAX_PULLBACK }));
  assert.strictEqual(far.outward, 80);
  assert.ok(far.outward > C.fovFor(C.sanitize({ width: 1920, height: 1080, pullback: 100 })).outward);
  for (const v of Object.values(far)) assert.ok(v >= C.FOV_MIN && v <= C.FOV_MAX);
});

test('aim tilts the view up or down without changing its width', () => {
  const level = C.fovFor(C.sanitize({ width: 1920, height: 1080, pullback: 40 }));
  const up = C.fovFor(C.sanitize({ width: 1920, height: 1080, pullback: 40, tilt: 10 }));
  assert.strictEqual(up.up, level.up + 10);
  assert.strictEqual(up.down, level.down - 10);
  assert.strictEqual(up.outward, level.outward);
  assert.ok(C.fovFor(C.sanitize({ tilt: -10 })).down > C.fovFor(C.sanitize({ tilt: -10 })).up);
});

test('custom property values allow number lists but not shell text', () => {
  assert.ok(C.validCustom('debug.oculus.capture.x', '1,2.5,-3'));
  for (const bad of ['1;reboot', 'a b', '$(x)', "'", '`x`', 'a|b']) assert.ok(!C.validCustom('debug.oculus.capture.x', bad), bad);
});

/* Loads an edition's interface file the way the page does, with just enough of a stand-in. */
function edition(name, prefs) {
  const window = {};
  new Function('window', require('node:fs').readFileSync(`${__dirname}/../app/src/${name}/assets/ui/edition.js`, 'utf8'))(window);
  return window.Edition({ S: { prefs }, R: {}, esc: String, seg: () => '', card: () => '' });
}

test('the free edition takes one shot, whatever was saved by Pro', () => {
  const free = edition('free', { burst: 100, interval: 5 });
  assert.strictEqual(free.pro, false);
  assert.deepStrictEqual(free.shotPlan(), { count: 1, interval: 0 });
  for (const name of Object.keys(free.actions)) assert.ok(!['grabFrame', 'exportAll', 'theme'].includes(name));
});

/* The Pro edition's sources are not in the public repository. */
const proSkip = require('node:fs').existsSync(`${__dirname}/../app/src/pro`) ? false : 'Pro sources are not here';

test('Pro plans a single shot or a timed series', { skip: proSkip }, () => {
  assert.deepStrictEqual(edition('pro', { burst: 1, interval: 5 }).shotPlan(), { count: 1, interval: 0 });
  assert.deepStrictEqual(edition('pro', { burst: 10, interval: 30 }).shotPlan(), { count: 10, interval: 30 });
});

test('the Home advert for Pro can be closed', () => {
  assert.notStrictEqual(edition('free', {}).homeNote(), '');
  assert.strictEqual(edition('free', { hidePro: true }).homeNote(), '');
});

test('Pro never shows the advert', { skip: proSkip }, () => {
  assert.strictEqual(edition('pro', {}).homeNote(), '');
});
