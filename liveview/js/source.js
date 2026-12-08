/* Video and image sources: camera, video file, image file, test feed. Namespace: window.LV.source */
(function (g) {
  'use strict';
  const LV = (g.LV = g.LV || {});
  const video = document.createElement('video');
  video.muted = true; video.playsInline = true; video.loop = true;
  const imgEl = new Image();
  const S = { kind: 'none', label: 'No source', video, img: imgEl, stream: null, url: null, ready: false };
  LV.source = S;

  function stopAll() {
    if (S.stream) { S.stream.getTracks().forEach((t) => t.stop()); S.stream = null; }
    if (S.url) { URL.revokeObjectURL(S.url); S.url = null; }
    video.pause(); video.removeAttribute('src'); video.srcObject = null; video.load();
    S.ready = false;
  }

  S.drawable = function () {
    if (S.kind === 'image') return S.ready ? { el: imgEl, w: imgEl.naturalWidth, h: imgEl.naturalHeight } : null;
    if (S.kind === 'none') return null;
    return video.readyState >= 2 && video.videoWidth ? { el: video, w: video.videoWidth, h: video.videoHeight } : null;
  };

  function whenPlaying() {
    return new Promise((resolve, reject) => {
      const done = () => { video.removeEventListener('loadeddata', done); resolve(); };
      video.addEventListener('loadeddata', done);
      video.addEventListener('error', () => reject(new Error('This video could not be decoded by the browser.')), { once: true });
    });
  }

  S.listCameras = async function () {
    const devs = (await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === 'videoinput');
    return devs.map((d, i) => ({ id: d.deviceId, label: d.label || 'Camera ' + (i + 1) }));
  };

  S.useCamera = async function (deviceId) {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) throw new Error('Camera access needs http://localhost or https. Use the start script.');
    stopAll();
    const constraints = { video: deviceId ? { deviceId: { exact: deviceId }, width: { ideal: 1920 }, height: { ideal: 1080 } } : { width: { ideal: 1920 }, height: { ideal: 1080 } }, audio: false };
    S.stream = await navigator.mediaDevices.getUserMedia(constraints);
    video.srcObject = S.stream; video.loop = false;
    const p = whenPlaying(); await video.play(); await p;
    S.kind = 'camera';
    S.label = (S.stream.getVideoTracks()[0] || {}).label || 'Camera';
    S.ready = true;
  };

  S.useVideoUrl = async function (url, label, kind, ownUrl) {
    stopAll();
    if (ownUrl) S.url = url;
    video.loop = true; video.src = url;
    const p = whenPlaying(); await video.play(); await p;
    S.kind = kind || 'video'; S.label = label; S.ready = true;
  };

  S.useVideoFile = (file) => S.useVideoUrl(URL.createObjectURL(file), file.name, 'video', true);
  S.useTestFeed = () => S.useVideoUrl('test/test-feed.webm', 'Test feed (generated, model eye simulation)', 'testfeed', false);

  S.useImageFile = function (file) {
    stopAll();
    S.url = URL.createObjectURL(file);
    return new Promise((resolve, reject) => {
      imgEl.onload = () => { S.kind = 'image'; S.label = file.name; S.ready = true; resolve(); };
      imgEl.onerror = () => reject(new Error('This image could not be opened.'));
      imgEl.src = S.url;
    });
  };
})(window);
