/* Free edition. Shows what Pro adds, quietly: no pop-ups, no timers, and the Home line can be closed. */
window.Edition = function (h) {
  'use strict';
  const PRO_PRICE = '$2.99';
  // The store page. If this is ever emptied, the card says "Coming soon" so the app never points nowhere.
  const PRO_WHERE = 'tsfalex.itch.io/lumen-capture-pro';
  const tag = '<span class="pro-tag">Pro</span>';
  const locked = text => `<button class="locked" data-action="showPro">${tag}${text}</button>`;
  const FEATURES = [
    ['Burst and timed screenshots', 'Up to 100 shots, from every 2 seconds to once a minute.'],
    ['Save a frame as a photo', 'Pick a moment in any clip and keep it as a picture.'],
    ['Export every new clip at once', 'One press instead of one clip at a time.'],
    ['Colour themes', 'Sunset, Forest and Rose.']
  ];

  return {
    pro: false,
    brand: 'Capture',
    init() {},
    shotPlan: () => ({ count: 1, interval: 0 }),
    shotOptions: () => locked('Burst and timed shots'),
    libraryBanner: () => '',
    sheetExtra: () => locked('Save a frame as a photo'),
    setupCard: () => h.card('Lumen Pro', 'Extra tools for screenshots and clips', '',
      '<button class="btn small" data-action="showPro">See what Pro adds</button>'),
    homeNote: () => h.S.prefs.hidePro ? '' : `<div class="pro-note">${tag}<span>Burst screenshots, frame saving and more. ${PRO_PRICE}.</span>
      <button class="link" data-action="showPro">See Pro</button>
      <button class="link close" data-action="hidePro" aria-label="Hide this">✕</button></div>`,
    actions: {
      showPro() {
        h.closeSheet();
        document.getElementById('modal').innerHTML = `<div class="card pro-card" role="dialog" aria-label="Lumen Pro">
          <h3>Lumen Capture Pro</h3>
          <ul>${FEATURES.map(([name, text]) => `<li><b>${name}</b><span>${text}</span></li>`).join('')}</ul>
          <div class="note"><b>${PRO_PRICE}, paid once.</b> ${PRO_WHERE ? `Get it at ${h.esc(PRO_WHERE)}.` : 'Coming soon to itch.io.'} Pro installs over this app and keeps your settings and pairing.</div>
          <div class="row"><button class="btn small primary" data-action="closeSheet">Close</button></div></div>`;
      },
      hidePro() {
        h.S.prefs.hidePro = true;
        h.save();
        h.render();
      }
    }
  };
};
