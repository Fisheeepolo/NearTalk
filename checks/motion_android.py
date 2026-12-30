#!/usr/bin/env python3
"""Measure five verified home → face-to-face → back cycles on one foreground debug app."""
import argparse
from pathlib import Path
import re
import subprocess
import time
from xml.etree import ElementTree

PACKAGE = 'app.neartalk.offline.debug'
OUT = Path(__file__).resolve().parents[1] / 'output' / 'playwright'


def adb(*command):
    return subprocess.check_output(['adb', *command], timeout=20)


def require_app():
    focus = adb('shell', 'dumpsys window | grep mCurrentFocus')
    if (PACKAGE + '/').encode() not in focus:
        raise RuntimeError('Keep NearTalk debug in the foreground')


def visible_nodes():
    require_app()
    hierarchy, marker, _ = adb('exec-out', 'uiautomator', 'dump', '/dev/tty').partition(b'</hierarchy>')
    if not marker:
        raise RuntimeError('No UI hierarchy available')
    return [n for n in ElementTree.fromstring(hierarchy + marker).iter('node')
            if n.get('package') == PACKAGE]


def home_button():
    for node in visible_nodes():
        if node.get('resource-id') == PACKAGE + ':id/home_face_btn' and node.get('enabled') == 'true':
            x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
            return str((x1 + x2) // 2), str((y1 + y2) // 2)
    raise RuntimeError('Start with the face-to-face button visible on Home')


def run(label):
    if not re.fullmatch(r'[a-zA-Z0-9_-]+', label):
        raise ValueError('Use letters, digits, hyphens or underscores for the label')
    OUT.mkdir(parents=True, exist_ok=True)
    path = OUT / ('android-' + label + '.txt')
    initial = home_button()
    adb('shell', 'dumpsys', 'gfxinfo', PACKAGE, 'reset')
    for iteration in range(5):
        point = home_button()
        print('Round', iteration + 1, 'at', *point, flush=True)
        if point != initial:
            raise RuntimeError('The home button moved during measurement')
        require_app()
        adb('shell', 'input', 'tap', *point)
        time.sleep(.7)
        nodes = visible_nodes()
        if not any(n.get('class') == 'android.widget.EditText' for n in nodes):
            raise RuntimeError('Face-to-face editor missing')
        require_app()
        adb('shell', 'input', 'keyevent', '4')
        time.sleep(.9)
    if home_button() != initial:
        raise RuntimeError('Final home position changed')
    result = adb('shell', 'dumpsys', 'gfxinfo', PACKAGE, 'framestats')
    path.write_bytes(result)
    for line in result.decode().splitlines():
        if line.startswith('HISTOGRAM'):
            break
        if line.startswith(('Total frames', 'Janky frames', 'Number ')) or 'percentile' in line:
            print(line)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('label', help='Evidence filename suffix, e.g. top or scrolled')
    run(parser.parse_args().label)
