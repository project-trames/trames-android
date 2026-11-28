#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify the exact reviewed offline terminal files and original license texts."""
from pathlib import Path
import hashlib,json
root=Path(__file__).resolve().parents[1]
record=json.loads((root/'third-party/terminal-assets.json').read_text())
for package in record['packages']:
    for filename,digest in package['files_sha256'].items():
        assert hashlib.sha256((root/'app/src/main/assets/terminal/vendor'/filename).read_bytes()).hexdigest()==digest,filename
print('Verified pinned xterm.js / addon-fit sources and full MIT notices')
