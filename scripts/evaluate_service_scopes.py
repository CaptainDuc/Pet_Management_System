"""Compare catalog filters using the 40 frozen cases and 5 profiles from acceptance."""
import csv
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'ai/recommendation'))
import main as engine

DATA = ROOT / 'docs/final-acceptance/evidence/catalog'
NAMES = ([f'S{i:02}' for i in range(1, 17)] + ['L01','L02','L06','L08','L09','L10','L11','L12']
         + [f'C{i:02}' for i in range(1, 8)])
IDS = {ref: f'ca4e1000-0000-4000-8000-{n:012}' for n, ref in enumerate(NAMES, 1)}


def decode(field):
    return [IDS[x] for x in field.split('+') if x]


def evaluate(row, catalog, scope):
    needs = decode(row['needs'])
    def allowed(service):
        parts = service['includedServiceIds']
        return not parts or scope == 'ALL' or (scope == 'EXACT' and set(parts).issubset(needs))

    payload = dict(serviceIds=needs, catalog=list(filter(allowed, catalog)),
                   historyServiceIds=decode(row['history']), budget=int(row['budget']),
                   maxDurationMinutes=int(row['max_minutes']), includeDiagnostics=True, modelVersion=row['model'])
    adaptive = row['model'] == 'adaptive-v2'
    if adaptive:
        payload['weights'] = dict(price=row['w_price'], duration=row['w_time'], history=row['w_history'])
    output = engine.rank(engine.RecommendRequest(**payload))
    opts = output['options' if adaptive else 'recommendations']
    if scope == 'ALL':
        assert [set(map(str, o['serviceIds'])) for o in opts] == [set(decode(p)) for p in row['top3'].split('|')]
        assert [float(o['score']) for o in opts] == list(map(float, row['scores'].split('|')))
    else:
        assert not any(o['extraServices'] for o in opts)
    for opt in opts:
        assert opt['totalPrice'] <= payload['budget'] and opt['durationMinutes'] <= payload['maxDurationMinutes']
        if scope == 'SINGLES':
            assert set(map(str, opt['serviceIds'])) == set(needs)
    return opts


def study_cases(rows, catalog):
    """Rebuild the two frozen examples from the same engine and benchmark input."""
    names = {s['id']: s['name'] for s in catalog}
    data = {}
    for task, case, profile in [('price', 'common-08', 'price'), ('time', 'common-31', 'time')]:
        row, = [r for r in rows if r['case'] == case and r['profile'] == profile]
        plans = evaluate(row, catalog, 'ALL')[:2]
        data[task] = dict(needs=[names[x] for x in decode(row['needs'])], budget=int(row['budget']),
                          minutes=int(row['max_minutes']), plans=[
            dict(name=' + '.join(s['name'] for s in p['items']), price=int(p['totalPrice']),
                 minutes=p['durationMinutes'], extra=p['extraServices'], score=float(p['score']),
                 points={key: float(value) for key, value in p['scores'].items()}) for p in plans])
    return data


if __name__ == '__main__':
    if not __debug__:
        raise RuntimeError('Enable assertions')
    catalog = json.loads((DATA / 'catalog.json').read_bytes())
    with (DATA / 'catalog-results.csv').open(encoding='utf-8-sig') as file:
        rows = [r for r in csv.DictReader(file) if r['group'] == 'common']
    assert len(rows) == 200
    frozen = ROOT / 'web/src/components/studyCases.json'
    assert study_cases(rows, catalog) == json.loads(frozen.read_bytes()), 'Study stimuli changed'
    for scope in ('ALL', 'EXACT', 'SINGLES'):
        results = [evaluate(row, catalog, scope) for row in rows]
        print(scope, dict(nonempty=sum(bool(o) for o in results), choices=sum(map(len, results)),
              top1_extra=sum(bool(o and o[0]['extraServices']) for o in results),
              only_extra=sum(bool(o) and all(p['extraServices'] for p in o) for o in results),
              distinct_top3=len({tuple(tuple(p['serviceIds']) for p in o) for o in results if o})))
