/* Capture (PNG + JSON), auto-capture best-of-5-seconds, and recording. Namespace: window.LV.capture */
(function (g) {
  'use strict';
  const LV = (g.LV = g.LV || {});
  const WINDOW_MS = 5000, MAX_KEPT = 10;
  const cand = []; // monotonic: scores strictly decreasing from oldest to newest
  let recorder = null, chunks = [];

  function stamp() { return new Date().toISOString().replace(/[-:]/g, '').replace(/\..*/, '').replace('T', '-'); }
  function download(blob, name) {
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob); a.download = name;
    document.body.appendChild(a); a.click(); a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000);
  }
  function copyCanvas(src) {
    const c = document.createElement('canvas');
    c.width = src.width; c.height = src.height;
    c.getContext('2d').drawImage(src, 0, 0);
    return c;
  }

  /** Offer a frame to the rolling window. Keeps the best frame of the last 5 seconds. */
  function offer(rawCanvas, metrics, now) {
    while (cand.length && now - cand[0].t > WINDOW_MS) cand.shift();
    while (cand.length && cand[cand.length - 1].score <= metrics.quality) cand.pop();
    cand.push({ t: now, score: metrics.quality, canvas: copyCanvas(rawCanvas), metrics });
    while (cand.length > MAX_KEPT) cand.splice(1, 1);
  }
  function best(now) {
    while (cand.length && now - cand[0].t > WINDOW_MS) cand.shift();
    return cand.length ? cand[0] : null;
  }

  function save(canvas, metrics, extra) {
    const base = 'retina-' + stamp() + '-q' + metrics.quality;
    canvas.toBlob((b) => download(b, base + '.png'), 'image/png');
    const json = Object.assign({ saved: new Date().toISOString(), note: 'Model eye bench test. Not a medical device. Image-quality metrics only.', imageFile: base + '.png' }, extra, { metrics });
    download(new Blob([JSON.stringify(json, null, 2)], { type: 'application/json' }), base + '.json');
    return base;
  }

  function startRecording(canvas) {
    const types = ['video/webm;codecs=vp9', 'video/webm;codecs=vp8', 'video/webm'];
    const type = types.find((t) => g.MediaRecorder && MediaRecorder.isTypeSupported(t));
    if (!type) throw new Error('This browser cannot record video.');
    chunks = [];
    recorder = new MediaRecorder(canvas.captureStream(30), { mimeType: type, videoBitsPerSecond: 6e6 });
    recorder.ondataavailable = (e) => { if (e.data.size) chunks.push(e.data); };
    recorder.onstop = () => { download(new Blob(chunks, { type: 'video/webm' }), 'retina-liveview-' + stamp() + '.webm'); recorder = null; };
    recorder.start(250);
  }
  function stopRecording() { if (recorder && recorder.state !== 'inactive') recorder.stop(); }

  LV.capture = { offer, best, save, startRecording, stopRecording, isRecording: () => !!recorder, windowMs: WINDOW_MS };
})(window);
