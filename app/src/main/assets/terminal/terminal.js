// SPDX-License-Identifier: GPL-3.0-or-later
(() => {
  const terminal = new Terminal({cursorBlink:true, fontSize:14, fontFamily:'monospace', scrollback:5000,
    allowProposedApi:false, theme:{background:'#171b22',foreground:'#e4e6eb',cursor:'#e49b77',selectionBackground:'#495263'}});
  const fit = new FitAddon.FitAddon(); terminal.loadAddon(fit); terminal.open(document.getElementById('terminal'));
  const encoder = new TextEncoder(); const pending = []; let flushing=false, ended=false, control=false;
  function base64(bytes) { let s=''; for(let i=0;i<bytes.length;i++)s+=String.fromCharCode(bytes[i]);return btoa(s); }
  function flush() {
    if(flushing || ended) return; flushing=true;
    while(pending.length) {
      const head=pending[0]; const chunk=head.bytes.subarray(head.offset,head.offset+16384);
      const count=Android.input(base64(chunk));
      if(!count) {flushing=false;setTimeout(flush,16);return;}
      head.offset+=count; if(head.offset===head.bytes.length)pending.shift();
    } flushing=false;
  }
  function input(text) {
    if(ended || !text)return;
    if(control) {control=false;Android.controlReleased();if(text.length===1)text=String.fromCharCode(text.toUpperCase().charCodeAt(0)&31);}
    pending.push({bytes:encoder.encode(text),offset:0});flush();
  }
  let reportMouse = true;
  terminal.onData(data => {
    if (!reportMouse && (/^\x1b\[<\d+;\d+;\d+[Mm]$/.test(data) || /^\x1b\[M...$/s.test(data))) return;
    input(data);
  });
  terminal.onBinary(data => { if (reportMouse) Android.input(base64(Uint8Array.from(data,c=>c.charCodeAt(0)))); });
  terminal.onResize(size=>Android.resize(size.rows,size.cols));
  new ResizeObserver(()=>{if(document.body.clientWidth>0&&document.body.clientHeight>0)fit.fit();}).observe(document.body);
  // xterm.js v6 replaces native .xterm-viewport scrolling with a wheel-driven
  // ScrollableElement; translate single-finger drags so Android touch scrolls.
  (() => {
    const target = terminal.element;
    if (!target) return;
    let touchId = null, startX = 0, startY = 0, lastY = 0, lastTime = 0;
    let dragging = false, lockedHorizontal = false, accumY = 0, velocity = 0, inertiaRaf = 0;
    function stopInertia() {
      if (inertiaRaf) { cancelAnimationFrame(inertiaRaf); inertiaRaf = 0; }
    }
    function rowHeight() {
      const screen = target.querySelector('.xterm-screen');
      if (screen && terminal.rows > 0) {
        const h = screen.clientHeight / terminal.rows;
        if (h > 0) return h;
      }
      return Math.max(12, Math.round((terminal.options.fontSize || 14) * 1.2));
    }
    function scrollSteps(steps, x, y) {
      if (!steps) return false;
      const mouseTracking = terminal.modes.mouseTrackingMode !== 'none' && reportMouse;
      if (mouseTracking) {
        target.dispatchEvent(new WheelEvent('wheel', {
          deltaY: steps * 40, deltaMode: 0, clientX: x, clientY: y, bubbles: true, cancelable: true
        }));
        return true;
      }
      const buf = terminal.buffer.active;
      if (buf.type === 'alternate') {
        const prefix = terminal.modes.applicationCursorKeysMode ? '\x1bO' : '\x1b[';
        const seq = prefix + (steps < 0 ? 'A' : 'B');
        input(seq.repeat(Math.min(Math.abs(steps), 16)));
        return true;
      }
      const before = buf.viewportY;
      terminal.scrollLines(steps);
      return buf.viewportY !== before;
    }
    function findTouch(list, id) {
      for (let i = 0; i < list.length; i++) if (list[i].identifier === id) return list[i];
      return null;
    }
    target.addEventListener('touchstart', e => {
      stopInertia();
      if (e.touches.length !== 1) { touchId = null; dragging = false; return; }
      const t = e.touches[0];
      touchId = t.identifier;
      startX = t.clientX; startY = lastY = t.clientY;
      lastTime = performance.now();
      dragging = false; lockedHorizontal = false; accumY = 0; velocity = 0;
    }, { passive: true });
    target.addEventListener('touchmove', e => {
      if (touchId === null || e.touches.length !== 1 || lockedHorizontal) return;
      const t = findTouch(e.touches, touchId);
      if (!t) return;
      if (!dragging) {
        const dx = Math.abs(t.clientX - startX), dy = Math.abs(t.clientY - startY);
        if (dx < 8 && dy < 8) return;
        if (dx > dy) { lockedHorizontal = true; touchId = null; return; }
        dragging = true; lastY = t.clientY; lastTime = performance.now();
      }
      e.preventDefault();
      const now = performance.now(), dt = Math.max(1, now - lastTime);
      const dy = lastY - t.clientY;
      lastY = t.clientY; lastTime = now;
      velocity = 0.7 * velocity + 0.3 * (dy / dt);
      const lh = rowHeight();
      accumY += dy;
      const steps = Math.trunc(accumY / lh);
      if (steps !== 0) { accumY -= steps * lh; scrollSteps(steps, t.clientX, t.clientY); }
    }, { passive: false });
    function endTouch(e) {
      if (touchId === null) return;
      const ended = findTouch(e.changedTouches, touchId);
      if (!ended) return;
      const wasDragging = dragging;
      const cx = ended.clientX, cy = ended.clientY;
      touchId = null; dragging = false;
      if (!wasDragging) return;
      e.preventDefault();
      if (terminal.modes.mouseTrackingMode !== 'none' && reportMouse) return;
      if (terminal.buffer.active.type !== 'normal' || Math.abs(velocity) < 0.15) return;
      let lastFrame = performance.now();
      const stepInertia = now => {
        const dt = Math.min(48, Math.max(1, now - lastFrame));
        lastFrame = now;
        velocity *= Math.pow(0.92, dt / 16);
        if (Math.abs(velocity) < 0.03) { inertiaRaf = 0; return; }
        accumY += velocity * dt;
        const lh = rowHeight();
        const steps = Math.trunc(accumY / lh);
        if (steps !== 0) {
          accumY -= steps * lh;
          if (!scrollSteps(steps, cx, cy)) { inertiaRaf = 0; return; }
        }
        inertiaRaf = requestAnimationFrame(stepInertia);
      };
      inertiaRaf = requestAnimationFrame(stepInertia);
    }
    target.addEventListener('touchend', endTouch, { passive: false });
    target.addEventListener('touchcancel', endTouch, { passive: false });
  })();
  window.trames={
    write(data){terminal.write(Uint8Array.from(atob(data),c=>c.charCodeAt(0)),()=>Android.drained());},
    extended(key) {
      const app = terminal.modes.applicationCursorKeysMode;
      const sequence = {ins:'\x1b[2~', home:app?'\x1bOH':'\x1b[H', pgup:'\x1b[5~',
        '⌦':'\x1b[3~', end:app?'\x1bOF':'\x1b[F', pgdn:'\x1b[6~'};
      input(sequence[key] || key);
    },
    mouse(enabled){reportMouse=enabled;},key:input,paste:text=>terminal.paste(text),selection:()=>terminal.getSelection(),
    text(){const buffer=terminal.buffer.active;const lines=[];for(let row=buffer.viewportY;row<buffer.viewportY+terminal.rows;row++)lines.push(buffer.getLine(row)?.translateToString(true)||'');return lines.join('\n');},
    size(){return {rows:terminal.rows,columns:terminal.cols};},
    control(){control=!control;return control;},focus(){terminal.focus();},
    font(size){terminal.options.fontSize=size;fit.fit();},
    end(){ended=true;pending.length=0;},
    fit(){fit.fit();}
  };
  Android.ready();
})();
