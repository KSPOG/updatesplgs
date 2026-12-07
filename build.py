#!/usr/bin/env python3
"""Rebuild the local v1.1.6 hotfix from the original plugin and client JARs."""
import argparse
import hashlib
import os
import pathlib
import subprocess
import tempfile
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent
BASE_SHA = '2d4e6bd1ae775509c8346bc8f450d82e2e1a77ac6aec7697d51a9df69e900795'
CLIENT_SHA = '439f43a0703136665816869cb56004102cef19a6671e3ad7bda0134875d38f73'
EXPORTS = ['--add-exports', 'java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED',
           '--add-exports', 'java.base/jdk.internal.org.objectweb.asm.tree=ALL-UNNAMED']

def sha(path):
    with path.open('rb') as f:
        h = hashlib.sha256()
        for chunk in iter(lambda: f.read(1024 * 1024), b''):
            h.update(chunk)
    return h.hexdigest()

def run(*args):
    subprocess.run([str(x) for x in args], check=True)

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('original', type=pathlib.Path, help='Uploaded AccountStarterPlugin.jar (v1.0.2)')
    p.add_argument('client', type=pathlib.Path, help='Uploaded microbot-2.6.72.jar')
    p.add_argument('-o', '--output', type=pathlib.Path, default=ROOT / 'AccountStarter-1.1.6.jar')
    a = p.parse_args(); original = a.original.resolve(); client = a.client.resolve(); output = a.output.resolve()
    if output in (original, client): raise SystemExit('Refusing to overwrite an input JAR')
    if sha(original) != BASE_SHA: raise SystemExit('Original plugin hash mismatch: use the exact supplied v1.0.2 JAR')
    if sha(client) != CLIENT_SHA: raise SystemExit('Client hash mismatch: use the exact supplied 2.6.72 JAR')
    with tempfile.TemporaryDirectory(prefix='accountstarter-build-') as td:
        t = pathlib.Path(td); classes = t / 'classes'; tool = t / 'tool'; classes.mkdir(); tool.mkdir()
        cp = os.pathsep.join(map(str, (original, client)))
        run('javac', '--release', '11', '-proc:none', '-cp', cp, '-d', classes, *sorted((ROOT/'src/main/java').rglob('*.java')))
        run('javac', *EXPORTS, '-d', tool, ROOT/'tools/PatchJar.java')
        run('java', *EXPORTS, '-cp', os.pathsep.join(map(str, (tool, classes, original, client))), 'PatchJar', original, classes)
        updates = {f.relative_to(classes).as_posix(): f.read_bytes() for f in classes.rglob('*.class')}
        updates['META-INF/LICENSE-AccountStarter.txt'] = (ROOT/'LICENSE').read_bytes()
        output.parent.mkdir(parents=True, exist_ok=True)
        temp_output = t / 'plugin.jar'
        with zipfile.ZipFile(original) as src, zipfile.ZipFile(temp_output, 'w', compression=zipfile.ZIP_DEFLATED) as dst:
            for info in src.infolist():
                if info.filename in updates: continue
                if info.filename.upper().startswith('META-INF/') and info.filename.upper().endswith(('.SF','.RSA','.DSA','.EC')): continue
                dst.writestr(info, src.read(info.filename))
            for name, data in sorted(updates.items()):
                info = zipfile.ZipInfo(name, (2026,12,7,0,0,0)); info.compress_type = zipfile.ZIP_DEFLATED
                dst.writestr(info, data)
        output.write_bytes(temp_output.read_bytes())
    print(f'Created {output} ({output.stat().st_size} bytes)\nSHA-256: {sha(output)}')

if __name__ == '__main__': main()
