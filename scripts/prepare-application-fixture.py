#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Download the Runtime-pinned ARM64 Alpine archive for explicit app acceptance."""
import hashlib,re,subprocess
from pathlib import Path
root=Path(__file__).resolve().parents[1]
source=(root/'runtime/crates/trames-distro/src/lib.rs').read_text()
def value(key):return re.search(r'pub const '+key+r': &str = "([^"]+)";',source).group(1)
output=root/'target/fixtures/alpine.tar.gz';output.parent.mkdir(parents=True,exist_ok=True)
if not output.exists() or hashlib.sha256(output.read_bytes()).hexdigest()!=value('ALPINE_SHA256'):
    pending=output.with_suffix('.download')
    subprocess.run(['curl','--fail','--location','--retry','3','--max-time','120',value('ALPINE_URL'),'-o',str(pending)],check=True)
    assert hashlib.sha256(pending.read_bytes()).hexdigest()==value('ALPINE_SHA256'),'Alpine checksum mismatch'
    pending.replace(output)
print('Verified pinned application fixture:',output)
