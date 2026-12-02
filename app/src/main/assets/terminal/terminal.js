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
