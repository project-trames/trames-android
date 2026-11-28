#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
from pathlib import Path
import ast,hashlib,json,os,shutil,subprocess,sys,tempfile
base=Path(__file__).resolve().parents[1]
root=Path(sys.argv[2]).resolve() if len(sys.argv)>2 else base/'android-workspace-runtime'
checker=Path(sys.argv[1]).resolve()
source=root/'scripts/build-guest-cli.py'
module=ast.parse(source.read_text())
function=next(n for n in module.body if isinstance(n,ast.FunctionDef) and n.name=='source_hash')
fn=compile(ast.Module(body=[function],type_ignores=[]),str(source),'exec')
def digest(runtime):
    scope={'ROOT':runtime,'hashlib':hashlib}
    exec(fn,scope)
    return scope['source_hash']()
def check(runtime,expected_error=None):
    manifest_dir=runtime/'crates/trames-distro';manifest_dir.mkdir(parents=True,exist_ok=True)
    result=subprocess.run([str(checker)],env={**os.environ,'CARGO_MANIFEST_DIR':str(manifest_dir)},capture_output=True,text=True)
    if expected_error:
        assert result.returncode and expected_error in result.stderr,result.stderr
    else:
        assert result.returncode==0,result.stderr
record=json.loads((root/'target/guest-cli/manifest.json').read_text())
assert digest(root)==record['source_sha256'],'Existing guest source digest changed on Unix'
check(root)
print('Existing real guest CLI manifest and binary: accepted')
with tempfile.TemporaryDirectory(prefix='guest-cli-hash-fixture-',dir=base) as temporary:
    fixture=Path(temporary)
    for name in ['Cargo.lock','rust-toolchain.toml']:
        shutil.copy2(root/name,fixture/name)
    shutil.copytree(root/'crates/trames-control',fixture/'crates/trames-control')
    # Sorting is by canonical relative names, including case and nested paths.
    extra=fixture/'crates/trames-control/src/Zeta.rs';extra.write_text('// sort fixture\n')
    (extra.parent/'alpha.rs').write_text('// sort fixture\n')
    if os.name != 'nt':
        (extra.parent/r'literal\name.rs').write_text('// POSIX backslash is part of a filename\n')
    out=fixture/'target/guest-cli';out.mkdir(parents=True)
    shutil.copy2(root/'target/guest-cli/trames',out/'trames')
    (out/'manifest.json').write_text(json.dumps({'source_sha256':digest(fixture),'binary_sha256':hashlib.sha256((out/'trames').read_bytes()).hexdigest()}))
    check(fixture)
    print('Canonical source names, nested paths and binary: accepted')
    original=extra.read_bytes();extra.write_bytes(original+b'// changed\n')
    check(fixture,'Guest CLI sources changed')
    extra.write_bytes(original)
    print('Changed source with stale manifest: rejected')
    (out/'trames').write_bytes((out/'trames').read_bytes()+b'changed')
    check(fixture,'Guest CLI artifact hash mismatch')
    print('Changed binary with stale manifest: rejected')
