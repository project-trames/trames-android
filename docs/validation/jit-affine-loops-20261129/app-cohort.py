from pathlib import Path
import subprocess,json,time,shutil,hashlib
r=Path(__file__).resolve().parent
ssh=['ssh','-F','/Users/main/dev/trames/target/local-ci/lima/linux/ssh.config','lima-linux']
old='/mnt/trames-output/host-cost-20261129'
new='/mnt/trames-output/affine-loop-20261129'
shutil.copy2(r.parent/'affine-loop-linux-target/release/examples/host-cost-app',r/'host-app-jit')
lanes=[('native-before','python3 '+old+'/native-gzip.py'),('baseline-jit','taskset -c 2 '+old+'/host-app-jit '+old+'/fixture.tar.gz e3e403c21642bfa76d9ab746e6e729f3b9c80c332168ea12367f37b83d69db91'),('candidate-jit','taskset -c 2 '+new+'/host-app-jit '+old+'/fixture.tar.gz e3e403c21642bfa76d9ab746e6e729f3b9c80c332168ea12367f37b83d69db91'),('interpreter','taskset -c 2 '+old+'/host-app-interpreter '+old+'/fixture.tar.gz e3e403c21642bfa76d9ab746e6e729f3b9c80c332168ea12367f37b83d69db91'),('native-after','python3 '+old+'/native-gzip.py')]
records=[]
for label,command in lanes:
 start=time.monotonic_ns();out=subprocess.run(ssh+[command],text=True,capture_output=True,timeout=600)
 (r/('gzip-'+label+'.json')).write_text(out.stdout);(r/('gzip-'+label+'.log')).write_text(out.stderr)
 assert out.returncode==0,(label,out.stderr,out.stdout)
 records.append({'lane':label,'host_wall_ns':time.monotonic_ns()-start});print('completed',label,flush=True)
 (r/'app-progress.json').write_text(json.dumps(records))
(r/'app-controller.json').write_text(json.dumps({'records':records,'candidate_binary_sha256':hashlib.sha256((r/'host-app-jit').read_bytes()).hexdigest(),'baseline_binary_sha256':hashlib.sha256((r.parent/'host-cost-20261129/host-app-jit').read_bytes()).hexdigest()},indent=2)+'\n')
