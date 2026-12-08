/* Wiring: frame loop, UI, window.liveview. */
(function (g) {
  'use strict';
  const LV = g.LV, S = LV.source, $ = (id) => document.getElementById(id);
  const MAX_W = 1280, ANALYSIS_W = 384, AUTO_MIN_QUALITY = 70, AUTO_GAP_MS = 5000;

  const view = $('view'), vctx = view.getContext('2d');
  const raw = document.createElement('canvas'), rctx = raw.getContext('2d', { willReadFrequently: true });
  const small = document.createElement('canvas'), sctx = small.getContext('2d', { willReadFrequently: true });
  const analyser = LV.createAnalyser();
  LV.analyserConfig = analyser.config;

  let latest = null, lastAutoSave = 0, fpsFrames = 0, fpsT0 = performance.now(), fps = 0, busyMs = 0;
  const opt = (id) => $(id).checked;

  function showError(msg) { $('sourceInfo').textContent = msg; $('sourceInfo').style.color = '#f85149'; }
  function setInfo(msg) { $('sourceInfo').textContent = msg; $('sourceInfo').style.color = ''; }

  /** Draw the current source (flipped if asked) onto the raw canvas. Returns false if no frame. */
  function grab() {
    const d = S.drawable();
    if (!d) return false;
    const sc = Math.min(1, MAX_W / d.w), cw = Math.round(d.w * sc), ch = Math.round(d.h * sc);
    if (raw.width !== cw || raw.height !== ch) { raw.width = cw; raw.height = ch; view.width = cw; view.height = ch; }
    rctx.setTransform(1, 0, 0, 1, 0, 0);
    if (opt('optFlip')) { rctx.translate(cw, ch); rctx.rotate(Math.PI); }
    rctx.drawImage(d.el, 0, 0, cw, ch);
    rctx.setTransform(1, 0, 0, 1, 0, 0);
    return true;
  }

  function process(t) {
    if (!grab()) return null;
    const t0 = performance.now();
    const aw = ANALYSIS_W, ah = Math.max(64, Math.round((raw.height * aw) / raw.width));
    if (small.width !== aw || small.height !== ah) { small.width = aw; small.height = ah; }
    sctx.drawImage(raw, 0, 0, aw, ah);
    const res = analyser.analyse(sctx.getImageData(0, 0, aw, ah), { vessels: opt('optVessels') });
    vctx.drawImage(raw, 0, 0);
    LV.overlay(vctx, res, view.width, view.height, { guides: opt('optGuides'), disc: opt('optDisc'), vessels: opt('optVessels') });
    busyMs = busyMs * 0.9 + (performance.now() - t0) * 0.1;
    latest = toMetrics(res, t);
    if (opt('optAuto') && res.field.found) LV.capture.offer(raw, latest, t);
    maybeAutoSave(t);
    return latest;
  }

  function toMetrics(res, t) {
    const k = raw.width / res.w, f = res.field;
    const m = {
      time: t, mediaTime: S.kind === 'camera' || S.kind === 'image' ? null : S.video.currentTime,
      source: { kind: S.kind, label: S.label, flip180: opt('optFlip'), width: raw.width, height: raw.height },
      field: f.found ? { found: true, cx: f.cx * k, cy: f.cy * k, r: f.r * k, clipped: f.clipped, circular: f.circular,
        offsetX: f.offset ? f.offset.dx : null, offsetY: f.offset ? f.offset.dy : null, offsetDist: f.offset ? f.offset.dist : null } : { found: false },
      focus: { raw: res.focus.raw, smooth: res.focus.smooth, best: res.focus.best, relative: res.focus.rel, sweepSeen: !!res.focus.sweepSeen },
      exposure: res.exposure.mean, glare: { fraction: res.glare.fraction, warn: res.glare.warn },
      disc: res.disc && res.disc.found ? { found: true, x: res.disc.x * k, y: res.disc.y * k, contrast: res.disc.contrast } : { found: false, contrast: res.disc ? res.disc.contrast : null },
      quality: res.quality, ready: res.ready, checks: res.checks || null, warnings: res.warnings.slice(),
    };
    updateUi(res, m);
    return m;
  }

  function setBar(fillId, frac, color) { const e = $(fillId); e.style.width = Math.round(100 * Math.max(0, Math.min(1, frac))) + '%'; e.style.background = color || ''; }

  function updateUi(res, m) {
    $('scoreNum').textContent = m.quality;
    $('readyTag').textContent = m.ready ? 'Ready' : 'Not ready';
    $('readyTag').className = 'tag' + (m.ready ? ' ready' : '');
    const chip = $('chip');
    chip.textContent = m.ready ? 'Ready' : res.field.found ? 'Adjusting' : 'No field found';
    chip.className = 'chip ' + (m.ready ? 'chip-ready' : res.field.found ? 'chip-warn' : 'chip-bad');
    const ul = $('warnings'); ul.textContent = '';
    m.warnings.forEach((w) => { const li = document.createElement('li'); li.textContent = w; ul.appendChild(li); });
    const f = res.focus;
    if (f.raw !== null) {
      const rel = f.rel || 0;
      setBar('focusFill', rel, rel >= analyser.config.focusReady ? '#3fb950' : '#58a6ff');
      $('focusBest').style.left = '100%';
      $('focusText').textContent = 'Now ' + f.raw.toFixed(1) + ', best ' + f.best.toFixed(1) + ' (' + Math.round(rel * 100) + '% of best)';
    } else { setBar('focusFill', 0); $('focusText').textContent = '-'; }
    if (res.exposure.mean !== null) {
      const e = res.exposure.mean;
      setBar('expoFill', e, res.checks && res.checks.exposure ? '#3fb950' : '#d29922');
      $('expoText').textContent = 'Mean brightness ' + Math.round(e * 100) + '% (good: 25 to 65%)';
    } else { setBar('expoFill', 0); $('expoText').textContent = '-'; }
    if (res.glare.fraction !== null) {
      setBar('glareFill', res.glare.fraction / analyser.config.glareZero, res.glare.warn ? '#f85149' : '#3fb950');
      $('glareText').textContent = (res.glare.fraction * 100).toFixed(2) + '% of the field is near white' + (res.glare.warn ? ' (too much)' : '');
    } else { setBar('glareFill', 0); $('glareText').textContent = '-'; }
    $('fieldText').textContent = res.field.found
      ? 'Radius ' + Math.round(m.field.r) + ' px, centre offset ' + Math.round(res.field.offset.dist * 100) + '% of radius' + (res.field.clipped ? ', cut by frame edge' : '')
      : 'Not found';
    $('discText').textContent = res.disc && res.disc.found ? 'Found (contrast ' + Math.round(res.disc.contrast * 100) + '%). An estimate only.' : 'Not found (needs a clear bright patch)';
  }

  function maybeAutoSave(t) {
    if (!opt('optAuto') || !latest || !latest.ready || latest.quality < AUTO_MIN_QUALITY) return;
    if (t - lastAutoSave < AUTO_GAP_MS) return;
    const c = LV.capture.best(t);
    if (!c) return;
    lastAutoSave = t;
    const base = LV.capture.save(c.canvas, c.metrics, { mode: 'auto' });
    $('captureInfo').textContent = 'Auto-captured ' + base + ' (quality ' + c.metrics.quality + ').';
  }

  function doCapture() {
    if (!latest) { $('captureInfo').textContent = 'No frame to capture yet.'; return; }
    const t = performance.now();
    const c = opt('optAuto') ? LV.capture.best(t) : null;
    const base = c ? LV.capture.save(c.canvas, c.metrics, { mode: 'best-of-5s' }) : LV.capture.save(raw, latest, { mode: 'manual' });
    $('captureInfo').textContent = 'Saved ' + base + ' (PNG without overlays, plus JSON).';
  }

  function loop(t) {
    if (S.kind !== 'none') {
      process(t);
      fpsFrames++;
      if (t - fpsT0 >= 1000) { fps = (fpsFrames * 1000) / (t - fpsT0); fpsFrames = 0; fpsT0 = t; $('fpsText').textContent = fps.toFixed(0) + ' fps, analysis ' + busyMs.toFixed(1) + ' ms per frame'; }
    }
    requestAnimationFrame(loop);
  }

  async function startSource(fn, okMsg) {
    try {
      $('placeholder').classList.add('hidden');
      analyser.reset();
      await fn();
      setInfo((okMsg || 'Source') + ': ' + S.label);
    } catch (e) { showError(e.message || String(e)); }
  }

  async function fillCameras(selectId) {
    try {
      const cams = await S.listCameras(), sel = $('cameraSelect');
      sel.textContent = '';
      cams.forEach((c) => { const o = document.createElement('option'); o.value = c.id; o.textContent = c.label; if (c.id === selectId) o.selected = true; sel.appendChild(o); });
    } catch (e) { /* the list stays as it was */ }
  }

  $('btnCamera').onclick = async () => {
    await startSource(() => S.useCamera($('cameraSelect').value || undefined), 'Camera');
    fillCameras(S.stream && S.stream.getVideoTracks()[0] ? S.stream.getVideoTracks()[0].getSettings().deviceId : null);
  };
  $('cameraSelect').onchange = () => startSource(() => S.useCamera($('cameraSelect').value || undefined), 'Camera');
  $('btnTest').onclick = () => startSource(() => S.useTestFeed(), 'Test feed');
  $('btnVideo').onclick = () => $('fileVideo').click();
  $('btnImage').onclick = () => $('fileImage').click();
  $('fileVideo').onchange = (e) => { const f = e.target.files[0]; if (f) startSource(() => S.useVideoFile(f), 'Video'); };
  $('fileImage').onchange = (e) => { const f = e.target.files[0]; if (f) startSource(() => S.useImageFile(f), 'Image'); };
  $('btnReset').onclick = () => { analyser.reset(); $('captureInfo').textContent = 'Session best reset.'; };
  $('btnCapture').onclick = doCapture;
  $('btnRecord').onclick = () => {
    const b = $('btnRecord');
    try {
      if (LV.capture.isRecording()) { LV.capture.stopRecording(); b.textContent = 'Record'; b.classList.remove('rec'); }
      else { LV.capture.startRecording(view); b.textContent = 'Stop recording'; b.classList.add('rec'); }
    } catch (e) { $('captureInfo').textContent = e.message; }
  };
  if (navigator.mediaDevices && navigator.mediaDevices.enumerateDevices) fillCameras(null);

  /** Test hooks. analyseNow() analyses the current frame synchronously. */
  g.liveview = {
    metrics: () => latest,
    analyseNow: () => process(performance.now()),
    resetSession: () => analyser.reset(),
    source: S,
  };
  requestAnimationFrame(loop);
})(window);
