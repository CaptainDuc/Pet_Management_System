"""Replay the reviewed 4.1 requests on the isolated V47 catalog exported by CatalogExpansionIT."""
import csv
from itertools import combinations
import json
from math import ceil
from pathlib import Path
from statistics import mean
import sys
import tempfile

from pydantic import ValidationError

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / 'docs/service-catalog'
sys.path.insert(0, str(DOCS / 'experiment'))
import simulate


def summarize(rows):
    counts = [r['candidates'] for r in rows]
    times = sorted(int(n)/1e6 for r in rows for n in r['samples_ns'].split('|'))
    changes = [a['top1'] != b['top1'] for a,b in combinations(rows,2)
               if a['case']==b['case'] and a['top1'] and b['top1']]
    diversity = [r['diversity'] for r in rows if r['diversity']!='']
    titles = {ref for r in rows for plan in r['top3'].split('|') for ref in plan.split('+') if ref}
    return dict(requests=len({r['case'] for r in rows}), runs=len(rows), total=sum(counts),
                avg=mean(counts), min=min(counts), max=max(counts), single=counts.count(1), empty=counts.count(0),
                three=sum(n>=3 for n in counts), diversity=mean(diversity) if diversity else None,
                diversity_n=len(diversity), changed=sum(changes), pairs=len(changes), top_ids=len(titles),
                timings=len(times), p50=times[ceil(len(times)*.5)-1], p95=times[ceil(len(times)*.95)-1],
                **{key:sum(r[key] for r in rows) for key in ('over_price','over_time','conflicts')})


def main(dest):
    if not __debug__:
        raise RuntimeError('Enable Python assertions')
    dest.mkdir(parents=True,exist_ok=False)
    catalog = json.loads((ROOT/'services/backend/target/catalog42.json').read_bytes())
    live = {s['id']:s for s in catalog}
    names = ([f'S{i:02}' for i in range(1,17)]+['L01','L02','L06','L08','L09','L10','L11','L12']
             + [f'C{i:02}' for i in range(1,8)])
    ids = {ref:f'ca4e1000-0000-4000-8000-{n:012}' for n,ref in enumerate(names,1)}
    assert len(live)==30 and set(live)<=set(ids.values())
    simulate.refs.update({v:k for k,v in ids.items()})
    def decode(field):
        return [ids[x] for x in field.split('+') if x]
    with (DOCS/'comparison-results.csv').open(encoding='utf-8-sig') as f:
        source = [r for r in csv.DictReader(f) if r['dataset']=='B' and r['group']!='fresh']
    rows, wire, rejected = [], [], []
    with tempfile.TemporaryDirectory() as folder:
        java = simulate.bridge(folder)
        weights, = java('profiles')
        for r in source:
            group = r['group']
            inputs = (decode(r['needs']),int(r['budget']),int(r['max_minutes']),decode(r['history']))
            try:
                result = simulate.measure(group,r['case'],'C',r['profile'],inputs,{'C':catalog},weights,wire)
            except ValidationError as error:
                if group!='risk' or 'trùng công việc' not in str(error):
                    raise
                rejected.append(dict(case=r['case'],needs=r['needs'],reason='INPUT_CONFLICT'))
                continue
            result.update(over_price=0,over_time=0,conflicts=0)
            for plan in filter(None,result['plans'].split('|')):
                items = [live[key] for key in decode(plan)]
                steps = [step for item in items for step in item['includedServiceIds'] or [item['id']]]
                denied = {step for item in items for step in item['conflictingServiceIds']}
                result['conflicts'] += int(len(steps)!=len(set(steps)) or bool(denied.intersection(steps)))
                result['over_price'] += sum(s['price'] for s in items)>inputs[1]
                result['over_time'] += sum(s['durationMinutes'] for s in items)>inputs[2]
            rows.append(result)
        validated, = java('check',wire)
        assert validated==len(rows) and len(rows)+len(rejected)==315
    summary = {group:summarize([r for r in rows if r['group']==group]) for group in ('common','new','limits','risk')}
    summary.update(validated=validated,rejected=rejected)
    assert summary['common']['runs']==200 and summary['common']['requests']==40
    with (dest/'catalog-results.csv').open('w',encoding='utf-8-sig',newline='') as f:
        writer=csv.DictWriter(f,fieldnames=rows[0].keys())
        writer.writeheader()
        writer.writerows(rows)
    for label,data in [('catalog',catalog),('summary',summary)]:
        (dest/f'{label}.json').write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf8')
    print(summary)


if __name__=='__main__':
    main(Path(sys.argv[1]))
