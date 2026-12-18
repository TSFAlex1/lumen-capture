/* Pure logic: settings model, presets, and the mapping to headset system properties.
   No DOM access here so it can be unit tested with Node. */
(function (root) {
  'use strict';

  const DEFAULTS = Object.freeze({
    width: 0, height: 0,        // 0 = leave the headset default
    fps: 0, fullRate: 'auto', bitrate: 0, eye: 'default',
    pullback: 0, fovCustom: false, fovUp: 38, fovDown: 39, fovIn: 50, fovOut: 50,
    tilt: 0,                    // degrees the recorded view aims above (+) or below (-) straight ahead
    stab: 'off',                // smoothing Lumen applies after recording
    liveStab: 'default',        // the camera app's own smoothing, applied while recording
    horizon: 'off',             // roll correction while recording
    timestamp: false,
    refresh: 0, cpu: -1, gpu: -1, texScale: 0, foveation: -1, dynFov: 'default'
  });

  // Quest 3 / 3S default eye buffer, from Meta's system property documentation.
  const EYE_BUFFER = { width: 1680, height: 1760 };

  const RESOLUTIONS = [
    { id: 'def', label: 'Headset default', w: 0, h: 0 },
    { id: '720', label: '720p', w: 1280, h: 720 },
    { id: '1080', label: '1080p', w: 1920, h: 1080 },
    { id: '1440', label: '1440p', w: 2560, h: 1440 },
    { id: '2160', label: '4K', w: 3840, h: 2160 },
    { id: 'v1080', label: 'Vertical 1080', w: 1080, h: 1920 },
    { id: 'sq', label: 'Square 1440', w: 1440, h: 1440 },
    { id: 'sbs', label: '3D side by side', w: 3840, h: 1920 }
  ];

  const STAB_LEVELS = ['off', 'low', 'medium', 'high'];

  /* Values read out of the Quest camera app. The three live levels are its own Low, Medium and High.
     Full sideways levelling is the value it uses for its always-up switch: correct any roll, up to 180 degrees. */
  const LIVE_STAB = Object.freeze({ default: '', low: '50,3,3,6', medium: '15,2,4,10', high: '6,1.5,6,17.5' });
  const HORIZON = Object.freeze({ off: '', light: '10,0', strong: '30,0', upright: '' });
  const MAX_PULLBACK = 250, MAX_TILT = 25, FOV_MIN = 20, FOV_MAX = 80;

  function preset(id, name, tagline, icon, hue, tags, s) {
    return Object.freeze({ id, name, tagline, icon, hue, tags, settings: Object.freeze(Object.assign({}, DEFAULTS, s)) });
  }

  const PRESETS = Object.freeze([
    preset('balanced', 'Balanced', 'Sharp 1080p that most games can handle', 'scale', 232, ['Everyday'],
      { width: 1920, height: 1080, fps: 36, bitrate: 20, stab: 'low' }),
    preset('performance', 'Performance', 'Lightest load, keeps gameplay smooth', 'bolt', 150, ['Low load'],
      { width: 1280, height: 720, fps: 30, bitrate: 10, refresh: 72, texScale: 90, foveation: 3 }),
    preset('quality', 'Quality', '1440p60 with a high bitrate', 'gem', 275, ['Demanding'],
      { width: 2560, height: 1440, fps: 60, bitrate: 40, stab: 'low', texScale: 115, foveation: 1 }),
    preset('beatsaber', 'Beat Saber', 'Low stabilisation, camera pulled back a little', 'sabers', 345, ['Rhythm', '60 fps'],
      { width: 1920, height: 1080, fps: 60, bitrate: 30, refresh: 90, stab: 'low', pullback: 40 }),
    preset('cinematic', 'Cinematic', '24 fps film look with strong smoothing', 'film', 30, ['Trailers'],
      { width: 2560, height: 1440, fps: 24, bitrate: 50, stab: 'high', pullback: 20 }),
    preset('vertical', 'Shorts & Reels', 'Vertical 1080×1920 for phones', 'phone', 320, ['Social'],
      { width: 1080, height: 1920, fps: 60, bitrate: 30, stab: 'medium', pullback: 20 }),
    preset('uhd', '4K Showcase', 'Maximum detail. Check the file afterwards', 'uhd', 200, ['Experimental'],
      { width: 3840, height: 2160, fps: 30, bitrate: 60, stab: 'low' }),
    preset('smooth', 'Smooth 120', '120 Hz display with 60 fps capture', 'wave', 180, ['Fast action'],
      { width: 1920, height: 1080, fps: 60, bitrate: 40, refresh: 120, stab: 'low' }),
    preset('mixed', 'Mixed Reality', 'Tuned for passthrough games', 'eye', 165, ['Passthrough'],
      { width: 1920, height: 1080, fps: 36, bitrate: 25, refresh: 72, stab: 'low' }),
    preset('stereo', '3D Stereo', 'Side-by-side depth video for headsets', 'cube', 255, ['3D'],
      { width: 3840, height: 1920, fps: 36, bitrate: 50, eye: 'stereo' }),
    preset('square', 'Square Post', '1440×1440 for feeds', 'square', 45, ['Social'],
      { width: 1440, height: 1440, fps: 30, bitrate: 20, stab: 'low' }),
    preset('marathon', 'Long Session', 'Small files for hours of footage', 'clock', 110, ['Storage saver'],
      { width: 1280, height: 720, fps: 30, bitrate: 6 }),
    preset('upright', 'Side Level', 'No sideways tilt, however far you tip your head left or right', 'level', 190, ['Side tilt'],
      { width: 1920, height: 1080, fps: 36, bitrate: 25, horizon: 'upright', liveStab: 'medium' }),
    preset('wide', 'Ultra Wide', 'Camera far back to fit your whole swing', 'wide', 290, ['Very far back'],
      { width: 1920, height: 1080, fps: 60, bitrate: 40, stab: 'low', pullback: 150 }),
    preset('stock', 'Headset Default', 'Clears every override', 'reset', 220, ['Reset'], {})
  ]);

  const PROP = 'debug.oculus.';
  const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
  const num = (v, lo, hi, fallback) => (Number.isFinite(+v) && v !== '' && v !== null) ? clamp(Math.round(+v), lo, hi) : fallback;

  /* Rebuild a settings object from untrusted or outdated stored data. */
  function sanitize(raw) {
    const r = Object.assign({}, DEFAULTS, raw || {});
    const oneOf = (v, list, d) => list.includes(v) ? v : d;
    const size = v => (+v > 0 ? clamp(Math.round(+v / 2) * 2, 256, 4096) : 0);
    const out = {
      width: size(r.width), height: size(r.height),
      fps: num(r.fps, 0, 120, 0),
      fullRate: oneOf(r.fullRate, ['auto', 'on', 'off'], 'auto'),
      bitrate: num(r.bitrate, 0, 100, 0),
      eye: oneOf(r.eye, ['default', 'left', 'right', 'stereo'], 'default'),
      pullback: num(r.pullback, 0, MAX_PULLBACK, 0),
      fovCustom: r.fovCustom === true,
      fovUp: num(r.fovUp, FOV_MIN, FOV_MAX, 38), fovDown: num(r.fovDown, FOV_MIN, FOV_MAX, 39),
      fovIn: num(r.fovIn, FOV_MIN, FOV_MAX, 50), fovOut: num(r.fovOut, FOV_MIN, FOV_MAX, 50),
      tilt: num(r.tilt, -MAX_TILT, MAX_TILT, 0),
      stab: oneOf(r.stab, STAB_LEVELS, 'off'),
      liveStab: oneOf(r.liveStab, Object.keys(LIVE_STAB), 'default'),
      horizon: oneOf(r.horizon, Object.keys(HORIZON), 'off'),
      timestamp: r.timestamp === true,
      refresh: oneOf(+r.refresh, [0, 72, 80, 90, 120], 0),
      cpu: num(r.cpu, -1, 5, -1), gpu: num(r.gpu, -1, 5, -1),
      texScale: +r.texScale > 0 ? num(r.texScale, 60, 150, 0) : 0,
      foveation: num(r.foveation, -1, 4, -1),
      dynFov: oneOf(r.dynFov, ['default', 'on', 'off'], 'default')
    };
    if (!out.width || !out.height) out.width = out.height = 0;
    return out;
  }

  /* Eye field of view in degrees, or null to leave the headset default.
     Widening it fits more of the scene into the frame, which reads as the camera sitting further back. */
  function fovFor(s) {
    if (s.fovCustom) return { up: s.fovUp, down: s.fovDown, inward: s.fovIn, outward: s.fovOut };
    if (!s.pullback && !s.tilt) return null;
    const long = 50 + s.pullback * 0.12;
    let w = s.width || 1024;
    const h = s.height || 1024;
    if (s.eye === 'stereo') w /= 2;
    const rad = d => d * Math.PI / 180, deg = r => r * 180 / Math.PI;
    const other = ratio => Math.round(deg(Math.atan(Math.tan(rad(long)) * ratio)));
    const horizontal = w >= h ? Math.round(long) : other(w / h);
    const vertical = w >= h ? other(h / w) : Math.round(long);
    const edge = v => clamp(v, FOV_MIN, FOV_MAX);
    return { up: edge(vertical + (s.tilt || 0)), down: edge(vertical - (s.tilt || 0)), inward: horizontal, outward: horizontal };
  }

  function fullRateValue(s) {
    if (s.fullRate === 'on') return '1';
    if (s.fullRate === 'off') return '0';
    if (!s.fps) return '';
    return s.fps > (s.refresh || 72) / 2 ? '1' : '0';
  }

  /* Every property the app manages, in a fixed order. An empty value clears the override,
     so switching presets never leaves stale values behind. */
  function toProps(settings) {
    const s = sanitize(settings);
    const fov = fovFor(s);
    const opt = (cond, v) => cond ? String(v) : '';
    const eye = { default: '', left: '0', right: '1', stereo: '2' }[s.eye];
    const scaled = base => String(Math.round(base * s.texScale / 100 / 16) * 16);
    return [
      ['capture.width', opt(s.width, s.width)],
      ['capture.height', opt(s.height, s.height)],
      ['capture.fps', opt(s.fps, s.fps)],
      ['capture.bitrate', opt(s.bitrate, s.bitrate * 1000000)],
      ['fullRateCapture', fullRateValue(s)],
      ['screenCaptureEye', eye],
      ['eyeFovUp', opt(fov, fov && fov.up)],
      ['eyeFovDown', opt(fov, fov && fov.down)],
      ['eyeFovInward', opt(fov, fov && fov.inward)],
      ['eyeFovOutward', opt(fov, fov && fov.outward)],
      ['capture.always_up', s.horizon === 'upright' ? '1' : ''],
      ['capture.roll_angle_stabil_params', HORIZON[s.horizon]],
      ['capture.rotation_3_dof_stabil_params', LIVE_STAB[s.liveStab]],
      ['capture.timestampoverlay', opt(s.timestamp, 1)],
      ['refreshRate', opt(s.refresh, s.refresh)],
      ['cpuLevel', opt(s.cpu >= 0, s.cpu)],
      ['gpuLevel', opt(s.gpu >= 0, s.gpu)],
      ['textureWidth', s.texScale ? scaled(EYE_BUFFER.width) : ''],
      ['textureHeight', s.texScale ? scaled(EYE_BUFFER.height) : ''],
      ['foveation.level', opt(s.foveation >= 0, s.foveation)],
      ['foveation.dynamic', { default: '', on: '1', off: '0' }[s.dynFov]]
    ].map(([k, v]) => [PROP + k, v]);
  }

  /* Stereo frames hold two views, so post stabilisation would shear them apart. */
  function effectiveStab(s) { return s.eye === 'stereo' ? 'off' : s.stab; }

  function mbPerMinute(s) { return Math.round((s.bitrate || 5) * 60 / 8); }

  function minutesLeft(s, freeBytes) {
    if (!(freeBytes > 0)) return 0;
    return Math.floor(freeBytes / (mbPerMinute(s) * 1e6));
  }

  /* Rough relative cost, 0..100, used only for the load meter. */
  function loadScore(s) {
    const pixels = (s.width || 1024) * (s.height || 1024);
    let score = pixels * (s.fps || 36) / (3840 * 2160 * 60) * 55;
    score += (s.bitrate || 5) / 100 * 10;
    score += ((s.texScale || 100) - 60) / 90 * 20;
    score += ((s.refresh || 72) - 72) / 48 * 10;
    score += s.foveation >= 0 ? (4 - s.foveation) * 1.25 : 2.5;
    return clamp(Math.round(score), 4, 100);
  }

  function sameSettings(a, b) {
    const x = sanitize(a), y = sanitize(b);
    return Object.keys(DEFAULTS).every(k => x[k] === y[k]);
  }

  const PROP_NAME = /^debug\.oculus\.[A-Za-z0-9_.]{1,64}$/;
  const PROP_VALUE = /^[A-Za-z0-9_.,\-]{0,64}$/;
  const BLOCKED = ['debug.oculus.guardian_pause'];
  function validCustom(name, value) {
    return PROP_NAME.test(name) && PROP_VALUE.test(value) && !BLOCKED.includes(name);
  }

  /* Match a clip to the recording session that produced it, by start time. */
  function sessionFor(clip, history) {
    let best = null;
    for (const h of history || []) {
      const delta = clip.startedMs - h.startMs;
      if (delta >= -5000 && delta <= 20000 && (!best || Math.abs(delta) < Math.abs(clip.startedMs - best.startMs))) best = h;
    }
    return best;
  }

  /* ---------- export ---------- */
  const FORMATS = [['h264', 'MP4 H.264'], ['hevc', 'MP4 H.265'], ['gif', 'GIF'], ['m4a', 'Sound only']];
  const SHAPES = [['source', 'Original'], ['16:9', '16:9'], ['9:16', '9:16'], ['1:1', 'Square']];
  const EXPORT_DEFAULTS = Object.freeze({ format: 'h264', res: 0, shape: 'source', fps: 0, mbps: 0, audio: true, stab: 'off' });
  const EXPORT_PRESETS = Object.freeze([
    ['share', 'Share', { res: 1080, mbps: 16 }],
    ['small', 'Small file', { format: 'hevc', res: 720, fps: 30, mbps: 6 }],
    ['archive', 'Archive', { format: 'hevc' }],
    ['shorts', 'Shorts', { res: 1080, shape: '9:16', mbps: 20 }],
    ['gif', 'GIF', { format: 'gif', res: 360, fps: 12 }],
    ['sound', 'Sound only', { format: 'm4a' }]
  ].map(([id, name, o]) => Object.freeze({ id, name, options: Object.freeze(Object.assign({}, EXPORT_DEFAULTS, o)) })));

  function sanitizeExport(raw) {
    const r = Object.assign({}, EXPORT_DEFAULTS, raw || {});
    const oneOf = (v, list, d) => list.includes(v) ? v : d;
    return {
      format: oneOf(r.format, FORMATS.map(f => f[0]), 'h264'),
      res: oneOf(+r.res, [0, 360, 480, 720, 1080, 1440, 2160], 0),
      shape: oneOf(r.shape, SHAPES.map(f => f[0]), 'source'),
      fps: oneOf(+r.fps, [0, 10, 12, 15, 24, 30, 36, 60], 0),
      mbps: num(r.mbps, 0, 100, 0),
      audio: r.audio !== false,
      stab: oneOf(r.stab, STAB_LEVELS, 'off')
    };
  }

  const GIF_MAX_SECONDS = 20;

  /* Turns the chosen options into exactly what the encoder is asked for, plus a size estimate.
     A zero width, height, fps or bitrate means "as the source". Times are in milliseconds. */
  function exportPlan(clip, raw, trim) {
    const o = sanitizeExport(raw);
    const gif = o.format === 'gif', sound = o.format === 'm4a';
    const total = Math.max(0, clip.durationMs / 1000);
    const start = clamp(trim && +trim.start || 0, 0, Math.max(0, total - 0.5));
    let end = trim && +trim.end > 0 ? clamp(+trim.end, start + 0.5, total) : total;
    if (gif) end = Math.min(end, start + GIF_MAX_SECONDS);
    const seconds = Math.max(0, end - start);

    const srcW = clip.width || 1920, srcH = clip.height || 1080;
    const ratio = { source: srcW / srcH, '16:9': 16 / 9, '9:16': 9 / 16, '1:1': 1 }[o.shape];
    const cropW = srcW / srcH > ratio ? srcH * ratio : srcW;
    const cropH = srcW / srcH > ratio ? srcH : srcW / ratio;
    const short = Math.min(cropW, cropH);
    // A full-size GIF would be enormous, so "original" means 360p for that format.
    const target = gif ? Math.min(o.res || 360, 720, short) : Math.min(o.res || short, short);
    const even = v => Math.max(64, Math.round(v * target / short / 2) * 2);
    const width = even(cropW), height = even(cropH);
    const resized = width !== srcW || height !== srcH;

    const srcFps = clip.fps || 30;
    const fps = gif ? Math.min(o.fps || 12, 15) : (o.fps && o.fps < srcFps ? o.fps : 0);

    let bitrate = 0;
    if (!gif && !sound) {
      const scaled = (clip.bitrate || 20e6) * Math.pow(width * height / (srcW * srcH), 0.75)
        * Math.pow((fps || srcFps) / srcFps, 0.6) * (o.format === 'hevc' ? 0.65 : 1);
      bitrate = o.mbps ? o.mbps * 1e6 : Math.round(clamp(scaled, 1.5e6, 100e6));
    }
    const audio = sound || (!gif && o.audio);
    const stab = sound ? 'off' : o.stab;
    const estBytes = gif ? width * height * fps * seconds * 0.45
      : ((bitrate + (audio ? 192000 : 0)) * seconds) / 8;

    const cut = start > 0 || end < total - 0.05;
    const plain = o.format === 'h264' && !resized && !fps && !o.mbps && audio && !cut;
    const suffix = plain && stab !== 'off' ? `_stab-${stab}`
      : '_edit-' + [o.format, sound ? '' : `${Math.min(width, height)}p`, stab === 'off' ? '' : stab, cut ? 'cut' : '']
        .filter(Boolean).join('-');

    return {
      format: o.format, width: resized ? width : 0, height: resized ? height : 0, fps, bitrate, audio, stab,
      startMs: Math.round(start * 1000), endMs: cut ? Math.round(end * 1000) : 0, suffix,
      outWidth: width, outHeight: height, seconds, estBytes: Math.round(estBytes)
    };
  }

  const Core = {
    DEFAULTS, PRESETS, RESOLUTIONS, STAB_LEVELS, EYE_BUFFER, LIVE_STAB, HORIZON, MAX_PULLBACK, MAX_TILT, FOV_MIN, FOV_MAX,
    sanitize, fovFor, toProps, effectiveStab, mbPerMinute, minutesLeft, loadScore,
    sameSettings, validCustom, sessionFor, fullRateValue,
    FORMATS, SHAPES, EXPORT_DEFAULTS, EXPORT_PRESETS, GIF_MAX_SECONDS, sanitizeExport, exportPlan
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = Core;
  else root.Core = Core;
})(this);
