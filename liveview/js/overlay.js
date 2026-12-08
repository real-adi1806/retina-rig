/* Draws guidance on the display canvas. Namespace: window.LV.overlay */
(function (g) {
  'use strict';
  const LV = (g.LV = g.LV || {});
  let vesselCanvas = null;

  function arrow(ctx, x0, y0, x1, y1, color, width) {
    const ang = Math.atan2(y1 - y0, x1 - x0), head = 14;
    ctx.strokeStyle = color; ctx.fillStyle = color; ctx.lineWidth = width;
    ctx.beginPath(); ctx.moveTo(x0, y0); ctx.lineTo(x1, y1); ctx.stroke();
    ctx.beginPath(); ctx.moveTo(x1, y1);
    ctx.lineTo(x1 - head * Math.cos(ang - 0.4), y1 - head * Math.sin(ang - 0.4));
    ctx.lineTo(x1 - head * Math.cos(ang + 0.4), y1 - head * Math.sin(ang + 0.4));
    ctx.closePath(); ctx.fill();
  }

  function label(ctx, text, x, y, color) {
    ctx.font = '600 15px -apple-system, Helvetica, Arial, sans-serif';
    const wd = ctx.measureText(text).width;
    ctx.fillStyle = 'rgba(0,0,0,0.65)';
    ctx.fillRect(x - 4, y - 14, wd + 8, 20);
    ctx.fillStyle = color; ctx.fillText(text, x, y);
  }

  function dirWords(dx, dy) {
    const parts = [];
    if (Math.abs(dx) > 0.03) parts.push((dx > 0 ? 'right ' : 'left ') + Math.round(Math.abs(dx) * 100) + '%');
    if (Math.abs(dy) > 0.03) parts.push((dy > 0 ? 'down ' : 'up ') + Math.round(Math.abs(dy) * 100) + '%');
    return parts.join(', ');
  }

  function drawVessels(ctx, mask, aw, ah, cw, ch) {
    if (!vesselCanvas || vesselCanvas.width !== aw || vesselCanvas.height !== ah) {
      vesselCanvas = document.createElement('canvas');
      vesselCanvas.width = aw; vesselCanvas.height = ah;
    }
    const vctx = vesselCanvas.getContext('2d');
    const im = vctx.createImageData(aw, ah);
    for (let i = 0; i < aw * ah; i++) {
      if (mask[i]) { const p = i * 4; im.data[p] = 0; im.data[p + 1] = 230; im.data[p + 2] = 255; im.data[p + 3] = 210; }
    }
    vctx.putImageData(im, 0, 0);
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(vesselCanvas, 0, 0, cw, ch);
    ctx.imageSmoothingEnabled = true;
  }

  /** res: analysis result (analysis pixels). cw, ch: display canvas size. */
  LV.overlay = function (ctx, res, cw, ch, opts) {
    if (!res || !res.field) return;
    const k = cw / res.w;
    if (opts.vessels && res.vessels) drawVessels(ctx, res.vessels, res.w, res.h, cw, ch);
    const f = res.field;
    if (!f.found) return;
    const fx = f.cx * k, fy = f.cy * k, fr = f.r * k;
    if (opts.guides) {
      const col = res.checks && res.checks.centre ? '#3fb950' : '#e3b341';
      ctx.lineWidth = 2; ctx.strokeStyle = col;
      ctx.beginPath(); ctx.arc(fx, fy, fr, 0, Math.PI * 2); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(fx - 14, fy); ctx.lineTo(fx + 14, fy); ctx.moveTo(fx, fy - 14); ctx.lineTo(fx, fy + 14); ctx.stroke();
      const cx0 = cw / 2, cy0 = ch / 2;
      ctx.strokeStyle = 'rgba(255,255,255,0.45)'; ctx.lineWidth = 1;
      ctx.beginPath(); ctx.moveTo(cx0 - 22, cy0); ctx.lineTo(cx0 + 22, cy0); ctx.moveTo(cx0, cy0 - 22); ctx.lineTo(cx0, cy0 + 22); ctx.stroke();
      const off = f.offset;
      if (off && off.dist > 0.12) {
        arrow(ctx, cx0, cy0, fx, fy, '#e3b341', 3);
        label(ctx, 'Move: field is ' + dirWords(off.dx, off.dy) + ' of centre. Aim towards the arrow.', 14, ch - 14, '#e3b341');
      }
    }
    if (opts.disc && res.disc && res.disc.found) {
      const dx = res.disc.x * k, dy = res.disc.y * k, dr = LV.analyserConfig.discDrawRadius * fr;
      ctx.strokeStyle = '#ff7b72'; ctx.lineWidth = 2;
      ctx.beginPath(); ctx.arc(dx, dy, dr, 0, Math.PI * 2); ctx.stroke();
      label(ctx, 'Optic disc (estimate)', dx + dr + 6, dy + 5, '#ff7b72');
    }
  };
})(window);
