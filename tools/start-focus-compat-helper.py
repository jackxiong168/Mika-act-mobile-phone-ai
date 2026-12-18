"""Start the patched, separately installed Mika Dev helper without changing app data."""
import argparse
import json
import re
import subprocess
import sys
import time
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--device', required=True)
parser.add_argument('--isolate-top-focus', action='store_true', help='Explicitly restore main-screen focus isolation')
args = parser.parse_args()
package = 'com.wangzan101.mika.dev'
cli = Path(__file__).resolve().parents[1] / 'companions/mika/scripts/mika_cli.py'

def adb(*parts, check=True, **kwargs):
    return subprocess.run(['adb', '-s', args.device, *parts], capture_output=True, check=check, **kwargs)

def mika(*parts):
    result = subprocess.run([sys.executable, str(cli), *parts, '--device', args.device,
                             '--package', package, '--json'], capture_output=True,
                            text=True, encoding='utf-8', check=True)
    return json.loads(result.stdout)

before = []
while True:
    tasks = mika('task', 'list', '--limit', '50', *before)
    active = [t['task_id'] for t in tasks['tasks'] if t['status'] not in ('done', 'failed', 'cancelled')]
    if active:
        raise RuntimeError('Finish active tasks before restarting helper: ' + str(active))
    if not tasks.get('next_before'):
        break
    before = ['--before', tasks['next_before']]
pid = adb('shell', 'pidof', package + ':helper', check=False).stdout.decode().strip()
if pid:
    if not re.fullmatch(r'\d+', pid):
        raise RuntimeError('Expected exactly one Mika Dev helper')
    adb('shell', 'kill', pid)
for _ in range(30):
    script = adb('shell', 'cat', '/sdcard/Android/data/' + package + '/files/usb-start.sh').stdout.decode('utf-8')
    if 'CLASSPATH=' in script:
        break
    time.sleep(.5)
needle = ' >/dev/null 2>&1 &)'
if 'CLASSPATH=' not in script or script.count(needle) != 1:
    raise RuntimeError('Open Mika Dev once and retry; no fresh USB startup script')
# Keep the installed APK path, signature pin and one-time nonce unchanged.
focus_option = '--isolate-top-focus' if args.isolate_top_focus else '--allow-top-focus'
patched = script.replace(needle, f' {focus_option} >/dev/null 2>&1 &)', 1)
result = adb('shell', 'sh', input=patched.encode('utf-8'))
print(result.stdout.decode('utf-8').strip())
print(mika('doctor'))
