"""Verify or rebuild the web phrasebook using only the Android source table."""
import argparse
import json
from pathlib import Path

root=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser()
parser.add_argument('--write',action='store_true',help='regenerate web asset')
opts=parser.parse_args()
rows={}
for row in (root/'shared/travel.tsv').read_text(encoding='utf8').splitlines():
    tag,*phrases=row.split('\t')
    if not tag or tag in rows or len(phrases)!=12 or len(set(phrases))!=12:
        raise ValueError('bad row: '+tag)
    if any(not v.strip() or v.strip()!=v or '\ufffd' in v for v in phrases):
        raise ValueError('bad phrase: '+tag)
    rows[tag]=phrases
if not {'en','zh-Hans','zh-Hant','ja','th','ar','es'} <= set(rows):
    raise ValueError('missing language')
extra={}
for row in (root/'shared/phrase-only.tsv').read_text(encoding='utf8').splitlines():
    region,tag,name,*lines=row.split('\t')
    if tag in rows or len(region)!=2 or not name or len(lines)!=12 or len(set(lines))!=12 or not all(lines):
        raise ValueError('invalid phrase-only row '+tag)
    extra[tag]=name
    rows[tag]=lines
source='// Generated from shared/travel.tsv and shared/phrase-only.tsv. No message processing.\n'
source+='export const extraNames = '+json.dumps(extra,ensure_ascii=False,indent=2)+'\n'
source+='export const phrases = '+json.dumps(rows,ensure_ascii=False,indent=2)+'\n'
path=root/'web/assets/phrases.js'
if opts.write:
    path.write_bytes(source.encode('utf8'))
if source!=path.read_text(encoding='utf8'):
    raise SystemExit('Phrasebook drift. Review the TSV then run python checks/phrases.py --write.')
print('PASS',len(rows),'language options x 12 local phrases. Android and web agree.')
