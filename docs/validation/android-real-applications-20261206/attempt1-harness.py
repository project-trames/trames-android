#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Execute existing CLI workflows through a real Android product Session/PTY."""
import argparse, base64, hashlib, json, re, shlex, subprocess, textwrap, uuid
from pathlib import Path

GUEST = r'''
import base64, hashlib, json, os, pathlib, subprocess, time
root = pathlib.Path(__file__).parent
manifest = json.loads((root/'manifest.json').read_text())
rows = []
versions = subprocess.check_output(['dpkg-query','-W','-f=${Package}=${Version}\\n'])
print('PACKAGE_PAYLOAD '+base64.b64encode(versions).decode(),flush=True)
work = pathlib.Path('/work')
assert not work.exists() and not work.is_symlink(), '/work already exists; refusing to change user files'
env = dict(PATH='/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin',LANG='C',LC_ALL='C',TZ='UTC',HOME='/work',TMPDIR='/tmp',PYTHONHASHSEED='0')
for case in manifest['cases']:
    folder = root/case['id']; folder.mkdir()
    row = dict(id=case['id'], status='not_run', artifacts={})
    missing = [p for p in case['requires'] if not os.access(p, os.X_OK)]
    begin = time.monotonic()
    if missing:
        row.update(status='blocked', missing=missing, exit_code=None, stdout='', stderr='')
    else:
        work.symlink_to(folder, target_is_directory=True)
        process = None
        try:
            process = subprocess.Popen(['/bin/sh','-ec',case['script']],cwd='/work',env=env,stdin=subprocess.DEVNULL,stdout=subprocess.PIPE,stderr=subprocess.PIPE,start_new_session=True)
            try:
                out, err = process.communicate(timeout=case.get('timeout',30))
                row.update(status='completed',exit_code=process.returncode)
            except subprocess.TimeoutExpired:
                row.update(status='timed_out',exit_code=None)
                os.killpg(process.pid,9)
                out, err = process.communicate()
            row.update(stdout=base64.b64encode(out).decode(),stderr=base64.b64encode(err).decode())
            (folder/'stdout').write_bytes(out); (folder/'stderr').write_bytes(err)
            for name in case.get('artifacts',[]):
                p = pathlib.Path(name)
                if p.is_file() and not p.is_symlink():
                    row['artifacts'][name] = base64.b64encode(p.read_bytes()).decode()
        except Exception as e:
            row.update(status='infrastructure_error',error=str(e))
        finally:
            if process is not None:
                try: os.killpg(process.pid,9)
                except ProcessLookupError: pass
            work.unlink()
    row['seconds'] = time.monotonic()-begin
    rows.append(row)
    (root/'results.json').write_text(json.dumps(rows))
    print('CASE_PROGRESS '+json.dumps({k:row[k] for k in ['id','status','seconds']}),flush=True)
print('RESULT_PAYLOAD '+base64.b64encode((root/'results.json').read_bytes()).decode(),flush=True)
'''
EXPECTED = {
 'shell.pipeline':{'/work/sorted':b'apple\npear\n'},
 'coreutils.files':{'/work/data/moved':b'payload\n'},
 'archive.roundtrip':{'/work/restored/source/value':b'archive payload\n'},
 'hash.base64':{'/work/decoded':b'abc'},
 'python.stdlib':{'/work/data.json':b'{"answer": 42}'},
 'git.local-workflow':{'/work/clone/file':b'tracked payload\nfeature\n'},
 'curl.file-transfer':{'/work/downloaded':b'curl file payload\n'},
 'node.workers':{'/work/node.txt':b'node payload'},
 'build.gcc-make':{'/work/result':b'compiled: ok\n'},
}

def upload(path, data):
    payload='\n'.join(textwrap.wrap(base64.b64encode(data).decode(),76))
    return "{\nbase64 -d > "+shlex.quote(path)+" <<'TRAMES_DATA'\n"+payload+"\nTRAMES_DATA\n}"

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--adb',required=True);p.add_argument('--serial',required=True)
    p.add_argument('--id',required=True);p.add_argument('--manifest',type=Path,required=True)
    p.add_argument('--output',type=Path,required=True)
    p.add_argument('--package',default='org.trames.android')
    a=p.parse_args();a.output.mkdir(parents=True,exist_ok=False)
    data=a.manifest.read_bytes();manifest=json.loads(data)
    token=uuid.uuid4().hex;root='/tmp/trames-apps-'+token
    commands=['export DEBIAN_FRONTEND=noninteractive; apt-get install -y --no-install-recommends libc6-dev', 'mkdir '+root, upload(root+'/driver.py',GUEST.encode()),upload(root+'/manifest.json',data), 'python3 '+root+'/driver.py']
    args=['am','instrument','-w','-r','-e','suite','command','-e','id',a.id,'-e','timeout_seconds','3600','-e','commands',json.dumps(commands),a.package+'.test/org.trames.android.CpuAcceptance']
    (a.output/'manifest.json').write_bytes(data)
    with (a.output/'device.log').open('w') as f:
        proc=subprocess.run([a.adb,'-s',a.serial,'shell',shlex.join(args)],stdout=f,stderr=subprocess.STDOUT)
    log=(a.output/'device.log').read_text()
    matches=re.findall(r'^RESULT_PAYLOAD ([A-Za-z0-9+/=]+)\r?$',log,re.M)
    if proc.returncode or 'INSTRUMENTATION_CODE: -1' not in log or not matches:
        raise RuntimeError('Transport failed; inspect device.log')
    packages=re.findall(r'^PACKAGE_PAYLOAD ([A-Za-z0-9+/=]+)\r?$',log,re.M)
    assert packages, 'Missing installed package inventory'
    (a.output/'packages.txt').write_bytes(base64.b64decode(packages[-1]))
    rows=json.loads(base64.b64decode(matches[-1]));assert [r['id'] for r in rows]==[c['id'] for c in manifest['cases']]
    for row,case in zip(rows,manifest['cases']):
        folder=a.output/case['id'];folder.mkdir()
        ok=row['status']=='completed' and row['exit_code']==case.get('exit_code',0)
        for stream in ['stdout','stderr']:
            raw=base64.b64decode(row.get(stream,''));(folder/stream).write_bytes(raw)
            ok &= raw==case.get(stream,'').encode()
        artifacts=row['artifacts'];ok &= set(artifacts)==set(case.get('artifacts',[]))
        for name,raw in artifacts.items():
            raw=base64.b64decode(raw);dest=folder/'artifacts'/name.lstrip('/');dest.parent.mkdir(parents=True,exist_ok=True);dest.write_bytes(raw)
            ok &= raw==EXPECTED[case['id']][name]
        row['status']='passed' if ok else ('failed' if row['status']=='completed' else row['status'])
        (folder/'result.json').write_text(json.dumps(row,indent=2)+'\n')
        print(row['id'],row['status'],round(row['seconds'],2))
    result=dict(environment=a.id,package=a.package,guest_artifacts=root,manifest_sha256=hashlib.sha256(data).hexdigest(),native_reference_comparison=False,scope='existing CLI workflow assertions on Android; no native parity or GUI/services claim',cases=rows)
    (a.output/'results.json').write_text(json.dumps(result,indent=2)+'\n')
    return 0 if all(r['status']=='passed' for r in rows) else 1
if __name__=='__main__':raise SystemExit(main())
