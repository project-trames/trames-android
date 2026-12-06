import os,subprocess,time,signal,json
from pathlib import Path
root=Path.cwd().resolve();out=(root/'docker-debug.log').open('wb')
p=subprocess.Popen(['/usr/sbin/dockerd','--debug'],stdout=out,stderr=subprocess.STDOUT,start_new_session=True)
try:
 time.sleep(10)
 procs=[]
 for d in Path('/proc').iterdir():
  if not d.name.isdigit():continue
  try:
   cmd=(d/'cmdline').read_bytes().replace(b'\0',b' ').decode(errors='replace')
   procs.append({'pid':int(d.name),'cmd':cmd})
  except OSError:pass
 (root/'processes.json').write_text(json.dumps(procs,indent=2))
 targets=[r['pid'] for r in procs if r['cmd'].split() and Path(r['cmd'].split()[0]).name=='containerd' and '/docker/' in r['cmd']]
 for pid in targets:os.kill(pid,signal.SIGQUIT)
 time.sleep(2)
finally:
 try:os.killpg(p.pid,signal.SIGKILL)
 except ProcessLookupError:pass
 try:p.wait(timeout=5)
 except subprocess.TimeoutExpired:pass
 out.close()
 shared=Path('/mnt/Android/Shared');shared.mkdir(parents=True,exist_ok=True)
 (shared/'docker-startup-debug.log').write_bytes((root/'docker-debug.log').read_bytes())
