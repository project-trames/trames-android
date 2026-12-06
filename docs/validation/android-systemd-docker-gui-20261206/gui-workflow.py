import os,sys,time,subprocess,json,struct
from pathlib import Path
from PIL import Image
root=Path.cwd().resolve();(root/'firefox-profile').mkdir();env=dict(os.environ,DISPLAY=':99',HOME='/root')
children=[]
def start(argv,name):
 f=(root/(name+'.log')).open('wb');p=subprocess.Popen(argv,env=env,stdout=f,stderr=subprocess.STDOUT,start_new_session=True);children.append(p);return p
def run(argv):return subprocess.check_output(argv,env=env,stderr=subprocess.STDOUT).decode().strip()
def wait(check,timeout,label):
 until=time.monotonic()+timeout
 while time.monotonic()<until:
  if check():return
  time.sleep(.2)
 raise RuntimeError('Timed out: '+label)
(root/'index.html').write_text('''<!doctype html><meta charset=utf-8><title>TRAMES_RENDER_ACCEPTANCE</title>
<style>body{margin:0;background:#18334c;color:white;font:24px sans-serif}header{padding:30px;background:#237c5f}main{padding:30px}input{font:24px sans-serif;width:500px;padding:12px}canvas{display:block;margin-top:25px;background:white}</style>
<header>Trames Linux Firefox — Android graphical acceptance</header><main><p>Real X11 window, JavaScript, canvas and keyboard input</p><input autofocus id=entry placeholder="Type here" oninput="fetch('/input',{method:'POST',body:this.value})"><canvas id=c width=600 height=220></canvas></main>
<script>let x=c.getContext('2d');x.fillStyle='#dc553b';x.fillRect(20,20,160,160);x.fillStyle='#238b60';x.fillRect(210,20,160,160);x.fillStyle='#2f70c8';x.fillRect(400,20,160,160);fetch('/ready',{method:'POST',body:'ready'});</script>''')
(root/'server.py').write_text('''from http.server import HTTPServer, SimpleHTTPRequestHandler
from pathlib import Path
class Handler(SimpleHTTPRequestHandler):
 def do_POST(self):
  data=self.rfile.read(int(self.headers.get('Content-Length','0')))
  Path('ready' if self.path=='/ready' else 'input').write_bytes(data)
  self.send_response(200);self.end_headers();self.wfile.write(b'ok')
 def do_GET(self):
  if self.path=='/state':
   self.send_response(200);self.end_headers();self.wfile.write(Path('input').read_bytes() if Path('input').exists() else b'');return
  super().do_GET()
HTTPServer(('127.0.0.1',6081),Handler).serve_forever()
''')
def capture(name):
 run(['xwd','-root','-silent','-out',str(root/'desktop.xwd')])
 data=(root/'desktop.xwd').read_bytes();h=struct.unpack('>25I',data[:100]);assert (h[4],h[5],h[11])==(1024,768,32)
 pixels=data[h[0]+12*h[19]:];image=Image.frombytes('RGB',(h[4],h[5]),pixels,'raw','BGRX' if h[7]==0 else 'XRGB',h[12],1)
 assert len(image.getcolors(1024*768))>100,'blank desktop'
 shared=Path('/mnt/Android/Shared');shared.mkdir(parents=True,exist_ok=True);image.save(shared/name)
 return image
try:
 Path('/tmp/.X99-lock').unlink(missing_ok=True);Path('/tmp/.X11-unix/X99').unlink(missing_ok=True)
 start(['/usr/bin/Xvfb',':99','-screen','0','1024x768x24','-nolisten','tcp','-ac'],'xvfb')
 wait(lambda:subprocess.run(['xdpyinfo'],env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0,30,'X display')
 start(['/usr/bin/openbox'],'openbox')
 start(['/usr/bin/xterm','-title','TRAMES_XTERM_ACCEPTANCE','-geometry','80x18+20+20','-e','/bin/sh','-c','printf ready > '+str(root/'xterm-ready')+'; exec /bin/sh -i'],'xterm')
 wait(lambda:(root/'xterm-ready').exists(),30,'xterm shell readiness')
 wid=run(['xdotool','search','--sync','--name','TRAMES_XTERM_ACCEPTANCE']).splitlines()[0]
 run(['xdotool','windowactivate','--sync',wid]);run(['xdotool','type','--clearmodifiers','printf XTERM_INPUT_OK > '+str(root/'xterm-input')]);run(['xdotool','key','Return'])
 wait(lambda:(root/'xterm-input').exists(),20,'xterm keyboard input');assert (root/'xterm-input').read_text()=='XTERM_INPUT_OK'
 start([sys.executable,'-u',str(root/'server.py')],'http')
 start(['/usr/bin/x11vnc','-display',':99','-localhost','-rfbport','5900','-forever','-shared','-nopw'],'vnc')
 start(['/usr/bin/websockify','--web=/usr/share/novnc','127.0.0.1:6080','127.0.0.1:5900'],'websockify')
 start(['/usr/bin/firefox-esr','--no-remote','--profile',str(root/'firefox-profile'),'http://127.0.0.1:6081/'],'firefox')
 wait(lambda:(root/'ready').exists(),150,'Firefox JavaScript and canvas page')
 wid=run(['xdotool','search','--sync','--name','TRAMES_RENDER_ACCEPTANCE']).splitlines()[0]
 run(['xdotool','windowactivate','--sync',wid]);run(['xdotool','type','--clearmodifiers','xdotool-ok'])
 wait(lambda:(root/'input').exists() and (root/'input').read_text()=='xdotool-ok',20,'Firefox input and HTTP POST')
 image=capture('android-gui-desktop.png')
 (root/'gui.result').write_text('gui: ok\n')
 (root/'gui-details.json').write_text(json.dumps({'xterm_input':'XTERM_INPUT_OK','firefox_input':'xdotool-ok','size':image.size,'processes':[p.pid for p in children]}))
except:
 try:capture('android-gui-failure.png')
 except Exception:pass
 for p in children:
  try:os.killpg(p.pid,9)
  except ProcessLookupError:pass
 raise
