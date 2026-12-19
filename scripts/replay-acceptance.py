"""Replay 3.0 + tie analysis in a fresh directory. Never write to the source data."""
from pathlib import Path
import csv
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
BASE = Path('docs/experiments/adaptive-v2')
TIE = Path('docs/adaptive-recommendation/analysis/tie_sensitivity.py')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main(dest, timing):
    dest.mkdir(parents=True, exist_ok=False)
    with tempfile.TemporaryDirectory(prefix='petcare44-') as tmp:
        copy = Path(tmp)
        files = [BASE/'experiment_protocol.md', BASE/'preregistration.json', TIE,
                 Path('scripts/tests/WorkflowBenchmark.java'), Path('scripts/evaluate_recommendation.py'),
                 Path('scripts/recommendation_data.py'), Path('scripts/recommendation_benchmark.py'),
                 Path('scripts/data/ema_java_2_4.csv'), Path('scripts/data/recommendation_scenarios.json')]
        files.extend(p.relative_to(ROOT) for p in (ROOT/'ai/recommendation').glob('*.py'))
        for item in files:
            (copy/item).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT/item, copy/item)
        def run(*args):
            subprocess.run([sys.executable, '-B', *args], cwd=copy, check=True)
        run('scripts/recommendation_data.py')
        run('scripts/evaluate_recommendation.py')
        run('scripts/evaluate_recommendation.py', '--check')
        run(TIE, '--write')
        original = json.loads((ROOT/BASE/'summary.json').read_bytes())
        current = json.loads((copy/BASE/'summary.json').read_bytes())
        print('Changed summary fields', [key for key in current if current[key] != original.get(key)])
        if timing:
            # Only the local classpath is needed. Do not copy Surefire environment data.
            reports = Path('services/backend/target/surefire-reports')
            xml = next((ROOT/reports).glob('TEST-*.DirectRecommendationIntegrationTest.xml'))
            prop = ET.parse(xml).find(".//property[@name='java.class.path']")
            assert all(Path(p).is_absolute() for p in prop.get('value').split(os.pathsep) if p)
            (copy/reports).mkdir(parents=True)
            tree = ET.Element('testsuite')
            tree.append(prop)
            ET.ElementTree(tree).write(copy/reports/xml.name)
            run('scripts/recommendation_benchmark.py', '--java')
        with (dest/'comparison.csv').open('w', encoding='utf8', newline='') as f:
            writer = csv.writer(f)
            writer.writerow(['artifact','original_sha256','replay_sha256','identical'])
            for item in sorted([*(copy/BASE).iterdir(), (copy/TIE).with_suffix('.csv'), (copy/TIE).with_suffix('.svg')]):
                old = ROOT/item.relative_to(copy)
                writer.writerow([item.name, sha(old), sha(item), sha(old)==sha(item)])
                shutil.copyfile(item, dest/item.name)


if __name__ == '__main__':
    main(Path(sys.argv[1]), '--java' in sys.argv)
