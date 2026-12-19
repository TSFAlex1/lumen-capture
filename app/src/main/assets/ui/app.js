/* Interface for Lumen Capture. All headset access goes through window.LumenNative. */
(function () {
  'use strict';
  const C = window.Core;
  const $ = id => document.getElementById(id);
  const esc = v => String(v).replace(/[&<>"']/g, ch => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch]));

  /* ---------- icons ---------- */
  const PATHS = {
    home: 'M3 11l9-7 9 7M5 10v10h5v-6h4v6h5V10',
    grid: 'M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z',
    video: 'M3 6h12v12H3zM15 10l6-3v10l-6-3',
    camera: 'M4 8h3l2-3h6l2 3h3v11H4zM12 17a3.5 3.5 0 100-7 3.5 3.5 0 000 7z',
    gauge: 'M4 18a9 9 0 1116 0M12 14l4-5M12 15.5a1.5 1.5 0 100-3 1.5 1.5 0 000 3z',
    library: 'M4 5h16v14H4zM10 9l5 3-5 3z',
    link: 'M10 14a4 4 0 005.7 0l3-3a4 4 0 00-5.7-5.7l-1 1M14 10a4 4 0 00-5.7 0l-3 3A4 4 0 0011 18.7l1-1',
    code: 'M8 7l-5 5 5 5M16 7l5 5-5 5M14 4l-4 16',
    bolt: 'M13 2L4 14h7l-1 8 9-12h-7z',
    scale: 'M12 4v16M6 20h12M5 8h14M5 8l-3 6h6zM19 8l-3 6h6z',
    gem: 'M6 3h12l4 6-10 12L2 9zM2 9h20M9 9l3 12 3-12-3-6z',
    sabers: 'M4 4l12 12M13 19l6-6M17 17l3 3M20 4L8 16M11 19l-6-6M7 17l-3 3',
    film: 'M4 4h16v16H4zM8 4v16M16 4v16M4 9h4M4 15h4M16 9h4M16 15h4',
    phone: 'M7 3h10v18H7zM10.5 18h3',
    uhd: 'M3 5h18v14H3zM10 16V8l-4 5.5h5.500M14 8v8M18 8l-4 4 4 4',
    wave: 'M2 12c2.5-7 5-7 7.500 0s5 7 7.500 0c1.700-4.700 3.400-5.800 5-3.500',
    eye: 'M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 15a3 3 0 100-6 3 3 0 000 6z',
    cube: 'M12 2l9 5v10l-9 5-9-5V7zM3 7l9 5 9-5M12 12v10',
    square: 'M4 4h16v16H4zM8 15l3-3 2 2 3-4',
    clock: 'M12 21a9 9 0 100-18 9 9 0 000 18zM12 7v5l4 2',
    reset: 'M4 12a8 8 0 108-8H7M10 1L7 4l3 3',
    star: 'M12 3l2.700 5.800 6.300.700-4.700 4.300 1.300 6.200-5.600-3.200-5.600 3.200 1.300-6.200L3 9.500l6.300-.700z',
    plus: 'M12 5v14M5 12h14',
    check: 'M4 12l5 5L20 6',
    alert: 'M12 3l10 18H2zM12 10v5M12 18v.5',
    disk: 'M4 7c0-2 3.600-3 8-3s8 1 8 3-3.600 3-8 3-8-1-8-3zM4 7v10c0 2 3.600 3 8 3s8-1 8-3V7M4 12c0 2 3.600 3 8 3s8-1 8-3',
    mic: 'M12 3a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5 11a7 7 0 0 0 14 0M12 18v3',
    micOff: 'M4 4l16 16M9 9v3a3 3 0 0 0 5 2.2M15 10V6a3 3 0 0 0-5.7-1.3M5 11a7 7 0 0 0 11 5.7M19 11a7 7 0 0 1-.4 2.3M12 18v3',
    level: 'M3 12h18M12 3v4M12 17v4M8 9h8v6H8z',
    wide: 'M3 7l5 5-5 5M21 7l-5 5 5 5M9 12h6',
    shot: 'M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M12 15a3 3 0 100-6 3 3 0 000 6z',
    play: 'M8 5l11 7-11 7z',
    image: 'M4 5h16v14H4zM4 16l5-5 4 4 3-3 4 4M15.5 9.5h.01'
  };
  const icon = (name, size = 22) =>
    `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${PATHS[name] || PATHS.star}"/></svg>`;

  /* ---------- native bridge ---------- */
  const native = window.LumenNative;
  const pending = new Map();
  let nextCall = 1;

  window.__lumenResolve = (id, ok, value) => {
    const p = pending.get(id);
    if (!p) return;
    pending.delete(id);
    ok ? p.resolve(value) : p.reject(new Error(value));
  };

  function call(method, args = {}) {
    if (!native) return preview(method, args);
    return new Promise((resolve, reject) => {
      const id = nextCall++;
      pending.set(id, { resolve, reject });
      native.call(id, method, JSON.stringify(args));
    });
  }

  /* Stand-in used when the page is opened in a desktop browser. Nothing here touches a headset. */
  let previewConnected = false, previewRec = null;
  const previewClips = () => [
    { id: '1', name: 'com.beatgames.beatsaber-20261218-103957-0.mp4', durationMs: 84000, size: 318e6, width: 1920, height: 1080, fps: 60, bitrate: 30.2e6, startedMs: Date.now() - 36e5 },
    { id: '2', name: 'com.example.game-20261217-201502-0.mp4', durationMs: 212000, size: 540e6, width: 2560, height: 1440, fps: 36, bitrate: 20.4e6, startedMs: Date.now() - 864e5 }
  ];
  function preview(method, args) {
    const state = () => ({ connected: previewConnected, transport: 'Preview', mediaAccess: true, photoAccess: true, model: 'Desktop preview', freeBytes: 71.4e9, totalBytes: 128e9 });
    if (method === 'state') return Promise.resolve(state());
    if (method === 'connect') { previewConnected = true; return Promise.resolve(state()); }
    if (method === 'disconnect') { previewConnected = false; return Promise.resolve(state()); }
    if (method === 'pair') { previewConnected = true; return Promise.resolve(state()); }
    if (method === 'apply') return Promise.resolve(args.props.map(([name, want]) => ({ name, want, got: want, ok: true })));
    if (method === 'read') return Promise.resolve(Object.fromEntries(args.names.map(n => [n, ''])));
    if (method === 'library') return Promise.resolve(previewClips());
    if (method === 'photos') return Promise.resolve([]);
    if (method === 'screenshot') return Promise.resolve(args.delay || args.count > 1 ? { scheduled: true, before: 0 } : { saved: true });
    if (method === 'shotStatus') return Promise.resolve({ count: 1 });
    if (method === 'record') {
      const name = 'preview-recording.mp4';
      if (args.action === 'start') {
        previewRec = { startedMs: Date.now() + args.delay * 1000 };
        return Promise.resolve(args.delay ? { recording: false, scheduled: true } : { recording: true, name, startedMs: previewRec.startedMs });
      }
      const was = previewRec;
      if (args.action === 'stop') previewRec = null;
      if (args.action === 'stop') return Promise.resolve(was ? { recording: false, saved: name, size: 42e6 } : { recording: false });
      return Promise.resolve(was && Date.now() >= was.startedMs ? { recording: true, name, startedMs: was.startedMs } : { recording: false });
    }
    return Promise.resolve({});
  }

  /* ---------- state ---------- */
  function loadState() {
    let raw = {};
    try {
      raw = JSON.parse((native ? native.load() : localStorage.getItem('lumen')) || '{}') || {};
    } catch (e) { /* start fresh if the stored state is unreadable */ }
    const presetId = typeof raw.presetId === 'string' ? raw.presetId : 'balanced';
    return {
      presetId,
      settings: C.sanitize(raw.settings || C.PRESETS[0].settings),
      custom: (Array.isArray(raw.custom) ? raw.custom : []).map(p => ({ id: String(p.id), name: String(p.name), settings: C.sanitize(p.settings) })),
      extras: (Array.isArray(raw.extras) ? raw.extras : []).filter(e => C.validCustom(e[0], e[1])),
      prefs: Object.assign({ countdown: 3, duration: 0, applyOnLaunch: false, instant: false, mic: 1,
        shotDelay: 0, burst: 1, interval: 5, theme: 'violet', hidePro: false }, raw.prefs),
      favs: (Array.isArray(raw.favs) ? raw.favs : []).map(String),
      shot: raw.shot || null,
      history: Array.isArray(raw.history) ? raw.history : [],
      exp: C.sanitizeExport(raw.exp),
      recording: raw.recording || null
    };
  }

  const S = loadState();
  const R = { page: 'home', status: { connected: false }, applied: '', results: [], clips: null, thumbs: {}, render: null, busy: false, live: {}, recordBusy: '', visible: true, sheet: null, pair: { code: '', port: '' }, photos: null, photoThumbs: {}, shotBusy: false, favOnly: false };

  function save() {
    const json = JSON.stringify(S);
    native ? native.save(json) : localStorage.setItem('lumen', json);
  }

  const presets = () => C.PRESETS.concat(S.custom.map(p => ({ id: p.id, name: p.name, tagline: 'Your preset', icon: 'star', hue: 205, tags: ['Custom'], settings: p.settings, custom: true })));
  const activePreset = () => presets().find(p => p.id === S.presetId) || C.PRESETS[0];
  const modified = () => !C.sameSettings(S.settings, activePreset().settings);
  const allProps = () => C.toProps(S.settings).concat(S.extras);
  const dirty = () => JSON.stringify(allProps()) !== R.applied;

  /* ---------- labels ---------- */
  function resLabel(s) {
    if (!s.width) return 'Default size';
    const hit = C.RESOLUTIONS.find(r => r.w === s.width && r.h === s.height);
    return hit && hit.id !== 'sbs' && hit.id !== 'sq' && hit.id !== 'v1080' ? hit.label : `${s.width}×${s.height}`;
  }
  const fpsLabel = s => s.fps ? `${s.fps} fps` : 'Default fps';
  const rateLabel = s => s.bitrate ? `${s.bitrate} Mbps` : 'Default rate';
  const stabLabel = v => ({ off: 'Off', low: 'Low', medium: 'Medium', high: 'High' }[v]);
  const pullLabel = s => s.fovCustom ? 'Custom FOV' : !s.pullback ? 'Normal' : s.pullback <= 25 ? 'Slightly back' : s.pullback <= 55 ? 'A little back' : s.pullback <= 80 ? 'Further back' : s.pullback <= 100 ? 'Far back' : s.pullback <= 175 ? 'Very far back' : 'Extreme';
  const horizonLabel = v => ({ off: 'Off', light: 'Light', strong: 'Strong', upright: 'Full' }[v]);
  const liveStabLabel = v => ({ default: 'Headset setting', low: 'Low', medium: 'Medium', high: 'High' }[v]);
  const clockText = sec => `${String(Math.floor(sec / 60)).padStart(2, '0')}:${String(Math.floor(sec % 60)).padStart(2, '0')}`;
  const bytes = n => n >= 1e9 ? `${(n / 1e9).toFixed(1)} GB` : `${Math.max(1, Math.round(n / 1e6))} MB`;

  function specChips(s) {
    const items = [resLabel(s), fpsLabel(s), rateLabel(s), `Stabilise: ${stabLabel(C.effectiveStab(s))}`, `Camera: ${pullLabel(s)}`];
    if (s.horizon !== 'off') items.push(`Side tilt: ${horizonLabel(s.horizon)}`);
    return items.map(t => `<span class="chip-s">${esc(t)}</span>`).join('');
  }

  /* ---------- small components ---------- */
  const badge = kind => ({
    doc: '<span class="badge doc" title="Listed in Meta\'s developer documentation">Meta documented</span>',
    com: '<span class="badge com" title="Found by the community. May not work on every system version">Community</span>',
    app: '<span class="badge app" title="Done by Lumen itself">Lumen</span>'
  }[kind] || '');

  const seg = (key, current, options, action = 'set') =>
    `<div class="seg">${options.map(([v, label]) =>
      `<button data-action="${action}" data-key="${key}" data-value="${esc(v)}" class="${String(current) === String(v) ? 'on' : ''}" aria-pressed="${String(current) === String(v)}">${esc(label)}</button>`).join('')}</div>`;

  const card = (title, sub, kind, body, cls = '') =>
    `<div class="card ${cls}"><h3>${title}${badge(kind)}</h3><div class="sub">${sub}</div>${body}</div>`;

  function slider(key, min, max, step, value, text) {
    const fill = (value - min) / (max - min) * 100;
    return `<div class="value" id="v-${key}">${text}</div><input type="range" data-key="${key}" min="${min}" max="${max}" step="${step}" value="${value}" style="--fill:${fill}%" aria-label="${key}">`;
  }

  const sliderText = {
    bitrate: v => v ? `${v}<small>Mbps · about ${Math.round(v * 60 / 8)} MB a minute</small>` : 'Default',
    pullback: v => v ? `${v}<small>% · ${esc(pullLabel({ pullback: v }))}</small>` : 'Normal<small>headset default view</small>',
    tilt: v => v ? `${Math.abs(v)}°<small>aimed ${v > 0 ? 'higher' : 'lower'}</small>` : 'Level<small>straight ahead</small>',
    texScale: v => v > 60 ? `${v}%<small>${Math.round(C.EYE_BUFFER.width * v / 100 / 16) * 16} × ${Math.round(C.EYE_BUFFER.height * v / 100 / 16) * 16} per eye</small>` : 'Default<small>set by each game</small>',
    fovUp: v => `${v}°<small>up</small>`, fovDown: v => `${v}°<small>down</small>`,
    fovIn: v => `${v}°<small>inner</small>`, fovOut: v => `${v}°<small>outer</small>`
  };

  /* ---------- diagrams ---------- */
  function cameraViz(s) {
    const p = s.fovCustom ? 0 : s.pullback;
    const fov = C.fovFor(s);
    const half = fov ? (fov.inward + fov.outward) / 2 : 46;
    const camY = 196 + p * 0.26;
    const reach = camY - 30;
    const spread = Math.min(178, Math.tan(half * Math.PI / 180) * reach * 0.72);
    return `<svg class="viz" viewBox="0 0 400 280" role="img" aria-label="Top view of what the recording sees">
      <path d="M200 ${camY} L${200 - spread} 30 L${200 + spread} 30 Z" fill="rgba(63,216,255,.10)" stroke="#3fd8ff" stroke-width="1.5"/>
      <rect x="152" y="52" width="30" height="30" rx="6" fill="#ff4766" transform="rotate(-8 167 67)"/>
      <rect x="220" y="84" width="30" height="30" rx="6" fill="#3d7bff" transform="rotate(10 235 99)"/>
      <path d="M186 176 L118 96" stroke="#ff4766" stroke-width="6" stroke-linecap="round"/>
      <path d="M214 176 L284 104" stroke="#3d7bff" stroke-width="6" stroke-linecap="round"/>
      <circle cx="200" cy="190" r="17" fill="#2a3050" stroke="#8b7bff" stroke-width="2"/>
      <circle cx="200" cy="${camY}" r="7" fill="#fff"/>
      <text x="14" y="22">What the recording sees</text>
      <text x="14" y="268">● you</text>
      <text x="386" y="268" text-anchor="end">white dot: how the view feels</text>
    </svg>`;
  }

  /* ---------- pages ---------- */
  const PAGES = {
    home: { label: 'Home', icon: 'home', sub: 'Press record, then jump into your game' },
    presets: { label: 'Presets', icon: 'grid', sub: 'One press sets everything' },
    video: { label: 'Video', icon: 'video', sub: 'Size, frame rate and quality of the file' },
    camera: { label: 'Camera', icon: 'camera', sub: 'How far back the view sits and how steady it is' },
    performance: { label: 'Performance', icon: 'gauge', sub: 'Balance sharpness, smoothness, heat and battery' },
    shots: { label: 'Screenshots', icon: 'image', sub: 'Take a picture of what you see' },
    library: { label: 'Library', icon: 'library', sub: 'Your recordings, checked and stabilised' },
    setup: { label: 'Setup', icon: 'link', sub: 'Connect Lumen to the headset' },
    advanced: { label: 'Advanced', icon: 'code', sub: 'Exactly what gets written to the headset' }
  };

  const view = {};

  view.home = () => {
    const p = activePreset(), s = S.settings, rec = S.recording;
    const left = C.minutesLeft(s, R.status.freeBytes);
    const load = C.loadScore(s);
    const banner = R.status.connected ? '' : `<div class="card banner">${icon('alert', 30)}<div><b>Not connected to the headset yet</b><span>Settings are saved, but can't be applied until Lumen is connected.</span></div><button class="btn small" data-action="page" data-value="setup">Set up</button><button class="btn small primary" data-action="connect">Connect</button></div>`;
    const quick = ['balanced', 'performance', 'quality', 'beatsaber', 'cinematic', 'vertical']
      .map(id => presets().find(x => x.id === id))
      .map(x => `<button class="tile ${x.id === S.presetId ? 'on' : ''}" style="--h:${x.hue}" data-action="preset" data-value="${x.id}">${icon(x.icon, 26)}${esc(x.name)}</button>`).join('');
    return `${banner}
      <div class="hero">
        <div class="hero-art" style="--h:${p.hue}">
          <div class="big-icon">${icon(p.icon, 210)}</div>
          <div class="eyebrow">Active preset${modified() ? ' · edited' : ''}</div>
          <h2>${esc(p.name)}</h2><p>${esc(p.tagline)}</p>
          <div class="row">${specChips(s)}</div>
        </div>
        <div class="card record-card">
          <button class="shutter ${rec ? 'live' : ''}" data-action="record" aria-label="${rec ? 'Stop recording' : 'Start recording'}"><i></i></button>
          <div class="clock" id="clock">${R.recordBusy || (rec ? '' : 'Ready')}</div>
          <div class="hint">${S.prefs.mic ? 'Records what you see, with game sound and your microphone' : 'Records what you see, with game sound only. Your voice is left out'}</div>
          <div class="options">
            <span>Microphone</span>${seg('mic', S.prefs.mic, [[1, 'On'], [0, 'Off']], 'pref')}
            <span>Live stabilise</span>${seg('liveStab', s.liveStab, Object.keys(C.LIVE_STAB).map(v => [v, v === 'default' ? 'Default' : liveStabLabel(v)]))}
            <span>Countdown</span>${seg('countdown', S.prefs.countdown, [[0, 'None'], [3, '3 s'], [5, '5 s'], [10, '10 s']], 'pref')}
            <span>Stop after</span>${seg('duration', S.prefs.duration, [[0, 'Never'], [60, '1 m'], [300, '5 m'], [900, '15 m']], 'pref')}
          </div>
        </div>
      </div>
      ${latestClip()}
      <div class="section-title"><h2>Quick presets</h2><button class="link" data-action="page" data-value="presets">See all</button></div>
      <div class="quick">${quick}</div>
      ${edition.homeNote()}
      <div class="section-title"><h2>At these settings</h2></div>
      <div class="grid cols-3">
        <div class="card stat"><span class="eyebrow">File size</span><span class="value">${C.mbPerMinute(s)}<small>MB a minute${s.bitrate ? '' : ' (estimate)'}</small></span></div>
        <div class="card stat"><span class="eyebrow">Room for</span><span class="value">${left >= 120 ? (left / 60).toFixed(1) + '<small>hours of footage</small>' : left + '<small>minutes of footage</small>'}</span></div>
        <div class="card stat"><span class="eyebrow">Headset load (rough guide)</span><div class="meter" style="--full:100%"><i style="width:${load}%;--full:${10000 / load}%"></i></div><div class="note">${load < 35 ? 'Light' : load < 65 ? 'Moderate' : 'Heavy. Watch for dropped frames'}</div></div>
      </div>`;
  };

  function latestClip() {
    const c = R.clips && R.clips[0];
    if (!c) return '';
    const thumb = R.thumbs[c.id];
    return `<div class="card latest">
      <button class="thumb" data-action="play" data-id="${c.id}" ${thumb ? `style="background-image:url(${thumb})"` : ''} aria-label="Play latest recording"><span class="play">${icon('play', 20)}</span></button>
      <div><span class="eyebrow">Latest recording</span><div class="name">${esc(c.name)}</div>
        <div class="compare">${clockText(c.durationMs / 1000)} · ${c.width}×${c.height} · ${bytes(c.size)}</div></div>
      <button class="btn small" data-action="openExport" data-id="${c.id}">Export</button>
    </div>`;
  }

  view.presets = () => `<div class="preset-grid">${presets().map(p => {
    const s = p.settings;
    return `<button class="preset ${p.id === S.presetId ? 'on' : ''}" style="--h:${p.hue}" data-action="preset" data-value="${esc(p.id)}">
      <div class="art">${icon(p.icon, 34)}<span class="tag">${esc(p.tags[0])}</span></div>
      <div class="body"><h3>${esc(p.name)}</h3><p>${esc(p.tagline)}</p>
        <div class="line">${esc(resLabel(s))} · ${esc(fpsLabel(s))} · ${esc(rateLabel(s))}</div>
        <div class="line">Stabilise ${stabLabel(C.effectiveStab(s)).toLowerCase()} · ${esc(pullLabel(s).toLowerCase())}</div>
      </div></button>`;
  }).join('')}
    <button class="preset add" data-action="savePreset">${icon('plus', 34)}<b>Save current settings</b><span>as your own preset</span></button>
  </div>
  ${activePreset().custom ? `<div class="row" style="margin-top:14px"><button class="btn small" data-action="updatePreset">Update "${esc(activePreset().name)}"</button><button class="btn small danger" data-action="deletePreset">Delete it</button></div>` : ''}`;

  view.video = () => {
    const s = S.settings;
    const res = C.RESOLUTIONS.find(r => r.w === s.width && r.h === s.height);
    return `<div class="grid cols-2">
      ${card('Resolution', 'Width and height of the recorded file', 'doc',
        `${seg('res', res ? res.id : '', C.RESOLUTIONS.map(r => [r.id, r.label]))}
         <div class="row" style="margin-top:12px"><input class="field num" type="number" inputmode="numeric" data-key="width" value="${s.width || ''}" placeholder="Width" aria-label="Width"><span>×</span><input class="field num" type="number" inputmode="numeric" data-key="height" value="${s.height || ''}" placeholder="Height" aria-label="Height"><span class="chip-s">Custom size</span></div>`, 'wide')}
      ${card('Frame rate', 'Higher looks smoother and costs more', 'com', seg('fps', s.fps, [[0, 'Default'], [24, '24'], [30, '30'], [36, '36'], [45, '45'], [60, '60']]))}
      ${card('Full-rate capture', 'Capture every displayed frame, not every other one', 'doc',
        `${seg('fullRate', s.fullRate, [['auto', 'Auto'], ['on', 'On'], ['off', 'Off']])}<div class="note">Auto turns it on only when your frame rate needs it. Right now: <b>${C.fullRateValue(s) === '1' ? 'on' : C.fullRateValue(s) === '0' ? 'off' : 'headset default'}</b></div>`)}
      ${card('Bitrate', 'Data per second. The biggest factor in picture quality', 'doc', slider('bitrate', 0, 100, 1, s.bitrate, sliderText.bitrate(s.bitrate)))}
      ${card('Timestamp', 'Stamp the date and time onto the video', 'com',
        `<div class="row spread"><span>Show a timestamp</span><button class="toggle ${s.timestamp ? 'on' : ''}" data-action="toggle" data-key="timestamp" aria-pressed="${s.timestamp}" aria-label="Timestamp"></button></div>`)}
      ${card('Recorded eye', 'Which view ends up in the video', 'com',
        `${seg('eye', s.eye, [['default', 'Default'], ['left', 'Left'], ['right', 'Right'], ['stereo', '3D both']])}<div class="note">For 3D, use the side by side resolution.</div>`)}
    </div>`;
  };

  view.camera = () => {
    const s = S.settings, fov = C.fovFor(s);
    return `<div class="grid cols-2">
      <div class="stack">
        ${card('Camera distance', 'The z offset: pull the view back to fit more of your arms and sabers in', 'com',
          `${cameraViz(s)}
           <div style="margin-top:12px">${slider('pullback', 0, C.MAX_PULLBACK, 5, s.pullback, sliderText.pullback(s.pullback))}</div>
           ${seg('pullback', s.pullback, [[0, 'Normal'], [20, 'Slightly'], [40, 'A little'], [70, 'Further'], [100, 'Far'], [150, 'Very far'], [250, 'Extreme']])}
           <div class="note">The headset can't physically move its recording camera, so Lumen widens the field of view instead. It looks further back, applies to games opened after you press Apply (restart an open game), can't make a third-person camera, and can also change what you see in the headset.${fov ? ` Now: <b>${fov.inward + fov.outward}° wide, ${fov.up + fov.down}° tall</b>.` : ''}</div>
           ${s.pullback > 100 ? '<div class="note warn">Past 100% the edges stretch, and the headset may not go that far. Record a short test first.</div>' : ''}`)}
        ${card('Aim up or down', 'Tilt the recorded view to catch more floor or more sky', 'com',
          `${slider('tilt', -C.MAX_TILT, C.MAX_TILT, 1, s.tilt, sliderText.tilt(s.tilt))}${s.fovCustom ? '<div class="note">Manual field of view is on, so this is ignored.</div>' : ''}`)}
      </div>
      <div class="stack">
        ${card('Sideways tilt levelling', 'Keeps the horizon level when you tip your head left or right, while recording', 'com',
          `${seg('horizon', s.horizon, Object.keys(C.HORIZON).map(v => [v, horizonLabel(v)]))}
           <div class="note">${{ off: 'The video tilts with your head, as usual.', light: 'Takes out small head tilts only.', strong: 'Takes out most head tilts.', upright: 'The video stays upright however far you tilt your head.' }[s.horizon]} This does not affect looking up or down.</div>`)}
        ${card('Live stabilisation', 'The Quest camera’s own smoothing, applied while recording', 'com',
          `${seg('liveStab', s.liveStab, Object.keys(C.LIVE_STAB).map(v => [v, liveStabLabel(v)]))}
           <div class="note">Headset setting leaves it as chosen in the Quest camera menu. Low, Medium and High override that.</div>
           ${s.liveStab !== 'default' && C.effectiveStab(s) !== 'off' ? '<div class="note warn">Stabilisation after recording is also on, so clips would be cropped twice. Turn one off.</div>' : ''}`)}
        ${card('Stabilisation after recording', 'Smooths head shake afterwards, so nothing extra runs while you play', 'app',
          `${seg('stab', s.stab, C.STAB_LEVELS.map(v => [v, stabLabel(v)]))}
           <div class="note">${{ off: 'Clips are left exactly as recorded.', low: 'Takes the edge off. Trims 5% from each side.', medium: 'Noticeably calmer. Trims 9% from each side.', high: 'Gliding, cinematic motion. Trims 15% from each side.' }[s.stab]}</div>
           ${s.eye === 'stereo' ? '<div class="note warn">Stabilisation is skipped for 3D video.</div>' : ''}
           <div class="note">Make stabilised copies in the Library once you finish playing. If live stabilisation is on, set this to Off so clips aren't cropped twice.</div>`)}
        ${card('Manual field of view', 'Set each edge yourself, in degrees', 'com',
          `<div class="row spread"><span>Use my own values</span><button class="toggle ${s.fovCustom ? 'on' : ''}" data-action="toggle" data-key="fovCustom" aria-pressed="${s.fovCustom}" aria-label="Manual field of view"></button></div>
           ${s.fovCustom ? ['fovUp', 'fovDown', 'fovIn', 'fovOut'].map(k => slider(k, C.FOV_MIN, C.FOV_MAX, 1, s[k], sliderText[k](s[k]))).join('') : ''}`)}
      </div>
    </div>`;
  };

  view.performance = () => {
    const s = S.settings;
    const levels = [[-1, 'Auto'], [0, '0'], [1, '1'], [2, '2'], [3, '3'], [4, '4'], [5, '5']];
    return `<div class="grid cols-2">
      ${card('Display refresh rate', 'How often the headset screen updates', 'doc', seg('refresh', s.refresh, [[0, 'Default'], [72, '72 Hz'], [80, '80 Hz'], [90, '90 Hz'], [120, '120 Hz']]), 'wide')}
      ${card('Render resolution', 'Sharpness inside the headset, which recordings are taken from', 'doc', slider('texScale', 60, 150, 5, s.texScale || 60, sliderText.texScale(s.texScale || 60)), 'wide')}
      ${card('CPU level', 'Higher is faster, warmer and drains more battery', 'doc', seg('cpu', s.cpu, levels))}
      ${card('GPU level', 'Higher is faster, warmer and drains more battery', 'doc', seg('gpu', s.gpu, levels))}
      ${card('Foveation', 'Lowers detail at the edges to save power', 'com', seg('foveation', s.foveation, [[-1, 'Auto'], [0, 'Off'], [1, 'Low'], [2, 'Mid'], [3, 'High'], [4, 'Max']]))}
      ${card('Dynamic foveation', 'Lets games adjust foveation on the fly', 'doc', seg('dynFov', s.dynFov, [['default', 'Default'], ['on', 'On'], ['off', 'Off']]))}
    </div>
    <div class="note">These apply to games opened after you press Apply. Some games override them.</div>`;
  };

  function sessionStab(clip) {
    const h = C.sessionFor(clip, S.history);
    return { session: h, strength: h ? C.effectiveStab(C.sanitize(h.settings)) : C.effectiveStab(S.settings) };
  }
  const isCopy = c => /_(stab|edit)-/.test(c.name);
  const hasCopy = c => (R.clips || []).some(o => o.name.startsWith(c.name.replace(/\.[A-Za-z0-9]+$/, '') + '_stab-'));
  const waiting = () => (R.clips || []).filter(c => !isCopy(c) && !hasCopy(c) && C.sessionFor(c, S.history) && sessionStab(c).strength !== 'off');

  function compare(clip, h) {
    if (isCopy(clip)) return 'Exported copy';
    if (!h) return 'Not started from Lumen, so there is nothing to compare';
    const s = h.settings, parts = [];
    const mark = (ok, text) => `<span class="${ok ? 'good' : 'bad'}">${ok ? '✓' : '≠'} ${text}</span>`;
    if (s.width) parts.push(mark(clip.width === s.width && clip.height === s.height, `size (asked ${s.width}×${s.height})`));
    if (s.fps) parts.push(mark(Math.abs(clip.fps - s.fps) <= 4, `fps (asked ${s.fps})`));
    if (s.bitrate) parts.push(mark(Math.abs(clip.bitrate / 1e6 - s.bitrate) <= s.bitrate * 0.3, `rate (asked ${s.bitrate})`));
    return `${esc(h.preset)}: ${parts.join(' · ') || 'headset defaults'}`;
  }

  function shotLabel() {
    const shot = S.shot;
    if (!shot) return R.shotBusy ? 'Working…' : '';
    const wait = Math.ceil((shot.startMs - Date.now()) / 1000);
    return wait > 0 ? `Cancel · ${wait}` : shot.count > 1 ? 'Stop shots' : 'Saving…';
  }

  view.shots = () => {
    const delay = S.prefs.shotDelay;
    let gallery;
    if (!R.status.photoAccess) gallery = `<div class="card empty">${icon('image', 46)}<b>Allow access to photos</b>Lumen needs it to show your screenshots. Taking them works without it.<br><button class="btn primary" data-action="mediaAccess">Allow</button></div>`;
    else if (R.photos === null) gallery = '<div class="card empty">Looking for screenshots…</div>';
    else if (!R.photos.length) gallery = `<div class="card empty">${icon('image', 46)}<b>No screenshots yet</b>Take one and it will show up here.</div>`;
    else gallery = `<div class="photos">${R.photos.map(p => `<button class="photo" data-action="viewPhoto" data-photo="${p.id}" ${R.photoThumbs[p.id] ? `style="background-image:url(${R.photoThumbs[p.id]})"` : ''} aria-label="Open ${esc(p.name)}"><span>${esc(p.name)}</span></button>`).join('')}</div>`;
    return `${card('Take a screenshot', 'With a countdown you have time to get into your game', '',
      `<div class="options shot-options"><span>Countdown</span>${seg('shotDelay', delay, [[0, 'None'], [3, '3 s'], [5, '5 s'], [10, '10 s']], 'pref')}${edition.shotOptions()}</div>
       <button class="btn primary shot-go" data-action="screenshot" ${R.shotBusy ? 'disabled' : ''}>${icon('shot')}<span id="page-shot">${shotLabel() || 'Take screenshot'}</span></button>`)}
      <div class="section-title"><h2>Your screenshots</h2><button class="link" data-action="refreshPhotos">Refresh</button></div>
      ${gallery}`;
  };

  view.library = () => {
    if (!R.status.mediaAccess) return `<div class="card empty">${icon('library', 46)}<b>Allow access to videos</b>Lumen needs it to list your recordings.<br><button class="btn primary" data-action="mediaAccess">Allow</button></div>`;
    if (R.clips === null) return '<div class="card empty">Looking for recordings…</div>';
    if (!R.clips.length) return `<div class="card empty">${icon('video', 46)}<b>No recordings yet</b>Record something and it will show up here.<br><button class="btn" data-action="refresh">Refresh</button></div>`;
    const queue = waiting();
    const banner = queue.length && !R.render ? `<div class="card banner">${icon('wave', 30)}<div><b>${queue.length} clip${queue.length > 1 ? 's' : ''} ready to stabilise</b><span>Best done while you're not in a game.</span></div><button class="btn small primary" data-action="stabAll">Stabilise all</button></div>` : '';
    const filter = `<div class="filter">${seg('favOnly', R.favOnly, [[false, 'All'], [true, 'Favourites']], 'filter')}</div>`;
    const shown = R.favOnly ? R.clips.filter(c => S.favs.includes(c.name)) : R.clips;
    if (!shown.length) return filter + '<div class="card empty"><b>No favourites yet</b>Press the star on a clip to keep it here.</div>';
    return banner + edition.libraryBanner() + filter + `<div class="clips">${shown.map(c => {
      const fav = S.favs.includes(c.name);
      const { session, strength } = sessionStab(c);
      const rendering = R.render && R.render.id === c.id;
      const thumb = R.thumbs[c.id];
      let controls = '';
      if (rendering) controls = `<div class="meter"><i style="width:${R.render.percent}%;--full:100%"></i></div><div class="row spread"><span class="compare" id="render-text">${R.render.label} ${R.render.percent}%</span><button class="btn small" data-action="cancelExport">Cancel</button></div>`;
      else controls = `<div class="row"><button class="btn small primary" data-action="openExport" data-id="${c.id}" ${R.render ? 'disabled' : ''}>Export…</button>${!isCopy(c) && !hasCopy(c) && strength !== 'off' ? `<button class="btn small" data-action="stab" data-id="${c.id}" data-value="${strength}" ${R.render ? 'disabled' : ''}>Stabilise (${stabLabel(strength).toLowerCase()})</button>` : ''}<button class="btn small star ${fav ? 'on' : ''}" data-action="fav" data-id="${c.id}" aria-pressed="${fav}" aria-label="Favourite">${icon('star', 17)}</button></div>`;
      return `<div class="card clip">
        <button class="thumb" data-action="play" data-id="${c.id}" ${thumb ? `style="background-image:url(${thumb})"` : ''} aria-label="Play ${esc(c.name)}"><span class="play">${icon('play', 24)}</span><span class="time">${clockText(c.durationMs / 1000)}</span></button>
        <div class="body"><div class="name">${esc(c.name)}</div>
          <div class="row"><span class="chip-s"><b>${c.width}×${c.height}</b></span><span class="chip-s"><b>${c.fps || '?'}</b> fps</span><span class="chip-s"><b>${(c.bitrate / 1e6).toFixed(1)}</b> Mbps</span><span class="chip-s">${bytes(c.size)}</span></div>
          <div class="compare">${compare(c, session)}</div>${controls}</div></div>`;
    }).join('')}</div>`;
  };

  view.setup = () => {
    const st = R.status;
    return `<div class="grid cols-2">
      ${card(st.connected ? 'Connected' : 'Not connected', st.connected ? `Using ${esc(st.transport)}` : 'Lumen talks to the headset\'s own debugging service', '',
        `<div class="row">${st.connected
          ? '<button class="btn" data-action="disconnect">Disconnect and turn wireless debugging off</button>'
          : `<button class="btn primary" data-action="connect" ${R.busy ? 'disabled' : ''}>${R.busy ? 'Connecting…' : 'Connect'}</button>`}</div>
         <div class="note">If the headset asks to allow debugging, tick “Always allow” and accept.</div>`)}
      ${card('On start-up', 'Headset overrides are forgotten after a restart', '',
        `<div class="row spread"><span>Re-apply my settings when Lumen opens</span><button class="toggle ${S.prefs.applyOnLaunch ? 'on' : ''}" data-action="prefToggle" data-key="applyOnLaunch" aria-label="Re-apply on launch"></button></div>
         <div class="row spread" style="margin-top:14px"><span>Apply each change straight away</span><button class="toggle ${S.prefs.instant ? 'on' : ''}" data-action="prefToggle" data-key="instant" aria-label="Apply instantly"></button></div>`)}
      ${st.connected
        ? card('Set up', 'Nothing else to do', '', '<div class="note">After a restart, keep Wi-Fi on and open Lumen. It turns wireless debugging back on and reconnects by itself.</div>', 'wide')
        : card('Pair this headset', 'Once, with no computer. Developer Mode must be on (Meta Horizon phone app, headset settings)', '',
          `<ol class="steps">
            <li><div>Open developer settings<span>Press the button below. It opens Android's developer page next to Lumen.</span></div></li>
            <li><div>Scroll down to “Wireless debugging” and switch it on<span>When asked, tick “Always allow on this network”.</span></div></li>
            <li><div>Choose “Pair device with pairing code”<span>Leave that window open: the code stops working when it closes.</span></div></li>
            <li><div>Type its six digits here and press Pair<span>Lumen finds the port by itself. Only fill it in if it says it can't.</span></div></li>
          </ol>
          <div class="row pair-row">
            <button class="btn" data-action="settings" data-value="developer">Open developer settings</button>
            <input class="field code" data-pair="code" inputmode="numeric" maxlength="6" placeholder="6-digit code" aria-label="Pairing code" value="${esc(R.pair.code)}">
            <input class="field num" data-pair="port" inputmode="numeric" maxlength="5" placeholder="Port (auto)" aria-label="Pairing port, optional" value="${esc(R.pair.port)}">
            <button class="btn primary" data-action="pair" ${R.busy ? 'disabled' : ''}>${R.busy ? 'Working…' : 'Pair'}</button>
          </div>`, 'wide')}
      ${edition.setupCard()}
    </div>`;
  };

  view.advanced = () => {
    const byName = Object.fromEntries(R.results.map(r => [r.name, r]));
    const rows = allProps().map(([name, value]) => {
      const r = byName[name];
      const live = R.live[name];
      return `<tr><td><code>${esc(name)}</code></td><td>${value === '' ? '<span class="compare">default</span>' : esc(value)}</td><td class="${r ? (r.ok ? 'ok' : 'no') : ''}">${live !== undefined ? esc(live || 'default') : r ? (r.ok ? 'confirmed' : `headset has "${esc(r.got === null ? '?' : r.got)}"`) : '–'}</td></tr>`;
    }).join('');
    return `<div class="grid">
      ${card('Custom property', 'Only debug.oculus.* names. Unknown properties are ignored by the headset', '',
        `<div class="row"><input class="field" id="x-name" placeholder="debug.oculus.…" style="flex:1" aria-label="Property name"><input class="field num" id="x-value" placeholder="Value" aria-label="Property value"><button class="btn small" data-action="addExtra">Add</button></div>
         ${S.extras.map((e, i) => `<div class="row spread" style="margin-top:8px"><code>${esc(e[0])} = ${esc(e[1])}</code><button class="btn small danger" data-action="removeExtra" data-value="${i}">Remove</button></div>`).join('')}`)}
      <div class="card"><div class="row spread" style="margin-bottom:8px"><h3>What Apply writes</h3><div class="row"><button class="btn small" data-action="readLive" ${R.status.connected ? '' : 'disabled'}>Read from headset</button><button class="btn small" data-action="clearAll">Clear every override</button></div></div>
        <table><tr><th>Property</th><th>Value</th><th>Headset</th></tr>${rows}</table></div>
    </div>`;
  };

  /* ---------- rendering ---------- */
  function renderRail() {
    const n = waiting().length;
    $('rail').innerHTML = `<div class="brand"><div class="orb"></div><div><b>Lumen</b><small>${edition.brand}</small></div></div>
      ${Object.entries(PAGES).map(([id, p]) => `<button class="nav ${R.page === id ? 'on' : ''}" data-action="page" data-value="${id}" aria-label="${p.label}">${icon(p.icon)}<span>${p.label}</span>${id === 'library' && n ? `<span class="count">${n}</span>` : ''}</button>`).join('')}
      <button class="link-card" data-action="page" data-value="setup"><i class="dot ${R.status.connected ? 'ok' : ''}"></i><div><b>${R.status.connected ? 'Connected' : 'Not connected'}</b><span>${esc(native ? (R.status.model || 'Headset') : 'Browser preview')}</span></div></button>`;
  }

  function renderTop() {
    const p = PAGES[R.page];
    const free = R.status.freeBytes ? `<span class="pill storage">${icon('disk', 17)}${bytes(R.status.freeBytes)} free</span>` : '';
    $('top').innerHTML = `<div><h1>${p.label}</h1><p>${p.sub}</p></div><div class="right">${free}<span class="pill">${icon(activePreset().icon, 17)}${esc(activePreset().name)}${modified() ? ' · edited' : ''}</span></div>`;
  }

  function renderDock() {
    const rec = S.recording;
    $('dock').innerHTML = `<div class="specs">${specChips(S.settings)}</div>
      <button class="btn" data-action="screenshot" aria-label="Screenshot" ${R.shotBusy || (!R.status.connected && !S.shot) ? 'disabled' : ''}>${icon('shot')}<span id="dock-shot">${shotLabel() || (S.prefs.shotDelay ? `${S.prefs.shotDelay} s` : '')}</span></button>
      <button class="btn ${dirty() ? 'primary' : ''}" data-action="apply" ${R.busy ? 'disabled' : ''}>${dirty() ? 'Apply to headset' : icon('check', 18) + 'Applied'}</button>
      <button class="btn ${S.prefs.mic ? '' : 'muted'}" data-action="micToggle" aria-pressed="${!S.prefs.mic}">${icon(S.prefs.mic ? 'mic' : 'micOff', 20)}${S.prefs.mic ? 'Mic on' : 'Mic off'}</button>
      <button class="btn rec ${rec ? 'live' : ''}" data-action="record" ${R.recordBusy ? 'disabled' : ''}><i class="rec-dot"></i><span id="dock-rec">${R.recordBusy || (rec ? 'Stop' : 'Record')}</span></button>`;
  }

  let shownPage = '';
  function render() {
    const page = $('page');
    const scroll = shownPage === R.page ? page.scrollTop : 0;
    renderRail();
    renderTop();
    page.innerHTML = view[R.page]();
    page.scrollTop = scroll;
    shownPage = R.page;
    renderDock();
    tick();
    tickShot();
  }

  let toastTimer;
  function toast(text, bad) {
    const t = $('toast');
    t.textContent = text;
    t.className = 'show' + (bad ? ' bad' : '');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.className = ''; }, bad ? 6000 : 3000);
  }

  /* ---------- actions ---------- */
  async function refreshStatus() {
    R.status = await call('state');
  }

  /* Bring the interface in line with what the headset currently holds. */
  async function syncWithHeadset() {
    if (!native || !R.status.connected) return;
    try {
      const props = allProps();
      const live = await call('read', { names: props.map(p => p[0]) });
      R.applied = props.every(([n, v]) => live[n] === v) ? JSON.stringify(props) : '';
    } catch (e) { R.applied = ''; }
    await pollRecording();
  }

  function librarySoon() {
    setTimeout(loadLibrary, 1500); // give the media index a moment
  }

  /* The headset is the authority: recording can also start or stop from the Quest toolbar. */
  let polling = false;
  async function pollRecording() {
    if (polling || !R.visible || R.recordBusy || !R.status.connected) return;
    polling = true;
    try {
      const st = await call('record', { action: 'status' });
      if (R.recordBusy) return;
      const rec = S.recording;
      if (st.recording && !rec) {
        S.recording = { startMs: st.startedMs || Date.now(), duration: 0, name: st.name };
      } else if (st.recording && !rec.name) {
        rec.name = st.name;
      } else if (!st.recording && rec && Date.now() > rec.startMs + 5000) {
        const made = !!st.name && (rec.name ? st.name === rec.name : st.startedMs >= rec.startMs - 5000);
        S.recording = null;
        toast(made ? `Saved ${st.name} (${bytes(st.size)})` : 'The headset did not record anything', !made);
        if (made) librarySoon();
      } else return;
      save();
      render();
    } catch (e) { /* shown as "Not connected" elsewhere */ } finally {
      polling = false;
    }
  }

  async function connect() {
    if (R.busy) return false;
    R.busy = true;
    render();
    try {
      R.status = await call('connect');
      await syncWithHeadset();
      toast('Connected to the headset');
      return true;
    } catch (e) {
      toast(e.message, true);
      return false;
    } finally {
      R.busy = false;
      render();
    }
  }

  async function pair() {
    if (R.busy) return;
    const code = R.pair.code.trim(), port = R.pair.port.trim();
    if (!/^\d{6}$/.test(code)) return toast('Type the six digits from the pairing window', true);
    if (port && !(/^\d+$/.test(port) && +port > 0 && +port < 65536)) return toast('That port is not a number from 1 to 65535', true);
    R.busy = true;
    render();
    try {
      R.status = await call('pair', { code, port: +port || 0 });
      R.pair = { code: '', port: '' };
      await syncWithHeadset();
      toast('Paired and connected');
      if (R.status.mediaAccess) loadLibrary();
    } catch (e) {
      toast(e.message, true);
      await refreshStatus();
    } finally {
      R.busy = false;
      render();
    }
  }

  async function apply(quiet) {
    if (!R.status.connected && !(await connect())) return false;
    const props = allProps();
    try {
      R.results = await call('apply', { props });
      R.live = {};
      const failed = R.results.filter(r => !r.ok);
      R.applied = failed.length ? '' : JSON.stringify(props);
      if (failed.length) toast(`${failed.length} setting${failed.length > 1 ? 's' : ''} did not stick. See Advanced`, true);
      else if (!quiet) toast('Applied. Restart your game to pick up view and performance changes');
      render();
      return !failed.length;
    } catch (e) {
      toast(e.message, true);
      await refreshStatus();
      render();
      return false;
    }
  }

  async function toggleRecord() {
    if (R.busy || R.recordBusy) return;
    if (S.recording) return stopRecording();
    if (!R.status.connected && !(await connect())) return;
    // A setting the headset refuses must not stop the recording itself.
    if (dirty()) await apply(true);
    const delay = +S.prefs.countdown, duration = +S.prefs.duration;
    R.recordBusy = 'Starting…';
    render();
    try {
      const out = await call('record', { action: 'start', delay, duration, mic: !!S.prefs.mic });
      const startMs = out.scheduled ? Date.now() + delay * 1000 : (out.startedMs || Date.now());
      S.recording = { startMs, duration: out.already ? 0 : duration, name: out.name || '' };
      if (!out.already) S.history = [{ startMs, preset: activePreset().name, settings: Object.assign({}, S.settings) }].concat(S.history).slice(0, 60);
      toast(out.already ? 'The headset is already recording' : out.scheduled ? `Recording starts in ${delay} seconds. Open your game now` : 'Recording. Open your game now');
    } catch (e) {
      toast(e.message, true);
      await refreshStatus();
    }
    R.recordBusy = '';
    save();
    render();
  }

  async function stopRecording() {
    const countingDown = Date.now() < S.recording.startMs;
    R.recordBusy = 'Saving…';
    render();
    try {
      const out = await call('record', { action: 'stop' });
      S.recording = null;
      toast(out.saved ? `Saved ${out.saved} (${bytes(out.size)})` : countingDown ? 'Countdown cancelled' : 'Recording had already stopped');
      if (out.saved) librarySoon();
    } catch (e) {
      toast(e.message, true);
      await refreshStatus();
    }
    R.recordBusy = '';
    save();
    render();
  }

  function tick() {
    const rec = S.recording;
    if (!rec || R.recordBusy) return;
    let elapsed = (Date.now() - rec.startMs) / 1000;
    if (rec.duration && elapsed >= rec.duration) {
      elapsed = rec.duration;
      // Without a connection there is nothing to confirm the stop with.
      if (!R.status.connected && Date.now() > rec.startMs + rec.duration * 1000 + 5000) {
        S.recording = null;
        save();
        render();
        return;
      }
    }
    const text = elapsed < 0 ? `Starting in ${Math.ceil(-elapsed)}` : clockText(elapsed);
    const clock = $('clock'), dock = $('dock-rec');
    if (clock) clock.textContent = text;
    if (dock) dock.textContent = `Stop · ${text}`;
  }

  async function takeShot() {
    if (R.shotBusy) return;
    if (S.shot) return cancelShot();
    if (!R.status.connected && !(await connect())) return;
    const delay = +S.prefs.shotDelay, plan = edition.shotPlan();
    R.shotBusy = true;
    render();
    try {
      const out = await call('screenshot', { delay, count: plan.count, interval: plan.interval });
      if (out.scheduled) {
        const startMs = Date.now() + delay * 1000;
        S.shot = { startMs, endMs: startMs + (plan.count - 1) * plan.interval * 1000, count: plan.count, before: out.before };
        toast(delay ? `Screenshot in ${delay} seconds. Open your game now` : 'Taking shots. Open your game now');
      } else {
        toast('Screenshot saved');
        setTimeout(loadPhotos, 1500);
      }
    } catch (e) {
      toast(e.message, true);
      await refreshStatus();
    }
    R.shotBusy = false;
    save();
    render();
  }

  async function cancelShot() {
    const started = Date.now() >= S.shot.startMs;
    try {
      await call('shotCancel');
      S.shot = null;
      toast(started ? 'Stopped taking shots' : 'Screenshot cancelled');
      setTimeout(loadPhotos, 1500);
    } catch (e) { toast(e.message, true); }
    save();
    render();
  }

  /* After the last shot is due, count the files to say what really happened. */
  async function finishShot() {
    const shot = S.shot;
    R.shotBusy = true;
    try {
      const made = (await call('shotStatus')).count - shot.before;
      toast(made > 0 ? `Saved ${made} screenshot${made > 1 ? 's' : ''}` : 'The headset did not save a screenshot', made <= 0);
    } catch (e) {
      toast('Couldn’t check the screenshots. Look in the Screenshots page later', true);
    }
    S.shot = null;
    R.shotBusy = false;
    save();
    render();
    loadPhotos();
  }

  function tickShot() {
    if (!S.shot || R.shotBusy || !R.visible) return;
    if (!R.status.connected) {
      if (Date.now() > S.shot.endMs + 30000) S.shot = null; // left over from an earlier visit
      return;
    }
    if (Date.now() > S.shot.endMs + 2500) return finishShot();
    const dock = $('dock-shot'), page = $('page-shot');
    if (dock) dock.textContent = shotLabel();
    if (page) page.textContent = shotLabel();
  }

  async function loadPhotos() {
    if (!R.status.photoAccess) return;
    try {
      R.photos = await call('photos');
    } catch (e) {
      R.photos = [];
      toast(e.message, true);
    }
    render();
    for (const photo of R.photos) {
      if (R.photoThumbs[photo.id]) continue;
      try {
        R.photoThumbs[photo.id] = await call('photoThumb', { id: photo.id });
        const el = document.querySelector(`.photo[data-photo="${photo.id}"]`);
        if (el) el.style.backgroundImage = `url(${R.photoThumbs[photo.id]})`;
      } catch (e) { /* a photo without a thumbnail still opens */ }
    }
  }

  function change(patch) {
    S.settings = C.sanitize(Object.assign({}, S.settings, patch));
    save();
    render();
    if (S.prefs.instant && R.status.connected) apply(true);
  }

  async function loadLibrary() {
    if (!R.status.mediaAccess) return;
    try {
      R.clips = await call('library');
    } catch (e) {
      R.clips = [];
      toast(e.message, true);
    }
    render();
    for (const clip of R.clips) {
      if (R.thumbs[clip.id]) continue;
      try {
        R.thumbs[clip.id] = await call('thumbnail', { id: clip.id });
        const el = document.querySelector(`.thumb[data-id="${clip.id}"]`);
        if (el) el.style.backgroundImage = `url(${R.thumbs[clip.id]})`;
      } catch (e) { /* a clip without a thumbnail still plays */ }
    }
  }

  async function exportClip(id, options, trim) {
    const clip = (R.clips || []).find(c => c.id === id);
    if (!clip || R.render) return false;
    const plan = C.exportPlan(clip, options, trim);
    const label = plan.suffix.startsWith('_stab') ? 'Stabilising' : 'Exporting';
    R.render = { id, percent: 0, label };
    render();
    let ok = false;
    try {
      const out = await call('export', Object.assign({ id, name: clip.name }, plan));
      toast(`Saved ${out.name || clip.name} to ${out.folder || 'Movies/Lumen/'}`);
      ok = true;
    } catch (e) {
      toast(e.message === 'Cancelled' ? `${label} cancelled` : `${label} failed: ${e.message}`, e.message !== 'Cancelled');
    }
    R.render = null;
    await loadLibrary();
    return ok;
  }

  const stabilise = (id, strength) => exportClip(id, { stab: strength }, null);

  /* ---------- export sheet ---------- */
  const sheetClip = () => (R.clips || []).find(c => c.id === R.sheet.id);

  function sheetSummary() {
    const p = C.exportPlan(sheetClip(), R.sheet.options, R.sheet.trim);
    const name = C.FORMATS.find(f => f[0] === p.format)[1];
    const size = p.format === 'm4a' ? '' : ` · ${p.outWidth}×${p.outHeight} · ${p.fps || sheetClip().fps || '?'} fps`;
    const folder = p.format === 'm4a' ? 'Music/Lumen' : p.format === 'gif' ? 'Pictures/Lumen' : 'Movies/Lumen';
    return `<b>${name}${size}</b><span>${clockText(p.seconds)} · about ${bytes(p.estBytes)} · saved to ${folder}</span>`;
  }

  function renderSheet() {
    const sheet = R.sheet;
    if (!sheet) return;
    const clip = sheetClip(), o = sheet.options, total = clip.durationMs / 1000;
    const old = document.querySelector('.sheet-body');
    const scroll = old ? old.scrollTop : 0;
    const picture = o.format !== 'm4a', video = picture && o.format !== 'gif';
    const row = (label, body) => `<div class="opt"><span>${label}</span>${body}</div>`;
    const ex = (key, options) => seg(key, o[key], options, 'ex');
    const trim = key => `<input type="range" data-trim="${key}" min="0" max="${total.toFixed(1)}" step="0.1" value="${sheet.trim[key]}" style="--fill:${total ? sheet.trim[key] / total * 100 : 0}%" aria-label="Trim ${key}"><b id="trim-${key}">${clockText(sheet.trim[key])}</b>`;
    $('modal').innerHTML = `<div class="card sheet" role="dialog" aria-label="Export">
      <div class="row spread sheet-head"><div><h3>Export</h3><div class="compare">${esc(clip.name)}</div></div><button class="btn small" data-action="closeSheet">Close</button></div>
      <div class="sheet-body">
        <div class="chips">${C.EXPORT_PRESETS.map(p => `<button class="btn small" data-action="exPreset" data-value="${p.id}">${p.name}</button>`).join('')}</div>
        ${row('Format', ex('format', C.FORMATS))}
        ${picture ? row('Resolution', ex('res', o.format === 'gif' ? [[360, '360p'], [480, '480p'], [720, '720p']] : [[0, 'Original'], [1440, '1440p'], [1080, '1080p'], [720, '720p'], [480, '480p']])) : ''}
        ${picture ? row('Shape', ex('shape', C.SHAPES)) : ''}
        ${picture ? row('Frame rate', ex('fps', o.format === 'gif' ? [[10, '10'], [12, '12'], [15, '15']] : [[0, 'Original'], [60, '60'], [30, '30'], [24, '24']])) : ''}
        ${video ? row('Bitrate', ex('mbps', [[0, 'Auto'], [6, '6 Mbps'], [16, '16'], [30, '30'], [50, '50'], [80, '80']])) : ''}
        ${video ? row('Sound', seg('audio', o.audio, [[true, 'Keep'], [false, 'Remove']], 'ex')) : ''}
        ${picture ? row('Stabilise', ex('stab', C.STAB_LEVELS.map(v => [v, stabLabel(v)]))) : ''}
        ${row('Start', `<div class="trim">${trim('start')}</div>`)}
        ${row('End', `<div class="trim">${trim('end')}</div>`)}
        ${o.format === 'gif' ? `<div class="note">GIFs have no sound and stop at ${C.GIF_MAX_SECONDS} seconds.</div>` : ''}
        <div class="sheet-extra">${edition.sheetExtra()}</div>
      </div>
      <div class="sheet-foot"><div id="ex-summary">${sheetSummary()}</div><button class="btn primary" data-action="runExport">Export</button></div>
    </div>`;
    document.querySelector('.sheet-body').scrollTop = scroll;
  }

  function closeSheet() {
    R.sheet = null;
    $('modal').innerHTML = '';
  }

  function ask(title, initial, done) {
    $('modal').innerHTML = `<div class="card"><h3 style="margin-bottom:12px">${esc(title)}</h3><input class="field" id="m-input" maxlength="28" value="${esc(initial)}" aria-label="${esc(title)}"><div class="row"><button class="btn small" id="m-cancel">Cancel</button><button class="btn small primary" id="m-ok">Save</button></div></div>`;
    $('m-cancel').onclick = () => { $('modal').innerHTML = ''; };
    $('m-ok').onclick = () => {
      const value = $('m-input').value.trim();
      if (!value) return;
      $('modal').innerHTML = '';
      done(value);
    };
  }

  const actions = {
    page(el) {
      R.page = el.dataset.value;
      render();
      if (R.page === 'library') loadLibrary();
      if (R.page === 'shots') loadPhotos();
    },
    preset(el) {
      const p = presets().find(x => x.id === el.dataset.value);
      if (!p) return;
      S.presetId = p.id;
      change(p.settings);
      toast(`${p.name} selected`);
    },
    set(el) {
      const key = el.dataset.key, raw = el.dataset.value;
      if (key === 'res') {
        const r = C.RESOLUTIONS.find(x => x.id === raw);
        change({ width: r.w, height: r.h });
        return;
      }
      change({ [key]: typeof C.DEFAULTS[key] === 'number' ? +raw : raw, ...(key === 'pullback' ? { fovCustom: false } : {}) });
    },
    toggle(el) {
      const key = el.dataset.key;
      // Start manual values from what the slider was producing.
      const fov = key === 'fovCustom' && !S.settings.fovCustom ? C.fovFor(S.settings) : null;
      change({ [key]: !S.settings[key], ...(fov ? { fovUp: fov.up, fovDown: fov.down, fovIn: fov.inward, fovOut: fov.outward } : {}) });
    },
    pref(el) {
      S.prefs[el.dataset.key] = +el.dataset.value;
      save();
      render();
    },
    prefToggle(el) {
      S.prefs[el.dataset.key] = !S.prefs[el.dataset.key];
      save();
      render();
    },
    connect,
    pair,
    async disconnect() {
      R.status = await call('disconnect');
      R.applied = '';
      render();
    },
    apply: () => apply(false),
    record: toggleRecord,
    micToggle() {
      S.prefs.mic = S.prefs.mic ? 0 : 1;
      save();
      render();
      if (S.recording) toast('This applies from your next recording');
    },
    screenshot: takeShot,
    refreshPhotos: loadPhotos,
    viewPhoto(el) { call('viewPhoto', { id: el.dataset.photo }).catch(e => toast(e.message, true)); },
    fav(el) {
      const clip = (R.clips || []).find(c => c.id === el.dataset.id);
      if (!clip) return;
      S.favs = S.favs.includes(clip.name) ? S.favs.filter(n => n !== clip.name) : S.favs.concat(clip.name);
      save();
      render();
    },
    filter(el) {
      R.favOnly = el.dataset.value === 'true';
      render();
    },
    settings(el) { call('openSettings', { page: el.dataset.value }).catch(e => toast(e.message, true)); },
    savePreset() {
      ask('Name your preset', `My preset ${S.custom.length + 1}`, name => {
        const p = { id: `custom-${Date.now()}`, name, settings: Object.assign({}, S.settings) };
        S.custom.push(p);
        S.presetId = p.id;
        save();
        render();
        toast(`Saved ${name}`);
      });
    },
    updatePreset() {
      const p = S.custom.find(x => x.id === S.presetId);
      if (!p) return;
      p.settings = Object.assign({}, S.settings);
      save();
      render();
      toast(`Updated ${p.name}`);
    },
    deletePreset(el) {
      if (el.textContent !== 'Press again to delete') {
        el.textContent = 'Press again to delete';
        return;
      }
      S.custom = S.custom.filter(x => x.id !== S.presetId);
      S.presetId = 'balanced';
      change(C.PRESETS[0].settings);
    },
    mediaAccess() { call('mediaAccess'); },
    refresh: loadLibrary,
    play(el) { call('play', { id: el.dataset.id }).catch(e => toast(e.message, true)); },
    stab(el) { stabilise(el.dataset.id, el.dataset.value); },
    openExport(el) {
      const clip = (R.clips || []).find(c => c.id === el.dataset.id);
      if (!clip || R.render) return toast('One export at a time', true);
      R.sheet = { id: clip.id, options: Object.assign({}, S.exp), trim: { start: 0, end: +(clip.durationMs / 1000).toFixed(1) } };
      renderSheet();
    },
    ex(el) {
      const key = el.dataset.key, raw = el.dataset.value;
      const value = key === 'audio' ? raw === 'true' : typeof C.EXPORT_DEFAULTS[key] === 'number' ? +raw : raw;
      const next = Object.assign({}, R.sheet.options, { [key]: value });
      // GIF has its own small range of sizes and rates.
      if (key === 'format') Object.assign(next, value === 'gif' ? { res: 360, fps: 12 } : R.sheet.options.format === 'gif' ? { res: 0, fps: 0 } : {});
      R.sheet.options = C.sanitizeExport(next);
      renderSheet();
    },
    exPreset(el) {
      R.sheet.options = Object.assign({}, C.EXPORT_PRESETS.find(p => p.id === el.dataset.value).options);
      renderSheet();
    },
    closeSheet,
    runExport() {
      const { id, options, trim } = R.sheet;
      S.exp = C.sanitizeExport(options);
      save();
      closeSheet();
      if (R.page !== 'library') {
        R.page = 'library';
        render();
      }
      exportClip(id, options, trim);
    },
    async stabAll() {
      for (const clip of waiting()) {
        if (!(await stabilise(clip.id, sessionStab(clip).strength))) break;
      }
    },
    cancelExport() { call('cancelExport'); },
    addExtra() {
      const name = $('x-name').value.trim(), value = $('x-value').value.trim();
      if (!C.validCustom(name, value) || !value) return toast('Use a debug.oculus.* name and a simple value', true);
      if (C.toProps(S.settings).some(p => p[0] === name)) return toast('That one already has its own control', true);
      S.extras = S.extras.filter(e => e[0] !== name).concat([[name, value]]);
      save();
      render();
    },
    async removeExtra(el) {
      const [gone] = S.extras.splice(+el.dataset.value, 1);
      save();
      render();
      if (R.status.connected) await call('apply', { props: [[gone[0], '']] }).catch(e => toast(e.message, true));
    },
    async readLive() {
      try {
        R.live = await call('read', { names: allProps().map(p => p[0]) });
        render();
      } catch (e) { toast(e.message, true); }
    },
    async clearAll() {
      const names = allProps().map(p => p[0]);
      S.extras = [];
      S.presetId = 'stock';
      S.settings = C.sanitize({});
      save();
      render();
      if (R.status.connected) {
        try {
          await call('apply', { props: names.map(n => [n, '']) });
          R.applied = JSON.stringify(allProps());
          toast('All overrides cleared');
          render();
        } catch (e) { toast(e.message, true); }
      }
    }
  };

  const edition = window.Edition({ C, S, R, call, card, seg, esc, save, render, toast, closeSheet, exportClip, loadPhotos });
  Object.assign(actions, edition.actions);

  document.addEventListener('click', e => {
    const el = e.target.closest('[data-action]');
    if (el && !el.disabled && actions[el.dataset.action]) actions[el.dataset.action](el);
  });
  document.addEventListener('input', e => {
    const el = e.target;
    if (el.dataset.pair) R.pair[el.dataset.pair] = el.value;
    if (el.type !== 'range') return;
    if (el.dataset.trim && R.sheet) {
      const key = el.dataset.trim, total = +el.max, trim = R.sheet.trim;
      // Keep at least half a second between the two ends.
      trim[key] = key === 'start' ? Math.min(+el.value, trim.end - 0.5) : Math.max(+el.value, trim.start + 0.5);
      trim[key] = Math.max(0, Math.min(total, trim[key]));
      el.value = trim[key];
      el.style.setProperty('--fill', `${total ? trim[key] / total * 100 : 0}%`);
      $(`trim-${key}`).textContent = clockText(trim[key]);
      $('ex-summary').innerHTML = sheetSummary();
      return;
    }
    el.style.setProperty('--fill', `${(el.value - el.min) / (el.max - el.min) * 100}%`);
    $(`v-${el.dataset.key}`).innerHTML = sliderText[el.dataset.key](+el.value);
  });
  document.addEventListener('change', e => {
    const el = e.target, key = el.dataset.key;
    if (!key) return;
    if (el.type === 'range') {
      let value = +el.value;
      if (key === 'texScale' && value <= 60) value = 0;
      change({ [key]: value, ...(key === 'pullback' ? { fovCustom: false } : {}) });
    } else if (key === 'width' || key === 'height') {
      const other = key === 'width' ? 'height' : 'width';
      const value = +el.value || 0;
      change({ [key]: value, [other]: value ? S.settings[other] || 1080 : 0 });
    }
  });

  window.__lumenEvent = async (type, data) => {
    if (type === 'approval') toast('Look for the debugging prompt and choose “Always allow”');
    if (type === 'pause') R.visible = false;
    if (type === 'render' && R.render && R.render.id === data.id) {
      R.render.percent = data.percent;
      const text = $('render-text');
      if (text) {
        text.textContent = `${R.render.label} ${data.percent}%`;
        text.closest('.body').querySelector('.meter i').style.width = `${data.percent}%`;
      }
    }
    if (type === 'resume') {
      R.visible = true;
      await refreshStatus();
      await syncWithHeadset();
      render();
      loadLibrary();
      if (R.page === 'shots') loadPhotos();
    }
  };

  setInterval(tick, 500);
  setInterval(tickShot, 500);
  setInterval(pollRecording, 3000);

  (async function start() {
    edition.init();
    render();
    await refreshStatus();
    render();
    // Connect quietly; if it was never set up the Setup page explains how.
    try {
      R.status = await call('state');
      if (native) R.status = await call('connect');
    } catch (e) { /* shown as "Not connected" */ }
    await syncWithHeadset();
    render();
    if (R.status.connected && S.prefs.applyOnLaunch && dirty()) await apply(true);
    if (R.status.mediaAccess) loadLibrary();
  })();
})();
